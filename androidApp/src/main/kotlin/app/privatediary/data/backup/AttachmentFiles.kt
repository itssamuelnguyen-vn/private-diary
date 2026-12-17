package app.privatediary.data.backup

import app.privatediary.data.Uuid7
import app.privatediary.domain.AttachmentStore
import app.privatediary.domain.StoredAttachment
import app.privatediary.shared.attachment.AttachmentCipher
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.wipe
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/** The file can never be read: it is missing, too large to be one of the app's, or has a name the app never gives. */
class AttachmentLostException(message: String) : IOException(message)

/**
 * The encrypted attachment files of SPEC 3.4 (`noBackupFilesDir/att/<file_name>.bin`, format 6.4). Plaintext only
 * ever lives in memory: the caller wipes what [read] returns, and [write] encrypts before anything reaches the disk.
 */
class AttachmentFiles(
    private val dir: File,
    private val cipher: AttachmentCipher = AttachmentCipher(),
    private val randomBytes: (Int) -> ByteArray = Sodium.primitives::randomBytes,
    private val newName: () -> String = { Uuid7.generate().replace("-", "") },
    private val sync: (FileDescriptor) -> Unit = FileDescriptor::sync,
) : AttachmentStore {
    /**
     * The image of attachment [attachmentId], stored as [fileName] and encrypted with [fileKey] (not wiped here).
     * Throws [AttachmentLostException] for a missing or oversized file (checked before it is read), another
     * `IOException` when it cannot be read this time, and the `CryptoException` of [AttachmentCipher.decrypt] for a
     * damaged one.
     */
    fun read(fileName: String, attachmentId: String, fileKey: ByteArray): ByteArray {
        val file = fileOf(fileName)
        if (!file.exists()) throw AttachmentLostException("Attachment file missing")
        if (file.length() > AttachmentCipher.maxFileBytes()) throw AttachmentLostException("Attachment file too large")
        return cipher.decrypt(fileKey, attachmentId, file.readBytes())
    }

    /**
     * A new file for [attachmentId] (a restore, SPEC 7.5): a fresh random key and a random name (SPEC 3.2), so no
     * name or key is ever reused. A file that could not be written completely is deleted before this throws.
     */
    override fun write(attachmentId: String, plaintext: ByteArray): StoredAttachment {
        val key = randomBytes(AttachmentCipher.KEY_BYTES)
        try {
            val name = newName()
            writeFile(fileOf(name), cipher.encrypt(key, attachmentId, plaintext))
            return StoredAttachment(name, key)
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only
            key.wipe()
            throw t
        }
    }

    private fun writeFile(file: File, encrypted: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Attachment folder not created")
        writeDurably(file, encrypted, sync)
    }

    override fun delete(fileName: String): Boolean = try {
        val file = fileOf(fileName)
        file.delete() || !file.exists()
    } catch (expected: IOException) {
        false // not a name the app made: never touched
    } catch (expected: SecurityException) {
        false
    }

    private fun fileOf(fileName: String): File {
        // file_name is a random name chosen by the app (SPEC 3.2); anything else never leaves the folder.
        if (!AttachmentSweep.SAFE_NAME.matches(fileName)) {
            throw AttachmentLostException("Unexpected attachment file name")
        }
        return File(dir, "$fileName.bin")
    }
}

/**
 * Writes [bytes] into the new [file] and forces them to the disk ([sync], then the folder), so a row committed after
 * this never outlives its file, even if the phone loses power (SPEC 3.4; review phase-3a #5). Throws `IOException`;
 * an incomplete file is deleted first.
 */
internal fun writeDurably(file: File, bytes: ByteArray, sync: (FileDescriptor) -> Unit = FileDescriptor::sync) {
    try {
        FileOutputStream(file).use {
            it.write(bytes)
            sync(it.fd)
        }
    } catch (e: IOException) {
        file.delete()
        throw e
    }
    try {
        FileChannel.open(checkNotNull(file.parentFile).toPath(), StandardOpenOption.READ).use { it.force(true) }
    } catch (expected: IOException) {
        // No folder fsync on this file system (Windows, where the JVM tests run); the file itself is on the disk.
    }
}

/**
 * Deletes attachment files that no row refers to (safety addition 2 of the 4b plan): left by a restore killed before
 * its commit, by the images a committed restore replaced, or by purged entries. Runs only when the database opens,
 * before anything is written in that session (the hourly purge deletes only its own files); only in the app's own
 * attachment folder;
 * only `<name>.bin` files with a name the app could have made; and never a file changed in the last [graceMs] (one
 * being written right now, before its row is inserted).
 */
object AttachmentSweep {
    internal val SAFE_NAME = Regex("^[A-Za-z0-9_-]{1,64}$")

    /** Ten minutes: far more than writing one image file and inserting its row. */
    const val GRACE_MS = 10L * 60 * 1000

    /** Deletes the file of [fileName] (a purged row's), if it is a name the app could have made; best effort. */
    fun deleteOne(dir: File, fileName: String) {
        if (!SAFE_NAME.matches(fileName)) return
        try {
            File(dir, "$fileName.bin").delete()
        } catch (expected: SecurityException) {
            // Left for the open-time sweep.
        }
    }

    /** Returns how many files were deleted. [referenced] holds the `file_name` of every attachment row. */
    fun sweep(dir: File, referenced: Set<String>, now: Long, graceMs: Long = GRACE_MS): Int {
        val candidates = dir.listFiles() ?: return 0
        var deleted = 0
        for (file in candidates) {
            val name = file.name.removeSuffix(".bin")
            val ours = file.isFile && file.name.endsWith(".bin") && SAFE_NAME.matches(name)
            val orphan = ours && name !in referenced
            if (orphan && now - file.lastModified() > graceMs && file.delete()) deleted++
        }
        return deleted
    }
}
