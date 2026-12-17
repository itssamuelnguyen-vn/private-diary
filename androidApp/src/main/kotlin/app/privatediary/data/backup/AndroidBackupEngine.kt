package app.privatediary.data.backup

import android.content.ContentResolver
import android.content.Intent
import android.provider.OpenableColumns
import app.privatediary.domain.DeleteResult
import androidx.core.net.toUri
import android.provider.DocumentsContract
import app.privatediary.domain.BackupDocuments
import app.privatediary.domain.BackupEngine
import app.privatediary.domain.OpenedBackup
import app.privatediary.domain.RestoreReader
import app.privatediary.shared.backup.BackupReader
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSink
import app.privatediary.shared.backup.BackupSource
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.backup.BackupWriter
import app.privatediary.shared.backup.Verified
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** [BackupEngine] with the `shared` writer and reader over [source] (the diary in Room). */
class AndroidBackupEngine(
    private val source: () -> BackupSource,
    private val now: () -> Long = System::currentTimeMillis,
) : BackupEngine {
    override fun write(out: OutputStream, keys: BackupWrapKeys) = BackupWriter().write(out, source(), keys, now())

    override fun check() = BackupWriter().check(source())

    override fun verify(input: InputStream, secret: BackupSecret): BackupSummary =
        BackupReader().verify(input, secret).use { it.summary }

    override fun passKekFor(password: Password, params: KdfParams): PassKekCopy {
        val salt = Sodium.primitives.randomBytes(Argon2id.SALT_BYTES)
        return PassKekCopy(Argon2id().deriveKey(password, salt, params), salt, params)
    }

    override fun passwordSalt(input: InputStream): ByteArray = BackupReader().passwordSaltOf(input)
}

/** [RestoreReader] with the `shared` reader (SPEC 7.2: two passes over the same file). */
class AndroidRestoreReader : RestoreReader {
    private class Opened(val verified: Verified) : OpenedBackup {
        override val summary: BackupSummary get() = verified.summary

        override fun close() = verified.close()

        override fun toString() = "OpenedBackup(***)"
    }

    override fun open(input: InputStream, secret: BackupSecret): OpenedBackup =
        Opened(BackupReader().verify(input, secret))

    override fun read(input: InputStream, opened: OpenedBackup, sink: BackupSink) {
        BackupReader().read(input, (opened as Opened).verified.key, sink)
    }

    override fun passwordSalt(input: InputStream): ByteArray = BackupReader().passwordSaltOf(input)
}

/** [BackupDocuments] through the [ContentResolver] (documents picked with the Storage Access Framework). */
class SafBackupDocuments(private val resolver: ContentResolver) : BackupDocuments {
    override fun openOutput(uri: String): OutputStream =
        resolver.openOutputStream(uri.toUri(), "wt") ?: throw FileNotFoundException("No output stream")

    override fun openInput(uri: String): InputStream =
        resolver.openInputStream(uri.toUri()) ?: throw FileNotFoundException("No input stream")

    override fun delete(uri: String): DeleteResult = try {
        if (DocumentsContract.deleteDocument(resolver, uri.toUri())) DeleteResult.DELETED else DeleteResult.FAILED
    } catch (expected: FileNotFoundException) {
        DeleteResult.GONE // already deleted (review 4b-2 #1)
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
        // Boundary with the document provider (IOException, SecurityException, IllegalStateException, ...): the
        // document may still be there, and the user is told to delete it, by name.
        DeleteResult.FAILED
    }

    override fun keep(uri: String) {
        try {
            resolver.takePersistableUriPermission(uri.toUri(), READ_WRITE)
        } catch (expected: SecurityException) {
            // The provider grants no persistable permission: a kill then leaves the file for the user (named).
        }
    }

    override fun release(uri: String) {
        try {
            resolver.releasePersistableUriPermission(uri.toUri(), READ_WRITE)
        } catch (expected: SecurityException) {
            // Nothing was kept.
        }
    }

    override fun displayName(uri: String): String? = try {
        resolver.query(uri.toUri(), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
        // Boundary with the provider: a name is only for the user's information.
        null
    }

    override fun size(uri: String): Long? = try {
        resolver.query(uri.toUri(), arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
        // Boundary with the provider: unknown, so the document is treated as one that holds data and kept.
        null
    }

    private companion object {
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
