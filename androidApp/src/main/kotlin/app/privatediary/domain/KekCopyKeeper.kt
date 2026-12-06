package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KekCopies
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.keyfile.Keyfile
import app.privatediary.shared.crypto.keyfile.KeyfileKeks
import app.privatediary.shared.crypto.wipe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** `settings_secure` (SPEC 3.2): readable only while unlocked. */
interface SecureSettingsStore {
    suspend fun get(key: String): String?

    suspend fun put(key: String, value: String)

    suspend fun remove(key: String)
}

/** The libsodium side of the KEK copies (`shared`: [KekCopies], [KeyfileKeks]), behind an interface for JVM tests. */
interface KekSealing {
    fun sealPass(dek: ByteArray, copy: PassKekCopy): String

    fun openPass(dek: ByteArray, stored: String): PassKekCopy

    fun sealRecovery(dek: ByteArray, kek: ByteArray): String

    fun openRecovery(dek: ByteArray, stored: String): ByteArray

    fun passMatches(keyfile: Keyfile, copy: PassKekCopy): Boolean

    fun recoveryMatches(keyfile: Keyfile, kek: ByteArray): Boolean

    /** KEK_rec of [recoveryKey] if it opens [keyfile]; throws `CryptoException.WrongRecoveryKey` otherwise. */
    fun recoveryKekFor(keyfile: Keyfile, recoveryKey: RecoveryKey): ByteArray
}

class SodiumKekSealing(
    private val copies: KekCopies = KekCopies(),
    private val keks: KeyfileKeks = KeyfileKeks(),
) : KekSealing {
    override fun sealPass(dek: ByteArray, copy: PassKekCopy) = copies.sealPass(dek, copy)

    override fun openPass(dek: ByteArray, stored: String) = copies.openPass(dek, stored)

    override fun sealRecovery(dek: ByteArray, kek: ByteArray) = copies.sealRecovery(dek, kek)

    override fun openRecovery(dek: ByteArray, stored: String) = copies.openRecovery(dek, stored)

    override fun passMatches(keyfile: Keyfile, copy: PassKekCopy) = keks.passCopyMatches(keyfile, copy)

    override fun recoveryMatches(keyfile: Keyfile, kek: ByteArray) = keks.recoveryKekMatches(keyfile, kek)

    override fun recoveryKekFor(keyfile: Keyfile, recoveryKey: RecoveryKey) = keks.recoveryKek(keyfile, recoveryKey)
}

/** What a backup can wrap its key with now (SPEC 7.3). */
sealed interface BackupKeks {
    /** Both copies, opened, matching the current keyfile. Security: [close] wipes them. */
    class Ready(val pass: PassKekCopy, val recoveryKek: ByteArray) : BackupKeks, AutoCloseable {
        override fun close() {
            pass.close()
            recoveryKek.wipe()
        }

        override fun toString(): String = "BackupKeks.Ready(***)"
    }

    /**
     * A copy is missing or stale (review 4b-1 #1): [needPassword], the app password must be typed (counted, SPEC 4.2);
     * [needRecoveryKey], the recovery key, once (a device set up before phase 4b, or after a failed update).
     */
    data class Missing(val needPassword: Boolean, val needRecoveryKey: Boolean) : BackupKeks
}

/**
 * Keeps the copies of KEK_pass and KEK_rec in settings_secure (SPEC 7.3), sealed with the session's DEK, and hands
 * them to backups only while they match the current keyfile.
 *
 * [keepPass]/[keepRecovery] take ownership of the key (it is wiped in every case) and store it in the background on
 * [scope]: they are called right after an unlock, a password change or onboarding, from code that must not wait for
 * the database. If the app locks first, or the database fails, nothing is stored: the copy of KEK_pass is written
 * again at the next password unlock, KEK_rec is asked once at the next backup. A stale copy is never used, so
 * losing a write never makes a backup open with the wrong credential.
 */
