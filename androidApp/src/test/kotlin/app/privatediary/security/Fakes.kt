package app.privatediary.security

import app.privatediary.shared.crypto.keyfile.BioSlot
import javax.crypto.Cipher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

/** Controllable monotonic clock: there is deliberately no wall-clock time anywhere in the lock logic. */
class FakeClock(var elapsedMs: Long = 5_000_000L, var boot: Int? = 7) : MonotonicClock {
    override fun elapsedRealtimeMs(): Long = elapsedMs

    override fun bootCount(): Int? = boot
}

/**
 * Records every save, as the disk would see it. [load] and [save] yield, so two coroutines that use them for a
 * read-modify-write interleave and lose an update (review finding 8); [update] is atomic, like DataStore's.
 */
class InMemoryAttemptStore(var stored: AttemptRecord = AttemptRecord.NONE) : AttemptStore {
    val saves = mutableListOf<AttemptRecord>()
    private val mutex = Mutex()

    override suspend fun load(): AttemptRecord {
        yield()
        return stored
    }

    override suspend fun save(record: AttemptRecord) {
        yield()
        stored = record
        saves += record
    }

    override suspend fun update(transform: (AttemptRecord) -> AttemptRecord): AttemptRecord = mutex.withLock {
        val next = transform(stored)
        if (next != stored) {
            stored = next
            saves += next
        }
        next
    }
}

/**
 * Stands in for the Android Keystore key (review "Tests", fingerprint unlock). It encrypts nothing: [dekToReturn]
 * is handed back as "unwrapped". The `Cipher` objects are opaque tokens that are never initialised or used.
 */
class FakeBiometricKeys : BiometricKeys {
    var decryptError: Throwable? = null
    var unwrapError: Throwable? = null
    var encryptError: Throwable? = null
    var deleteError: Throwable? = null
    var deletes = 0
    var creates = 0
    val unwrapped = mutableListOf<ByteArray>()

    override fun createKey(): Boolean {
        creates++
        return false
    }

    override fun deleteKey() {
        deleteError?.let { throw it }
        deletes++
    }

    override fun encryptCipher(): Cipher {
        encryptError?.let { throw it }
        return token()
    }

    override fun decryptCipher(slot: BioSlot): Cipher {
        decryptError?.let { throw it }
        return token()
    }

    override fun wrapDek(cipher: Cipher, dek: ByteArray): BioSlot = slot()

    override fun unwrapDek(cipher: Cipher, slot: BioSlot): ByteArray {
        unwrapError?.let { throw it }
        return ByteArray(DEK_BYTES) { 7 }.also { unwrapped += it }
    }

    companion object {
        private const val DEK_BYTES = 32

        /** Dummy slot bytes; the fake never decrypts them. */
        fun slot(alias: String = KeystoreKeys.ALIAS) = BioSlot(alias, ByteArray(12), ByteArray(48))

        /** An uninitialised Cipher used only as an opaque handle, as BiometricPrompt would pass it back. */
        fun token(): Cipher = Cipher.getInstance("AES/GCM/NoPadding")
    }
}
