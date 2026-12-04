package app.privatediary.desktop.security

import app.privatediary.desktop.outbox.DeviceNames
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.GuardedRead
import app.privatediary.shared.crypto.wipe
import java.nio.file.Files
import java.nio.file.Path

/** Errors of [DesktopVault] that are programming or flow mistakes of the caller, not user input results. */
sealed class VaultException(message: String) : Exception(message) {
    /** SPEC 5.1 step 1 / 4.1: at least [DesktopPasswordPolicy.MIN_CHARS] characters. */
    class PasswordTooShort : VaultException("Password too short")

    /** SPEC 5.1 step 1 / 4.1: zxcvbn score below [DesktopPasswordPolicy.MIN_SCORE]. */
    class PasswordTooWeak : VaultException("Password too weak")

    class AlreadySetUp : VaultException("The desktop app is already set up")

    /** An outbox without keyfile exists: it must be deleted (user confirms) before a new setup. */
    class OrphanedOutbox : VaultException("Old outbox without keyfile")

    /** The outbox may only be deleted when no keyfile can open it. */
    class KeyfilePresent : VaultException("A keyfile exists; the outbox can still be opened")
}

/**
 * The desktop app's keys and data directory (`%LOCALAPPDATA%\PrivateDiary\`, the root of [instanceLock]): first-time
 * setup, unlock, password change and the startup table (SPEC 4.1 adapted, 5.1, 6.5). Opening goes into [session].
 * It works only while [instanceLock] is held (SPEC 5.5: one process per data directory); every operation throws
 * [DataDirectoryException.NotLocked] once it is released.
 *
 * There is no recovery key on the desktop (SPEC 6.5): a forgotten desktop password loses the unsent drafts. The
 * setup screen (5c) must say so plainly.
 *
 * Passwords arrive as `CharSequence` from the UI (SPEC 6.6 known limit), are NFC-normalized into a [Password]
 * byte array at once and wiped after use. Every password check runs through [FailedAttempts] first, written before
 * the KDF.
 *
 * One outbox at a time (SPEC 5.5, 6.6): the public operations are serialized; an unlock while unlocked is refused
 * before anything is read or derived; and an unlock waits for the cleanup of the previous lock before it opens the
 * outbox again, so the old outbox has finished writing and is closed.
 */
