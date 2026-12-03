package app.privatediary.shared.crypto

/** Smallest allowed Argon2id parameters (SPEC 6.1): fast tests that still go through the real limit checks. */
internal val TEST_KDF: KdfParams = KdfParams.of(KdfParams.MIN_OPS, KdfParams.MIN_MEM_BYTES)

internal val sodium: SodiumPrimitives get() = Sodium.primitives

/** A new random password on every call (SPEC 6.7: no hard-coded passwords, even in tests). */
internal fun randomPassword(): Password = Password.fromChars(randomText())

internal fun randomText(bytes: Int = 18): String =
    sodium.randomBytes(bytes).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

internal fun ByteArray.withBitFlipped(index: Int, bit: Int = 0): ByteArray =
    copyOf().also { it[index] = (it[index].toInt() xor (1 shl bit)).toByte() }

/** Wraps the real primitives and counts calls, to prove a step was rejected BEFORE any KDF ran. */
internal class CountingSodium(private val delegate: SodiumPrimitives = Sodium.primitives) :
    SodiumPrimitives by delegate {
    var argon2Calls = 0
        private set
    var kdfCalls = 0
        private set

    override fun argon2id(
        outputBytes: Int,
        password: ByteArray,
        salt: ByteArray,
        opsLimit: Long,
        memLimitBytes: Long,
    ): ByteArray {
        argon2Calls++
        return delegate.argon2id(outputBytes, password, salt, opsLimit, memLimitBytes)
    }

    override fun kdfDerive(outputBytes: Int, subkeyId: Long, context: ByteArray, key: ByteArray): ByteArray {
        kdfCalls++
        return delegate.kdfDerive(outputBytes, subkeyId, context, key)
    }
}

internal fun hexBytes(s: String): ByteArray =
    ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
