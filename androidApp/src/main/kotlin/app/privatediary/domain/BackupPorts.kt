package app.privatediary.domain

import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.Password
import java.io.InputStream
import java.io.OutputStream

/**
 * The `.pdbak` format of `shared` (writer, reader, Argon2id: reviewed in phase 4a/4b-1) over the diary, behind an
 * interface: JVM unit tests have no libsodium. Blocking: call on an IO thread.
 */
interface BackupEngine {
    /** Writes the whole diary to [out] with [keys] (SPEC 7.1, 7.2). The caller owns [keys] and [out]. */
    fun write(out: OutputStream, keys: BackupWrapKeys)

    /** Decrypts and checks all of [input] (SPEC 7.4); throws `BackupException`. Nothing is written anywhere. */
    fun verify(input: InputStream, secret: BackupSecret): BackupSummary

    /** KEK_pass for a separate backup password (SPEC 7.3): Argon2id with a new salt and [params]. Caller closes it. */
    fun passKekFor(password: Password, params: KdfParams): PassKekCopy
}

/** The user's documents (Storage Access Framework, SPEC 7.3), by URI string. Blocking: call on an IO thread. */
interface BackupDocuments {
    fun openOutput(uri: String): OutputStream

    fun openInput(uri: String): InputStream

    /** Deletes the document; false if it could not (already gone, no permission, provider error). */
    fun delete(uri: String): Boolean
}
