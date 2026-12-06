package app.privatediary.data.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import app.privatediary.domain.BackupDocuments
import app.privatediary.domain.BackupEngine
import app.privatediary.shared.backup.BackupReader
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSource
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.backup.BackupWriter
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

    override fun verify(input: InputStream, secret: BackupSecret): BackupSummary =
        BackupReader().verify(input, secret).use { it.summary }

    override fun passKekFor(password: Password, params: KdfParams): PassKekCopy {
        val salt = Sodium.primitives.randomBytes(Argon2id.SALT_BYTES)
        return PassKekCopy(Argon2id().deriveKey(password, salt, params), salt, params)
    }
}

/** [BackupDocuments] through the [ContentResolver] (documents picked with the Storage Access Framework). */
class SafBackupDocuments(private val resolver: ContentResolver) : BackupDocuments {
    override fun openOutput(uri: String): OutputStream =
        resolver.openOutputStream(Uri.parse(uri), "wt") ?: throw FileNotFoundException("No output stream")

    override fun openInput(uri: String): InputStream =
        resolver.openInputStream(Uri.parse(uri)) ?: throw FileNotFoundException("No input stream")

    override fun delete(uri: String): Boolean = try {
        DocumentsContract.deleteDocument(resolver, Uri.parse(uri))
    } catch (expected: IOException) {
        false
    } catch (expected: SecurityException) {
        false
    } catch (expected: IllegalArgumentException) {
        false
    } catch (expected: UnsupportedOperationException) {
        false
    }
}