class DesktopVault(
    private val instanceLock: InstanceLock,
    val session: DesktopSession,
    private val clock: MonotonicClock = MonotonicClock.SYSTEM,
    kdfParams: KdfParams = DesktopKeys.DEFAULT_PARAMS,
    private val options: OutboxOptions = OutboxOptions(),
) {
    private val root: Path = instanceLock.root
    private val keys = DesktopKeys(options.sodium, kdfParams)
    private val keyfiles = DesktopKeyfileStore(root.toFile())
    private val attempts =
        FailedAttempts(root.resolve(FailedAttempts.FILE_NAME), clock, options.files) { keyfiles.exists() }
    private val outboxDir = root.resolve(OutboxStore.DIR_NAME)

    /** What to show on start (keyfile × outbox, SPEC 4.1 table for the desktop). Never deletes anything. */
    sealed interface StartupState {
        /** Neither: first-time setup. */
        data object NeedsSetup : StartupState

        /** A keyfile (main or `.prev`): the lock screen; a missing outbox shows after unlock. */
        data object Locked : StartupState

        /** An outbox without any keyfile: it can never be opened; offer [deleteOrphanedOutbox]. */
        data object KeyMissing : StartupState
    }

    sealed interface UnlockResult {
        data object Unlocked : UnlockResult

        data object WrongPassword : UnlockResult

        data class LockedOut(val remainingMs: Long) : UnlockResult

        /** Right password, no outbox index: ask before [createEmptyOutbox] (the old drafts, if any, are lost). */
        data object OutboxMissing : UnlockResult

        /** Right password, outbox index unreadable: same choice as [OutboxMissing]. */
        data object OutboxDamaged : UnlockResult

        /** The outbox comes from a newer app version: never replaced; update the app. */
        data object OutboxFromNewerVersion : UnlockResult

        data object KeyfileMissing : UnlockResult

        /** The keyfile comes from a newer app version: never replaced, `.prev` not used; update the app. */
        data object KeyfileFromNewerVersion : UnlockResult

        /** Both keyfile copies unreadable. */
        data object KeyfileDamaged : UnlockResult

        /** A lock (sleep, Win+L) came while the KDF ran: stays locked (SPEC 6.6). */
        data object Cancelled : UnlockResult

        /** The session is open already: nothing was read, counted or derived, and no second outbox was opened. */
        data object AlreadyUnlocked : UnlockResult
    }

    sealed interface ChangeResult {
        data object Changed : ChangeResult

        data object WrongPassword : ChangeResult

        data class LockedOut(val remainingMs: Long) : ChangeResult

        /** Changing the password needs an unlocked app. */
        data object SessionLocked : ChangeResult
    }

    fun startupState(): StartupState {
        instanceLock.ensureHeld()
        return when {
            keyfiles.exists() -> StartupState.Locked
            OutboxStore.hasData(outboxDir) -> StartupState.KeyMissing
            else -> StartupState.NeedsSetup
        }
    }

    /**
     * First-time setup (SPEC 5.1): new DEK_desktop wrapped with [password] → keyfile, then a new outbox with a new
     * device identity named [deviceName]; the session is left open. Throws AlreadySetUp, OrphanedOutbox,
     * [OutboxException.InvalidDeviceName], [VaultException.PasswordTooShort], PasswordTooWeak (all before anything is
     * written), or a write error.
     */
    @Synchronized
    fun setup(password: CharSequence, deviceName: String) {
        instanceLock.ensureHeld()
        val refused: Exception? = when {
            keyfiles.exists() -> VaultException.AlreadySetUp()
            OutboxStore.hasData(outboxDir) -> VaultException.OrphanedOutbox()
            DeviceNames.normalize(deviceName) == null -> OutboxException.InvalidDeviceName()
            else -> null
        }
        if (refused != null) throw refused
        val generation = session.lockGeneration()
        val created = Password.fromChars(password).use {
            requireAcceptable(it, password, listOf(deviceName))
            keys.create(it)
        }
        var handedOver = false
        try {
            // The counter exists before the keyfile: from then on a missing counter means it was deleted (locked).
            attempts.onSuccess()
            keyfiles.write(created.keyfile)
            session.awaitCleanup()
            val store = OutboxStore.initialize(outboxDir, created.dek, deviceName, options)
            handedOver = true
            session.open(created.dek, store, generation)
        } finally {
            if (!handedOver) created.dek.wipe()
        }
    }

    /** Unlock with the desktop password (SPEC 6.3 adapted). See [UnlockResult]. */
    @Synchronized
    fun unlock(password: CharSequence): UnlockResult = withDek(password) { dek, generation ->
        openInto(dek, generation) { OutboxStore.open(outboxDir, dek, options) }
    }

    /**
     * After [UnlockResult.OutboxMissing] or [UnlockResult.OutboxDamaged], on the user's request: checks [password]
     * again (counted) and opens a new empty outbox with a new device identity (phones must pair again). A readable
     * outbox is never replaced: then it is just opened.
     */
    @Synchronized
    fun createEmptyOutbox(password: CharSequence, deviceName: String): UnlockResult {
        instanceLock.ensureHeld()
        if (DeviceNames.normalize(deviceName) == null) throw OutboxException.InvalidDeviceName()
        return withDek(password) { dek, generation ->
            openInto(dek, generation) {
                try {
                    OutboxStore.open(outboxDir, dek, options)
                } catch (expectedUnreadable: OutboxException) {
                    if (expectedUnreadable is OutboxException.NewerVersion) throw expectedUnreadable
                    OutboxStore.initialize(outboxDir, dek, deviceName, options)
                }
            }
        }
    }

    /**
     * Changes the desktop password while unlocked (SPEC 6.3 adapted): the old one is checked through the attempt
     * counter; new salt; DEK and outbox unchanged; the keyfile is rewritten with the `.prev` rules. Throws
     * [VaultException.PasswordTooShort] or PasswordTooWeak for [newPassword] before anything is counted.
     */
    @Synchronized
    fun changePassword(oldPassword: CharSequence, newPassword: CharSequence): ChangeResult {
        instanceLock.ensureHeld()
        return Password.fromChars(newPassword).use { new ->
            requireAcceptable(new, newPassword, deviceWords(session))
            if (session.state.value != SessionState.UNLOCKED) return ChangeResult.SessionLocked
            val loaded = keyfiles.read()
            val gate = attempts.beforeAttempt()
            if (gate is FailedAttempts.Gate.LockedOut) {
                ChangeResult.LockedOut(gate.remainingMs)
            } else {
                rewrap(loaded.value, oldPassword, new)
            }
        }
    }

    private fun rewrap(keyfile: DesktopKeyfile, oldPassword: CharSequence, newPassword: Password): ChangeResult {
        val changed = try {
            Password.fromChars(oldPassword).use { old -> keys.changePassword(keyfile, old, newPassword) }
        } catch (expected: CryptoException.WrongPassword) {
            null
        }
        if (changed == null) return ChangeResult.WrongPassword
        attempts.onSuccess()
        keyfiles.write(changed)
        return ChangeResult.Changed
    }

    /**
     * Deletes an outbox that no keyfile can open (StartupState.KeyMissing), after the user confirmed in the UI.
     * Refuses with [VaultException.KeyfilePresent] while a keyfile (main or `.prev`) exists.
     */
    @Synchronized
    fun deleteOrphanedOutbox() {
        instanceLock.ensureHeld()
        if (keyfiles.exists()) throw VaultException.KeyfilePresent()
        session.awaitCleanup()
        if (!Files.isDirectory(outboxDir)) return
        Files.list(outboxDir).use { files -> files.toList() }.forEach { options.files.delete(it) }
        options.files.delete(outboxDir)
    }

    /**
     * Reads the keyfile, counts the attempt (on disk), runs the KDF and, on the right password, resets the counter,
     * settles `.prev` and hands the DEK to [block] (which owns it from then on).
     */
    private inline fun withDek(password: CharSequence, block: (ByteArray, Long) -> UnlockResult): UnlockResult {
        instanceLock.ensureHeld()
        if (session.state.value == SessionState.UNLOCKED) return UnlockResult.AlreadyUnlocked
        val loaded = readKeyfile()
        val gate = if (loaded is KeyfileRead.Found) attempts.beforeAttempt() else null
        val generation = session.lockGeneration()
        val dek = if (loaded is KeyfileRead.Found && gate == FailedAttempts.Gate.Proceed) {
            deriveDek(loaded.read, password)
        } else {
            null
        }
        return when {
            loaded is KeyfileRead.Failed -> loaded.result
            gate is FailedAttempts.Gate.LockedOut -> UnlockResult.LockedOut(gate.remainingMs)
            dek == null -> UnlockResult.WrongPassword
            else -> block(dek, generation)
        }
    }

    private sealed interface KeyfileRead {
        class Found(val read: GuardedRead<DesktopKeyfile>) : KeyfileRead

        class Failed(val result: UnlockResult) : KeyfileRead
    }

    private fun readKeyfile(): KeyfileRead = try {
        KeyfileRead.Found(keyfiles.read())
    } catch (expected: CryptoException.KeyfileNotFound) {
        KeyfileRead.Failed(UnlockResult.KeyfileMissing)
    } catch (expected: KeyfileFromNewerAppException) {
        KeyfileRead.Failed(UnlockResult.KeyfileFromNewerVersion)
    } catch (expected: CryptoException) {
        KeyfileRead.Failed(UnlockResult.KeyfileDamaged)
    }

    /**
     * The DEK for [password], or null when it is wrong. On success the counter goes back to 0 and `.prev` is settled
     * before the DEK is returned (wiped if that fails).
     */
    private fun deriveDek(loaded: GuardedRead<DesktopKeyfile>, password: CharSequence): ByteArray? {
        val dek = try {
            Password.fromChars(password).use { keys.unlock(loaded.value, it) }
        } catch (expected: CryptoException.WrongPassword) {
            null
        } ?: return null
        try {
            attempts.onSuccess()
            keyfiles.onUnlockSucceeded(loaded.source)
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: wipe only
            dek.wipe()
            throw e
        }
        return dek
    }

    /**
     * Waits until the previous lock's cleanup is done (the old outbox closed), opens the outbox with [openStore] and
     * hands DEK and outbox to the session; wipes [dek] on any failure.
     */
    private inline fun openInto(dek: ByteArray, generation: Long, openStore: () -> OutboxStore): UnlockResult {
        val store = try {
            session.awaitCleanup()
            openStore()
        } catch (e: OutboxException) {
            return outboxProblem(dek, e)
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: wipe only
            dek.wipe()
            throw e
        }
        return if (session.open(dek, store, generation)) UnlockResult.Unlocked else UnlockResult.Cancelled
    }
}

