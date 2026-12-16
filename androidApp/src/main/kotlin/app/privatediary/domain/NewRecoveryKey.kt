package app.privatediary.domain

import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.keyfile.Keyfile
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.secretEquals
import app.privatediary.shared.crypto.wipe
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * "New recovery key" (SPEC 4.15, 6.3): the password again (counted, SPEC 4.2), the 14 groups to write down, two of them
 * typed back, and only then the keyfile is written. Until that write the old key works and the new one opens nothing;
 * after it, the other way round.
 *
 * The new key lives only in this class's memory. The app in the background hides it ([hide]; the password shows it
 * again, as in onboarding). A lock drops it ([discard]), and so does leaving the screen.
 */
class NewRecoveryKey(
    private val keyfiles: KeyfileGateway,
    private val crypto: KeyCrypto,
    private val session: SessionManager,
    private val gate: PasswordGate,
    private val kekCopies: KekCopyKeeper,
    private val kdfDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val randomBytes: (Int) -> ByteArray = { Sodium.primitives.randomBytes(it) },
    private val constantTimeEquals: (ByteArray, ByteArray) -> Boolean = { a, b -> secretEquals(a, b) },
) {
    /** NONE: no new key waits. HIDDEN: one does, but must not be drawn. */
    enum class Stage { NONE, SHOWN, HIDDEN }

    enum class Confirmed { DONE, MISMATCH, GONE }

    private class Pending(val rotated: KeyfileService.RotatedRecovery, val groups: Pair<Int, Int>)

    private val guard = Any()
    private var pending: Pending? = null

    /** Grows at every [hide]: one that comes while Argon2id runs still hides the key (review phase-3e-1 #7). */
    private var hides = 0
    private val mutableDropped = MutableStateFlow(false)

    /**
     * A key that was shown went without being confirmed (a lock, or leaving the screen): the paper it was copied to is
     * worth nothing, and the user must hear so (review phase-3e-1 #9).
     */
    val dropped: StateFlow<Boolean> = mutableDropped.asStateFlow()
    private val mutable = MutableStateFlow(Stage.NONE)
    val stage: StateFlow<Stage> = mutable.asStateFlow()

    init {
        session.addLockListener(::discard)
    }

    /** Makes the new key. Nothing on disk changes yet. */
    suspend fun prepare(password: Password): UnlockInteractor.PasswordResult {
        val generation = session.lockGeneration()
        val seen = synchronized(guard) { hides }
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        val made = gate.run(KeyfileService.RotatedRecovery::close) {
            crypto.rotateRecoveryKey(loaded.keyfile, password)
        }
        return when (made) {
            is PasswordGate.Outcome.Ok -> {
                val groups = made.value.discardOnFailure(KeyfileService.RotatedRecovery::close) {
                    RecoveryConfirmation.pickTwoGroups(randomBytes)
                }
                if (keep(Pending(made.value, groups), generation, seen)) {
                    UnlockInteractor.PasswordResult.Success
                } else {
                    made.value.close()
                    UnlockInteractor.PasswordResult.Interrupted
                }
            }
            is PasswordGate.Outcome.Wrong -> UnlockInteractor.PasswordResult.Wrong(made.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> UnlockInteractor.PasswordResult.LockedOut(made.remainingMs)
        }
    }

    private fun keep(made: Pending, generation: Long, seen: Int): Boolean = synchronized(guard) {
        val open = session.state.value == SessionState.Unlocked && session.lockGeneration() == generation
        if (open) {
            pending?.rotated?.close()
            pending = made
            mutable.value = if (hides == seen) Stage.SHOWN else Stage.HIDDEN
        }
        open
    }

    /** The 14 groups to draw; empty when there is nothing to show. Strings, as in onboarding (SPEC 6.6). */
    fun groups(): List<String> = synchronized(guard) {
        if (mutable.value == Stage.SHOWN) pending?.rotated?.recoveryKey?.groups().orEmpty() else emptyList()
    }

    /** Which two groups to type back. */
    fun confirmationIndices(): Pair<Int, Int>? = synchronized(guard) { pending?.groups }

    fun hide() = synchronized(guard) {
        hides++
        if (pending != null) mutable.value = Stage.HIDDEN
    }

    /** Shows the same key again; the password is counted like everywhere. */
    suspend fun reveal(password: Password): UnlockInteractor.PasswordResult {
        val seen = synchronized(guard) { hides }
        val loaded = withContext(kdfDispatcher) { keyfiles.read() }
        return when (val r = gate.run { crypto.unlockWithPassword(loaded.keyfile, password).wipe() }) {
            is PasswordGate.Outcome.Ok -> {
                synchronized(guard) { if (pending != null && hides == seen) mutable.value = Stage.SHOWN }
                UnlockInteractor.PasswordResult.Success
            }
            is PasswordGate.Outcome.Wrong -> UnlockInteractor.PasswordResult.Wrong(r.lockoutMs)
            is PasswordGate.Outcome.LockedOut -> UnlockInteractor.PasswordResult.LockedOut(r.remainingMs)
        }
    }

    /**
     * The two groups were typed back: writes the keyfile. Throws [CryptoException] when it could not be written; the
     * old key then still works, and the new one is dropped.
     */
    suspend fun confirm(typedFirst: String, typedSecond: String): Confirmed {
        val taken = synchronized(guard) {
            val waiting = pending ?: return Confirmed.GONE
            val groups = waiting.rotated.recoveryKey.groups()
            val (i, j) = waiting.groups
            val ok = RecoveryConfirmation.matches(groups[i], typedFirst, constantTimeEquals) and
                RecoveryConfirmation.matches(groups[j], typedSecond, constantTimeEquals)
            if (ok) {
                pending = null // ours now: a lock from here on no longer drops it
                mutable.value = Stage.NONE
            }
            waiting.rotated.takeIf { ok }
        }
        return if (taken == null) Confirmed.MISMATCH else use(taken)
    }

    private suspend fun use(taken: KeyfileService.RotatedRecovery): Confirmed = taken.use {
        withContext(NonCancellable + kdfDispatcher) {
            keyfiles.replaceRecoverySlot(it)
            keepForBackups(it.recoveryKek)
        }
        Confirmed.DONE
    }

    /** SPEC 7.3: the copy of the new KEK_rec. If it cannot be kept, the next backup asks for the recovery key once. */
    private suspend fun keepForBackups(recoveryKek: ByteArray) {
        try {
            kekCopies.keepRecoveryNow(recoveryKek)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Locked meanwhile, or the database failed: see above. The new key is in use already; never fail for this.
        }
    }

    /** Drops the new key; the old one keeps working. */
    fun discard() = synchronized(guard) {
        if (pending != null) mutableDropped.value = true
        pending?.rotated?.close()
        pending = null
        mutable.value = Stage.NONE
    }

    /** The user has read about [dropped], or the diary it was for is gone. */
    fun forgetDropped() {
        mutableDropped.value = false
    }
}

/**
 * Only the `recovery` slot changes: the other slots are the ones on disk now (the DEK of a diary never changes). The
 * new slot was test-opened when it was made (SPEC 6.2).
 */
private fun KeyfileGateway.replaceRecoverySlot(rotated: KeyfileService.RotatedRecovery) {
    val current = read().keyfile
    val next = Keyfile(current.kdf, current.pass, rotated.keyfile.recovery, current.bio)
    try {
        write(next)
    } catch (e: CryptoException.KeyfileWriteFailed) {
        // It can fail after the new file is in place (its .prev not deleted): then the new key is the one that
        // works, and saying "failed" would leave the user with the wrong paper.
        if (!isInPlace(next)) throw e
    }
}

private fun KeyfileGateway.isInPlace(next: Keyfile): Boolean = try {
    read().keyfile.recovery.wrapped.ciphertext.contentEquals(next.recovery.wrapped.ciphertext)
} catch (expected: CryptoException) {
    false
}
