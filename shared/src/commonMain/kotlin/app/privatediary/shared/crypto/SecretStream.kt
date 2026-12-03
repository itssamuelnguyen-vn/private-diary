package app.privatediary.shared.crypto

/** Constants of `crypto_secretstream_xchacha20poly1305` (SPEC 6.1). */
object SecretStream {
    const val KEY_BYTES = 32
    const val HEADER_BYTES = 24
    const val ABYTES = 17
    const val CHUNK_BYTES = 64 * 1024

    const val TAG_MESSAGE: Byte = 0
    const val TAG_PUSH: Byte = 1
    const val TAG_REKEY: Byte = 2
    const val TAG_FINAL: Byte = 3
}

/**
 * Stream encryption in chunks of at most 64 KiB plaintext; the last chunk carries TAG_FINAL (SPEC 6.1, 6.4).
 * [header] must be stored with the data. [close] wipes the state (which holds the key) from memory.
 */
class SecretStreamEncryptor(key: ByteArray, private val sodium: SodiumPrimitives = Sodium.primitives) : AutoCloseable {
    val header: ByteArray = ByteArray(SecretStream.HEADER_BYTES)
    private val state: SecretStreamState
    private var finished = false

    init {
        requireSize(key, SecretStream.KEY_BYTES, "secretstream key")
        state = sodium.secretStreamInitPush(key, header)
    }

    fun push(chunk: ByteArray, isFinal: Boolean, ad: ByteArray? = null): ByteArray {
        if (finished) throw CryptoException.StreamFormat("The final chunk was already written")
        if (chunk.size > SecretStream.CHUNK_BYTES) throw CryptoException.InvalidInput("Chunk larger than 64 KiB")
        val tag = if (isFinal) SecretStream.TAG_FINAL else SecretStream.TAG_MESSAGE
        val out = sodium.secretStreamPush(state, chunk, ad, tag)
        if (isFinal) finished = true
        return out
    }

    override fun close() = state.close()
}

/**
 * Stream decryption. Every chunk is authenticated before it is returned; the caller may treat the data as complete
 * only after [finish] returns (no TAG_FINAL means truncated). Chunks after TAG_FINAL, unexpected tags and
 * oversized chunks are rejected.
 */
class SecretStreamDecryptor(
    key: ByteArray,
    header: ByteArray,
    private val sodium: SodiumPrimitives = Sodium.primitives,
) : AutoCloseable {
    private val state: SecretStreamState

    var isComplete: Boolean = false
        private set

    init {
        requireSize(key, SecretStream.KEY_BYTES, "secretstream key")
        requireSize(header, SecretStream.HEADER_BYTES, "secretstream header")
        state = sodium.secretStreamInitPull(header, key) ?: throw CryptoException.AuthenticationFailed()
    }

    fun pull(encryptedChunk: ByteArray, ad: ByteArray? = null): ByteArray {
        checkCanPull(encryptedChunk)
        val pulled = sodium.secretStreamPull(state, encryptedChunk, ad) ?: throw CryptoException.AuthenticationFailed()
        if (pulled.tag != SecretStream.TAG_MESSAGE && pulled.tag != SecretStream.TAG_FINAL) {
            pulled.message.wipe()
            throw CryptoException.StreamFormat("Unexpected secretstream tag")
        }
        if (pulled.tag == SecretStream.TAG_FINAL) isComplete = true
        return pulled.message
    }

    /** Throws [CryptoException.TruncatedStream] if the stream has not reached TAG_FINAL. */
    fun finish() {
        if (!isComplete) throw CryptoException.TruncatedStream()
    }

    override fun close() = state.close()

    private fun checkCanPull(encryptedChunk: ByteArray) {
        val error = when {
            isComplete -> CryptoException.StreamFormat("Data after the final chunk")
            encryptedChunk.size > SecretStream.CHUNK_BYTES + SecretStream.ABYTES ->
                CryptoException.StreamFormat("Chunk larger than 64 KiB")
            encryptedChunk.size < SecretStream.ABYTES -> CryptoException.AuthenticationFailed()
            else -> null
        }
        if (error != null) throw error
    }
}
