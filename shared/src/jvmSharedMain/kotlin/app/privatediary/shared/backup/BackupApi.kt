package app.privatediary.shared.backup

import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.InputStream

/** Where a backup reads the diary from (4b: Room). Entries and attachments are streamed, never all in memory. */
interface BackupSource {
    fun manifest(): BackupManifest

    fun tags(): List<BackupTag>

    fun templates(): List<BackupTemplate>

    fun settings(): BackupSettings

    fun entries(): Sequence<BackupEntry>

    /** The plaintext of attachment [id]; read once, closed by the writer. */
    fun openAttachment(id: String): InputStream
}

/**
 * Where a restore puts the data (4b: Room, in ONE transaction). Data arrives before the end of the file is
 * authenticated: the sink must keep it provisional until [commit], which is called only after TAG_FINAL, no
 * trailing bytes and every attachment hash matched; on any error [abort] is called and the sink drops everything.
 */
interface BackupSink {
    fun begin(manifest: BackupManifest)

    fun tag(tag: BackupTag)

    fun template(template: BackupTemplate)

    fun settings(settings: BackupSettings)

    fun entry(entry: BackupEntry)

    /**
     * [data] holds exactly the bytes whose size and SHA-256 matched the manifest. The sink MUST read all of [data]
     * before it returns (for 4b: encrypt it to its provisional file now): the buffer behind it is wiped as soon as
     * this call returns, and a later read throws `IOException`.
     */
    fun attachment(info: BackupAttachmentInfo, data: InputStream)

    fun commit()

    fun abort()
}

/** How the writer gets the two key-encryption keys that wrap the backup key BK (SPEC 7.2, 7.3). */
sealed interface BackupWrapKeys {
    /** Manual backup: Argon2id over [password] with a NEW random salt and [params]. */
    class FromPassword(val password: Password, val params: KdfParams, val recoveryKek: ByteArray) : BackupWrapKeys

    /**
     * Automatic backup (SPEC 7.3): KEK_pass already derived (with [salt] and [params]) and KEK_rec, both kept in
     * settings_secure.
     */
    class FromKeks(
        val passKek: ByteArray,
        val salt: ByteArray,
        val params: KdfParams,
        val recoveryKek: ByteArray,
    ) : BackupWrapKeys
}

/** What opens a backup (SPEC 7, 6.3 input rules for the recovery key). */
sealed interface BackupSecret {
    class WithPassword(val password: Password) : BackupSecret

    class WithRecoveryKey(val key: RecoveryKey) : BackupSecret
}

/** What [BackupReader.verify] reports (SPEC 7.4). Dates are 'YYYY-MM-DD'; null for an empty backup. */
data class BackupSummary(
    val entries: Int,
    val attachments: Int,
    val tags: Int,
    val templates: Int,
    val firstDate: String?,
    val lastDate: String?,
    val createdAt: Long,
)
