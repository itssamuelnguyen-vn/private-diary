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

    /** Throws the `BackupException` that would refuse the diary (limits, tags), before any file is opened. */
    fun check()

    /** Decrypts and checks all of [input] (SPEC 7.4); throws `BackupException`. Nothing is written anywhere. */
    fun verify(input: InputStream, secret: BackupSecret): BackupSummary

    /** KEK_pass for a separate backup password (SPEC 7.3): Argon2id with a new salt and [params]. Caller closes it. */
    fun passKekFor(password: Password, params: KdfParams): PassKekCopy

    /** The salt of the password wrap, from the header only (review 4b-2 #6); throws `BackupException`. */
    fun passwordSalt(input: InputStream): ByteArray
}

/** The user's documents (Storage Access Framework, SPEC 7.3), by URI string. Blocking: call on an IO thread. */
interface BackupDocuments {
    fun openOutput(uri: String): OutputStream

    fun openInput(uri: String): InputStream

    /** Deletes the document: [DeleteResult.GONE] when it was already gone; never throws. */
    fun delete(uri: String): DeleteResult

    /** Keeps the access to [uri] across a process death (persistable permission, review 4b-2 #2); best effort. */
    fun keep(uri: String)

    /** Gives that access back once the backup is done or the document deleted; best effort. */
    fun release(uri: String)

    /** The name the provider shows for [uri], or null. */
    fun displayName(uri: String): String?

    /**
     * The size in bytes the provider reports for [uri], or null when it does not say. Only an exactly empty document
     * is known to be the one a save picker just created: a non-empty one is an existing file the user chose to
     * overwrite (review fix-trash-purge-and-picker #1).
     */
    fun size(uri: String): Long? = null
}
