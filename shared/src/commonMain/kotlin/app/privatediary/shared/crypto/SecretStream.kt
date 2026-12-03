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
 * Encrypts and decrypts a whole value held in memory (an attachment, SPEC 6.4) as `header || chunk_1 .. chunk_n`.
 * Every chunk holds exactly 64 KiB of plaintext except the last, which is shorter (possibly empty, never longer)
 * and carries TAG_FINAL. [firstChunkAd] is the AD of the first chunk (attachment id, SPEC 6.4).
 *
 * [decrypt] returns plaintext only after the TAG_FINAL chunk authenticated AND no byte follows it. A truncated,
 * extended, reordered or modified input throws and returns nothing: no caller can show or store part of a stream
 * (SPEC 6.4, 6.7, review finding 4).
 */
class SecretStreamCipher(private val sodium: SodiumPrimitives = Sodium.primitives) {

    fun encrypt(key: ByteArray, plaintext: ByteArray, firstChunkAd: ByteArray? = null): ByteArray {
        requireSize(key, SecretStream.KEY_BYTES, "secretstream key")
        val chunkCount = maxOf(1, (plaintext.size + SecretStream.CHUNK_BYTES - 1) / SecretStream.CHUNK_BYTES)
        val out = ByteArray(SecretStream.HEADER_BYTES + plaintext.size + chunkCount * SecretStream.ABYTES)
        SecretStreamEncryptor(key, sodium).use { enc ->
            enc.header.copyInto(out)
            var outPos = SecretStream.HEADER_BYTES
            for (i in 0 until chunkCount) {
                val from = i * SecretStream.CHUNK_BYTES
                val piece = plaintext.copyOfRange(from, minOf(from + SecretStream.CHUNK_BYTES, plaintext.size))
                try {
                    val encrypted = enc.push(piece, isFinal = i == chunkCount - 1, ad = firstChunkAd.takeIf { i == 0 })
                    encrypted.copyInto(out, outPos)
                    outPos += encrypted.size
                } finally {
                    piece.wipe()
                }
            }
        }
        return out
    }

    fun decrypt(key: ByteArray, data: ByteArray, firstChunkAd: ByteArray? = null): ByteArray {
        requireSize(key, SecretStream.KEY_BYTES, "secretstream key")
        if (data.size < SecretStream.HEADER_BYTES + SecretStream.ABYTES) throw CryptoException.TruncatedStream()
        val body = data.size - SecretStream.HEADER_BYTES
        val chunkCount = (body + FRAME_BYTES - 1) / FRAME_BYTES
        // The last frame may be shorter than ABYTES (bytes appended after a full final chunk): it is rejected
        // below, but the buffer must not be undersized before that.
        val lastFrame = body - (chunkCount - 1) * FRAME_BYTES
        val out = ByteArray((chunkCount - 1) * SecretStream.CHUNK_BYTES + maxOf(0, lastFrame - SecretStream.ABYTES))
        var complete = false
        try {
            SecretStreamDecryptor(key, data.copyOfRange(0, SecretStream.HEADER_BYTES), sodium).use { dec ->
                var inPos = SecretStream.HEADER_BYTES
                var outPos = 0
                while (inPos < data.size) {
                    val frame = data.copyOfRange(inPos, minOf(inPos + FRAME_BYTES, data.size))
                    // Throws StreamFormat for any chunk after TAG_FINAL, so nothing may follow the final chunk.
                    val plain = dec.pull(frame, ad = firstChunkAd.takeIf { inPos == SecretStream.HEADER_BYTES })
                    plain.copyInto(out, outPos)
                    plain.wipe()
                    outPos += plain.size
                    inPos += frame.size
                }
                dec.finish()
            }
            complete = true
            return out
        } finally {
            if (!complete) out.wipe()
        }
    }

    private companion object {
        const val FRAME_BYTES = SecretStream.CHUNK_BYTES + SecretStream.ABYTES
    }
}

/**
 * Chunk-level stream encryption: chunks of at most 64 KiB plaintext, the last one with TAG_FINAL (SPEC 6.1, 6.4).
 * [header] must be stored with the data. [close] wipes the state (which holds the key) from memory.
 * `internal`: outside this module use [SecretStreamCipher]; streaming formats (`.pdbak`, phase 4) live in `shared`.
 */
internal class SecretStreamEncryptor(
    key: ByteArray,
    private val sodium: SodiumPrimitives = Sodium.primitives,
) : AutoCloseable {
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
 * Chunk-level stream decryption. Chunks after TAG_FINAL, unexpected tags and oversized chunks are rejected.
 *
 * WARNING (SPEC 6.4, 6.7): [pull] returns each chunk as soon as THAT chunk authenticates, but the stream may still
 * be truncated. Output of [pull] must not be shown, decoded, imported or written anywhere before [finish] returned
 * and the caller checked that no bytes follow the final chunk; on any error it must be wiped (or, for a database
 * import, rolled back). `internal` so that only code in this module, which is reviewed against this rule, can use it;
 * everything else uses [SecretStreamCipher].
 */
internal class SecretStreamDecryptor(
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
