package app.privatediary.data.backup

import app.privatediary.shared.attachment.AttachmentCipher
import java.io.File
import java.io.IOException

/**
 * The encrypted attachment files of SPEC 3.4 (`noBackupFilesDir/att/<file_name>.bin`, format 6.4). Plaintext only
 * ever lives in memory: the caller wipes what [read] returns.
 */
class AttachmentFiles(private val dir: File, private val cipher: AttachmentCipher = AttachmentCipher()) {
    /**
     * The image of attachment [attachmentId], stored as [fileName] and encrypted with [fileKey] (not wiped here).
     * Throws `IOException` for a missing, unreadable or oversized file (checked before it is read), and the
     * `CryptoException` of [AttachmentCipher.decrypt] for a damaged one.
     */
    fun read(fileName: String, attachmentId: String, fileKey: ByteArray): ByteArray {
        val file = fileOf(fileName)
        if (file.length() > AttachmentCipher.maxFileBytes()) throw IOException("Attachment file too large")
        return cipher.decrypt(fileKey, attachmentId, file.readBytes())
    }

    private fun fileOf(fileName: String): File {
        // file_name is a random name chosen by the app (SPEC 3.2); anything else never leaves the folder.
        if (!SAFE_NAME.matches(fileName)) throw IOException("Unexpected attachment file name")
        return File(dir, "$fileName.bin")
    }

    private companion object {
        val SAFE_NAME = Regex("^[A-Za-z0-9_-]{1,64}$")
    }
}
