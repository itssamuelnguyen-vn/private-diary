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
 *
 * Calls come in this order (the reader refuses an archive in any other order, SPEC 7.1): [begin], every [tag],
 * every [template], [settings], every [entry], every [attachment], then [commit] or [abort]. So a tag arrives
 * before the entries that use it and an entry before its attachments.
 */
interface BackupSink {
    fun begin(manifest: BackupManifest)

    fun tag(tag: BackupTag)

    fun template(template: BackupTemplate)

    /** Only allowed pairs ([BackupSettingKeys]); unknown keys and bad values were dropped by the reader. */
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

/**
 * How the writer gets the two key-encryption keys that wrap the backup key BK (SPEC 7.2, 7.3). Security: the caller
 * owns every key given here and wipes it after [BackupWriter.write] returns; the writer wipes only the KEK it derives
 * itself (FromPassword).
 */
sealed interface BackupWrapKeys {
    /**
     * Manual backup: Argon2id over [password] with a NEW random salt and [params]; [recoveryKek] from [recoveryKek]
     * (the function), 32 bytes.
     */
    class FromPassword(val password: Password, val params: KdfParams, val recoveryKek: ByteArray) : BackupWrapKeys {
        override fun toString() = "BackupWrapKeys.FromPassword(***)"
    }

    /**
     * Automatic backup (SPEC 7.3): KEK_pass already derived (with [salt], 16 bytes, and [params]) and KEK_rec, both
     * kept in settings_secure, 32 bytes each.
     */
    class FromKeks(
        val passKek: ByteArray,
        val salt: ByteArray,
        val params: KdfParams,
        val recoveryKek: ByteArray,
    ) : BackupWrapKeys {
        override fun toString() = "BackupWrapKeys.FromKeks(***)"
    }
}

/**
 * What opens a backup (SPEC 7, 6.3 input rules for the recovery key). The caller keeps ownership: the reader neither
 * closes nor wipes it.
 */
sealed interface BackupSecret {
    class WithPassword(val password: Password) : BackupSecret {
        override fun toString() = "BackupSecret.WithPassword(***)"
    }

    class WithRecoveryKey(val key: RecoveryKey) : BackupSecret {
        override fun toString() = "BackupSecret.WithRecoveryKey(***)"
    }

    /**
     * The check right after the app wrote a backup from the kept KEKs (SPEC 7.3): KEK_pass with the [salt] (16 bytes)
     * and [params] it was derived with, and KEK_rec, 32 bytes each. The header must carry that salt and those
     * parameters (or the password would not open the file: review 4b-2 #8), and both wraps must open, to the same BK;
     * otherwise [BackupReader.verify] throws (Corrupted, WrongPassword, WrongRecoveryKey). No Argon2id runs. A key of
     * the wrong size is a programming error (`CryptoException.InvalidInput`).
     */
    class WithKeks(
        val passKek: ByteArray,
        val salt: ByteArray,
        val params: KdfParams,
        val recoveryKek: ByteArray,
    ) : BackupSecret {
        override fun toString() = "BackupSecret.WithKeks(***)"
    }
}

/**
 * What [BackupReader.verify] reports (SPEC 7.4). Dates are 'YYYY-MM-DD'; null for an empty backup.
 * [ignoredSettings] counts the settings.json pairs dropped as not allowed ([BackupSettingKeys]).
 */
data class BackupSummary(
    val entries: Int,
    val attachments: Int,
    val tags: Int,
    val templates: Int,
    val firstDate: String?,
    val lastDate: String?,
    val createdAt: Long,
    val ignoredSettings: Int = 0,
)