/** Throws [VaultException.PasswordTooShort] or PasswordTooWeak for a new password (SPEC 4.1, 5.1). */
private fun requireAcceptable(password: Password, typed: CharSequence, extraWords: List<String>) {
    when (DesktopPasswordPolicy.verdict(password, typed, extraWords)) {
        DesktopPasswordPolicy.Verdict.TOO_SHORT -> throw VaultException.PasswordTooShort()
        DesktopPasswordPolicy.Verdict.TOO_WEAK -> throw VaultException.PasswordTooWeak()
        DesktopPasswordPolicy.Verdict.OK -> Unit
    }
}

/** The device name, as a word a new password must not lean on; none while locked. */
private fun deviceWords(session: DesktopSession): List<String> = try {
    listOf(session.withOutbox { it.identity.name })
} catch (expected: SessionLockedException) {
    emptyList()
}

/** Wipes [dek] and turns an outbox error after a correct password into the result the UI shows. */
private fun outboxProblem(dek: ByteArray, problem: OutboxException): DesktopVault.UnlockResult {
    dek.wipe()
    return when (problem) {
        is OutboxException.IndexMissing -> DesktopVault.UnlockResult.OutboxMissing
        is OutboxException.NewerVersion -> DesktopVault.UnlockResult.OutboxFromNewerVersion
        else -> DesktopVault.UnlockResult.OutboxDamaged
    }
}