class KekCopyKeeper(
    private val store: SecureSettingsStore,
    private val sealing: KekSealing,
    private val session: SessionManager,
    private val keyfiles: KeyfileGateway,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    /**
     * Stores [copy] (then closes it). With [refreshFor], only if the kept copy is missing or does not match that
     * keyfile, so an ordinary unlock does not rewrite it.
     */
    fun keepPass(copy: PassKekCopy, refreshFor: Keyfile? = null) {
        scope.launch {
            copy.use {
                bestEffort {
                    if (refreshFor == null || !keptPassMatches(refreshFor)) {
                        store.put(PASS_KEY, session.withDek { dek -> sealing.sealPass(dek, it) })
                    }
                }
            }
        }
    }

    /** Stores KEK_rec [kek] (then wipes it). */
    fun keepRecovery(kek: ByteArray) {
        scope.launch {
            try {
                bestEffort { store.put(RECOVERY_KEY, session.withDek { dek -> sealing.sealRecovery(dek, kek) }) }
            } finally {
                kek.wipe()
            }
        }
    }

    /** Same as [keepPass], but waits until it is stored: a backup about to use it. */
    suspend fun keepPassNow(copy: PassKekCopy) = copy.use {
        store.put(PASS_KEY, session.withDek { dek -> sealing.sealPass(dek, it) })
    }

    /** Same as [keepRecovery], but waits until it is stored. Wipes [kek]. */
    suspend fun keepRecoveryNow(kek: ByteArray) {
        try {
            store.put(RECOVERY_KEY, session.withDek { dek -> sealing.sealRecovery(dek, kek) })
        } finally {
            kek.wipe()
        }
    }

    /**
     * The recovery key typed once (a device set up before phase 4b, SPEC 7.3): KEK_rec is kept only if the key opens
     * the current keyfile. Returns false for a wrong key. Throws [SessionLockedException] when locked.
     */
    suspend fun keepRecoveryFrom(recoveryKey: RecoveryKey): Boolean {
        val keyfile = withContext(io) { keyfiles.read().keyfile }
        val kek = try {
            sealing.recoveryKekFor(keyfile, recoveryKey)
        } catch (expected: CryptoException.WrongRecoveryKey) {
            return false
        }
        keepRecoveryNow(kek)
        return true
    }

    /**
     * Both copies, if they match the current keyfile; otherwise what must be typed. Throws [SessionLockedException]
     * when locked.
     */
    suspend fun forBackup(): BackupKeks {
        session.withDek { } // throws SessionLockedException when locked
        val keyfile = withContext(io) { keyfiles.read().keyfile }
        val pass = openPass()?.let { copy ->
            copy.takeIf { sealing.passMatches(keyfile, it) } ?: run { copy.close(); null }
        }
        // Review 4b-2 #5a: whatever happens below, the opened KEK_pass copy is not left unwiped.
        val recovery = try {
            openRecovery()?.let { kek ->
                kek.takeIf { sealing.recoveryMatches(keyfile, it) } ?: run { kek.wipe(); null }
            }
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only
            pass?.close()
            throw t
        }
        if (pass != null && recovery != null) return BackupKeks.Ready(pass, recovery)
        pass?.close()
        recovery?.wipe()
        return BackupKeks.Missing(needPassword = pass == null, needRecoveryKey = recovery == null)
    }

    private suspend fun keptPassMatches(keyfile: Keyfile): Boolean =
        openPass()?.use { sealing.passMatches(keyfile, it) } ?: false

    /** The kept copy of KEK_pass, or null when there is none or it does not open (another DEK, a damaged value). */
    private suspend fun openPass(): PassKekCopy? {
        val stored = store.get(PASS_KEY) ?: return null
        return unreadableAsNull { session.withDek { dek -> sealing.openPass(dek, stored) } }
    }

    private suspend fun openRecovery(): ByteArray? {
        val stored = store.get(RECOVERY_KEY) ?: return null
        return unreadableAsNull { session.withDek { dek -> sealing.openRecovery(dek, stored) } }
    }

    companion object {
        const val PASS_KEY = "kek_pass_copy"
        const val RECOVERY_KEY = "kek_rec_copy"
    }
}

private inline fun <T> unreadableAsNull(open: () -> T): T? = try {
    open()
} catch (expected: CryptoException) {
    null
}

/**
 * A background write that fails changes nothing that matters (see the class comment): the app locked, or the
 * database could not be written. Boundary of a background job: never crash the app for it.
 */
private suspend fun bestEffort(write: suspend () -> Unit) {
    try {
        write()
    } catch (expected: SessionLockedException) {
        // Locked meanwhile: written again at the next password unlock or asked at the next backup.
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
        // Boundary of a background job (database error): same as above; the next backup checks the copies.
        if (expected is kotlinx.coroutines.CancellationException) throw expected
    }
}
