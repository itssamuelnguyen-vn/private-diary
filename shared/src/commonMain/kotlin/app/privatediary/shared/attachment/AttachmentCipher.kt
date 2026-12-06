package app.privatediary.shared.attachment

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.SecretStream
import app.privatediary.shared.crypto.SecretStreamCipher
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives

/**
 * The encrypted attachment file of the phone (SPEC 3.4, 6.4), version 1:
 * `"PDAT" (4 B) | version u8 = 1 | secretstream header (24 B) | chunk_1 .. chunk_n`. Chunks of at most 64 KiB of
 * plaintext + 17 B; the last one carries TAG_FINAL. The AD of the first chunk is the attachment id (UTF-8), so a file
 * moved to another attachment does not open. The key is the attachment's own random `file_key` (32 B, kept in the
 * database).
 *
 * [decrypt] returns the image only after TAG_FINAL authenticated and no byte follows it: a file cut short, extended or
 * changed anywhere throws and nothing of it is returned (SPEC 6.4, 6.7). Images are at most [MAX_PLAINTEXT_BYTES]
 * (SPEC 7.1), so a whole file fits in memory; the caller wipes the plaintext it gets or gives.
 */
class AttachmentCipher(sodium: SodiumPrimitives = Sodium.primitives) {
    private val stream = SecretStreamCipher(sodium)

    /**
     * The file for [plaintext] of attachment [attachmentId], with a new random stream header. [fileKey] and
     * [plaintext] are not wiped: the caller owns them. Throws [CryptoException.InvalidInput] for an image larger than
     * [MAX_PLAINTEXT_BYTES], a key that is not 32 bytes or an empty id.
     */
    fun encrypt(fileKey: ByteArray, attachmentId: String, plaintext: ByteArray): ByteArray {
        if (plaintext.size > MAX_PLAINTEXT_BYTES) throw CryptoException.InvalidInput("Attachment larger than 32 MiB")
        val body = stream.encrypt(fileKey, plaintext, ad(attachmentId))
        return PREFIX + body
    }

    /**
     * The plaintext of [file]. Throws [CryptoException.StreamFormat] for a file that is not attachment file version 1
     * or is too large, [CryptoException.TruncatedStream] without TAG_FINAL, [CryptoException.AuthenticationFailed]
     * for a wrong key, a wrong id or any changed byte; [CryptoException.InvalidInput] for a key that is not 32 bytes
     * or an empty id. The caller should check the file's length against [maxFileBytes] BEFORE reading it into memory
     * (the check here only runs once it is read). The returned plaintext belongs to the caller, who wipes it.
     */
    fun decrypt(fileKey: ByteArray, attachmentId: String, file: ByteArray): ByteArray {
        val ad = ad(attachmentId)
        formatError(file)?.let { throw it }
        return stream.decrypt(fileKey, file.copyOfRange(PREFIX.size, file.size), ad)
    }

    /** Why [file] is not attachment file version 1 of a valid size, checked before anything is decrypted. */
    private fun formatError(file: ByteArray): CryptoException? = when {
        file.size > maxFileBytes() -> CryptoException.StreamFormat("Attachment file too large")
        file.size < PREFIX.size || !file.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) ->
            CryptoException.StreamFormat("Not an attachment file")
        file[MAGIC.size] != VERSION -> CryptoException.StreamFormat("Unsupported attachment file version")
        else -> null
    }

    private fun ad(attachmentId: String): ByteArray {
        if (attachmentId.isEmpty()) throw CryptoException.InvalidInput("Empty attachment id")
        return attachmentId.encodeToByteArray()
    }

    companion object {
        const val KEY_BYTES = SecretStream.KEY_BYTES
        const val VERSION: Byte = 1

        /** SPEC 7.1: an image is at most 32 MiB. */
        const val MAX_PLAINTEXT_BYTES = 32 * 1024 * 1024

        private val MAGIC = "PDAT".encodeToByteArray()
        private val PREFIX = MAGIC + VERSION

        /** The size of the file of a [MAX_PLAINTEXT_BYTES] image: anything larger is not a valid file. */
        fun maxFileBytes(): Int {
            val chunks = MAX_PLAINTEXT_BYTES / SecretStream.CHUNK_BYTES + 1
            return PREFIX.size + SecretStream.HEADER_BYTES + MAX_PLAINTEXT_BYTES + chunks * SecretStream.ABYTES
        }
    }
}
