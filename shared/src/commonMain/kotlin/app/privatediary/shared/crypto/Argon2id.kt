package app.privatediary.shared.crypto

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Argon2id parameters. They can only be created through [of], so no instance outside the SPEC 6.1 limits exists:
 * mem < 32 MiB or ops < 2 (security downgrade) and mem > 1 GiB or ops > 10 (malicious file freezing the device)
 * are rejected.
 */
class KdfParams private constructor(val opsLimit: Long, val memLimitBytes: Long) {

    override fun equals(other: Any?): Boolean =
        other is KdfParams && other.opsLimit == opsLimit && other.memLimitBytes == memLimitBytes

    override fun hashCode(): Int = HASH_MULTIPLIER * opsLimit.hashCode() + memLimitBytes.hashCode()

    override fun toString(): String = "KdfParams(ops=$opsLimit, mem=$memLimitBytes)"

    companion object {
        private const val MIB = 1024L * 1024
        private const val HASH_MULTIPLIER = 31

        const val MIN_OPS = 2L
        const val MAX_OPS = 10L
        const val MIN_MEM_BYTES = 32 * MIB
        const val MAX_MEM_BYTES = 1024 * MIB

        fun of(opsLimit: Long, memLimitBytes: Long): KdfParams {
            if (opsLimit !in MIN_OPS..MAX_OPS || memLimitBytes !in MIN_MEM_BYTES..MAX_MEM_BYTES) {
                throw CryptoException.KdfParamsOutOfRange()
            }
            return KdfParams(opsLimit, memLimitBytes)
        }

        /** Android default: mem 64 MiB, ops 3. */
        val ANDROID_DEFAULT: KdfParams = of(3, 64 * MIB)

        /** Slow Android devices (first measurement above 1.5 s): mem 32 MiB, ops 4. */
        val ANDROID_LOW: KdfParams = of(4, 32 * MIB)

        /** Desktop: mem 256 MiB, ops 3. */
        val DESKTOP: KdfParams = of(3, 256 * MIB)
    }
}

/**
 * A password as NFC-normalized UTF-8 bytes (SPEC 6.1). Created with `Password.fromChars` (jvmShared), so there is
 * no way to feed non-normalized bytes into the KDF. [close] wipes the bytes from memory.
 */
class Password internal constructor(internal val bytes: ByteArray) : AutoCloseable {
    private var closed = false

    override fun close() {
        closed = true
        bytes.wipe()
    }

    /**
     * The number of Unicode code points of the password after NFC, as the KDF sees it: the length that password rules
     * count ("at least 10 characters", SPEC 4.1, 5.1, 5.4). Counted on the UTF-8 bytes (every byte that is not a
     * continuation byte `10xxxxxx` starts a code point), so no extra `String` copy of the password is made (review
     * 5b #7b). Throws `IllegalStateException` after [close], when the wiped bytes no longer hold the password.
     */
    fun codePointCount(): Int {
        check(!closed) { "Password already closed" }
        return bytes.count { (it.toInt() and UTF8_CONTINUATION_MASK) != UTF8_CONTINUATION_BITS }
    }

    companion object {
        private const val UTF8_CONTINUATION_MASK = 0xC0
        private const val UTF8_CONTINUATION_BITS = 0x80
    }
}

/** Argon2id v1.3 through `crypto_pwhash` (SPEC 6.1). */
class Argon2id(private val sodium: SodiumPrimitives = Sodium.primitives) {

    /** Checks salt and parameters BEFORE running the KDF. Returns a 32-byte key; the caller must [wipe] it. */
    fun deriveKey(password: Password, salt: ByteArray, params: KdfParams): ByteArray {
        requireSize(salt, SALT_BYTES, "Argon2id salt")
        // A KdfParams cannot be out of range; checked again in case this class is misused.
        KdfParams.of(params.opsLimit, params.memLimitBytes)
        return sodium.argon2id(KEY_BYTES, password.bytes, salt, params.opsLimit, params.memLimitBytes)
    }

    /** Runs the KDF once with a random password and salt and returns how long it took. */
    fun measure(params: KdfParams): Duration {
        val password = Password(sodium.randomBytes(KEY_BYTES))
        val start = TimeSource.Monotonic.markNow()
        password.use { deriveKey(it, sodium.randomBytes(SALT_BYTES), params).wipe() }
        return start.elapsedNow()
    }

    /** Measures [preferred] on this device; above 1.5 s use [fallback] (SPEC 6.1). */
    fun calibrate(
        preferred: KdfParams = KdfParams.ANDROID_DEFAULT,
        fallback: KdfParams = KdfParams.ANDROID_LOW,
    ): KdfParams = chooseParams(measure(preferred), preferred, fallback)

    companion object {
        const val SALT_BYTES = 16
        const val KEY_BYTES = 32
        val CALIBRATION_BUDGET: Duration = 1500.milliseconds

        fun chooseParams(measured: Duration, preferred: KdfParams, fallback: KdfParams): KdfParams =
            if (measured > CALIBRATION_BUDGET) fallback else preferred
    }
}
