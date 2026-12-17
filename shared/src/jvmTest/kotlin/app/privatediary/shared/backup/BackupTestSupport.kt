package app.privatediary.shared.backup

import app.privatediary.shared.container.hex
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.SecretStream
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupCounts
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Smallest allowed Argon2id parameters (SPEC 6.1): fast, and still through the real limit checks. */
internal val TEST_KDF: KdfParams = KdfParams.of(KdfParams.MIN_OPS, KdfParams.MIN_MEM_BYTES)

internal fun randomHex(bytes: Int = 16): String =
    Sodium.primitives.randomBytes(bytes).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** A random password (SPEC 6.7: no hard-coded passwords in tests, except labelled fixtures). */
internal fun randomPasswordText(): String = "pw-" + randomHex()

internal fun uuid(): String = randomHex(16).let {
    "${it.substring(0, 8)}-${it.substring(8, 12)}-7${it.substring(13, 16)}-8${it.substring(17, 20)}-${it.substring(20)}"
}

internal fun sha256Hex(bytes: ByteArray) = hex(Sha256().hash(bytes))

/** An in-memory diary. Attachment bytes are kept to check the round trip. */
internal class MemorySource(
    val entries: List<BackupEntry>,
    val tags: List<BackupTag>,
    val templates: List<BackupTemplate>,
    val settings: BackupSettings,
    val attachments: Map<BackupAttachmentInfo, ByteArray>,
    val createdAt: Long = 1_800_000_000_000L,
) : BackupSource {
    var opened = 0

    override fun manifest() = BackupManifest(
        schemaVersion = 1,
        appVersion = "test",
        createdAt = createdAt,
        counts = BackupCounts(entries.size, tags.size, templates.size, attachments.size),
        attachments = attachments.keys.toList(),
    )

    override fun tags() = tags

    override fun templates() = templates

    override fun settings() = settings

    override fun entries() = entries.asSequence()

    override fun openAttachment(id: String): InputStream {
        opened++
        return ByteArrayInputStream(attachments.entries.single { it.key.id == id }.value)
    }
}

internal fun attachment(entryId: String, data: ByteArray, id: String = uuid()) = BackupAttachmentInfo(
    id = id, entryId = entryId, kind = "image", mime = "image/jpeg", size = data.size.toLong(),
    sha256 = sha256Hex(data), width = 10, height = 20, position = 0, createdAt = 1_800_000_000_000L,
)

/** Three entries (Vietnamese text is test data), two tags, a template, settings, two attachments of [imageBytes]. */
internal fun sampleSource(imageBytes: Int = 150_000): MemorySource {
    val e1 = BackupEntry(
        uuid(), "2026-11-02", 420, 1, 2, "Nhật ký", "Hôm nay **trời đẹp**", 4, true, origin = "android",
        wordCount = 4,
    )
    val e2 = BackupEntry(uuid(), "2026-12-03", 420, 3, 4, "", "Đi biển", origin = "desktop", originDevice = "lap")
    val e3 = BackupEntry(
        uuid(), "2025-01-01", 420, 5, 6, "cũ", "trong thùng rác", isDeleted = true, deletedAt = 7, origin = "android",
    )
    val t1 = BackupTag(uuid(), "Gia đình", 0xFF64B5F6.toInt())
    val t2 = BackupTag(uuid(), "Việc")
    val d1 = Sodium.primitives.randomBytes(imageBytes)
    val d2 = Sodium.primitives.randomBytes(imageBytes / 3)
    val a1 = attachment(e1.id, d1)
    val a2 = attachment(e1.id, d2)
    return MemorySource(
        entries = listOf(
            e1.copy(tagIds = listOf(t1.id, t2.id), attachmentIds = listOf(a1.id, a2.id)),
            e2.copy(tagIds = listOf(t2.id)),
            e3,
        ),
        tags = listOf(t1, t2),
        templates = listOf(BackupTemplate(uuid(), "Biết ơn", "# Ba điều biết ơn\n- ", 0)),
        settings = BackupSettings(mapOf("theme" to "dark", "week_start" to "monday")),
        attachments = linkedMapOf(a1 to d1, a2 to d2),
    )
}

internal fun verifyWith(file: ByteArray, password: String): Verified =
    BackupReader().verify(ByteArrayInputStream(file), BackupSecret.WithPassword(Password.fromChars(password)))

internal fun verifyWith(file: ByteArray, key: RecoveryKey): Verified =
    BackupReader().verify(ByteArrayInputStream(file), BackupSecret.WithRecoveryKey(key))

/** Records what a restore receives. */
internal class RecordingSink : BackupSink {
    var manifest: BackupManifest? = null
    val tags = mutableListOf<BackupTag>()
    val templates = mutableListOf<BackupTemplate>()
    var settings: BackupSettings? = null
    val entries = mutableListOf<BackupEntry>()
    val attachments = linkedMapOf<String, ByteArray>()
    var commits = 0
    var aborts = 0

    override fun begin(manifest: BackupManifest) {
        this.manifest = manifest
    }

    override fun tag(tag: BackupTag) {
        tags += tag
    }

    override fun template(template: BackupTemplate) {
        templates += template
    }

    override fun settings(settings: BackupSettings) {
        this.settings = settings
    }

    override fun entry(entry: BackupEntry) {
        entries += entry
    }

    override fun attachment(info: BackupAttachmentInfo, data: InputStream) {
        attachments[info.id] = data.readBytes()
    }

    override fun commit() {
        commits++
    }

    override fun abort() {
        aborts++
    }
}

internal fun passwordKeys(password: String, recovery: RecoveryKey, params: KdfParams = TEST_KDF) =
    BackupWrapKeys.FromPassword(Password.fromChars(password), params, recoveryKek(recovery))

internal fun writeBackup(source: BackupSource, keys: BackupWrapKeys, createdAt: Long = 1_800_000_000_000L): ByteArray =
    ByteArrayOutputStream().also { BackupWriter().write(it, source, keys, createdAt) }.toByteArray()

/** A `.pdbak` whose encrypted payload is [zip], exactly as given (to test the reader against hostile archives). */
internal fun encryptPayload(zip: ByteArray, keys: BackupWrapKeys): ByteArray =
    ByteArrayOutputStream().also { out ->
        BackupWriter().writePayload(out, keys, 1_800_000_000_000L) { it.write(zip) }
    }.toByteArray()

/** A ZIP with [files] in this order (names as given, even unsafe ones). */
internal fun zipOf(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bytes ->
    ZipOutputStream(bytes).use { zip ->
        for ((name, data) in files) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
    }
}.toByteArray()

/** Byte offset of the secretstream header (after magic, version, hdr_len and the header JSON). */
internal fun streamStart(file: ByteArray): Int {
    val hdrLen = ((file[6].toInt() and 0xFF) shl 24) or ((file[7].toInt() and 0xFF) shl 16) or
        ((file[8].toInt() and 0xFF) shl 8) or (file[9].toInt() and 0xFF)
    return 10 + hdrLen
}

internal const val FRAME = SecretStream.CHUNK_BYTES + SecretStream.ABYTES

/** The encrypted chunks of [file], in order. */
internal fun chunksOf(file: ByteArray): List<ByteArray> {
    val first = streamStart(file) + SecretStream.HEADER_BYTES
    return (first until file.size step FRAME).map { file.copyOfRange(it, minOf(it + FRAME, file.size)) }
}

internal fun withChunks(file: ByteArray, chunks: List<ByteArray>): ByteArray =
    file.copyOfRange(0, streamStart(file) + SecretStream.HEADER_BYTES) + chunks.fold(ByteArray(0)) { a, b -> a + b }

/**
 * Golden files are a compatibility promise (SPEC 7.2): regenerating never overwrites one. Fails before anything is
 * written if any of [files] exists.
 */
internal fun refuseExisting(vararg files: java.io.File) {
    val existing = files.filter { it.exists() }
    check(existing.isEmpty()) {
        "Golden file already exists, nothing written: ${existing.joinToString { it.name }}. " +
            "Delete it by hand first if a new format version really needs a new fixture."
    }
}

/** Creates [file] and writes it; fails (FileAlreadyExistsException) instead of replacing an existing file. */
internal fun writeNew(file: java.io.File, write: (java.io.OutputStream) -> Unit) {
    java.nio.file.Files.newOutputStream(file.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW).use(write)
}

/** Offset of the data of entry [name] in a ZIP written by [zipOf] (local header: 30 B + name, no extra field). */
private fun dataOffset(zip: ByteArray, name: String): Int {
    val encoded = name.encodeToByteArray()
    val at = (0..zip.size - encoded.size).first { i ->
        i >= 30 && zip[i - 30] == 'P'.code.toByte() && zip.copyOfRange(i, i + encoded.size).contentEquals(encoded)
    }
    return at + encoded.size
}

/** Hostile ZIPs whose damage is only seen while an entry's data is read (SPEC 7.1: still a bad archive). */
internal object BrokenZip {
    /** Flips bytes in the middle of the deflate data of [name]. */
    fun badDeflate(zip: ByteArray, name: String): ByteArray = zip.copyOf().also {
        val start = dataOffset(zip, name) + 2
        for (i in start until start + 8) it[i] = (it[i].toInt() xor 0x55).toByte()
    }

    /** Changes the CRC in the data descriptor that follows [name]'s data. */
    fun badCrc(zip: ByteArray, name: String): ByteArray = zip.copyOf().also {
        val signature = byteArrayOf(0x50, 0x4b, 0x07, 0x08)
        val dd = (dataOffset(zip, name) until zip.size - 4).first { i ->
            zip.copyOfRange(i, i + 4).contentEquals(signature)
        }
        it[dd + 4] = (it[dd + 4].toInt() xor 0x01).toByte()
    }

    /** Makes the local header of [name], a stored file, declare [size] bytes. */
    fun declare(zip: ByteArray, name: String, size: Int): ByteArray = zip.copyOf().also {
        val header = dataOffset(zip, name) - name.encodeToByteArray().size - LOCAL_HEADER
        for (field in listOf(COMPRESSED_SIZE, SIZE)) {
            for (i in 0 until Int.SIZE_BYTES) it[header + field + i] = (size ushr (i * Byte.SIZE_BITS)).toByte()
        }
    }

    private const val LOCAL_HEADER = 30
    private const val COMPRESSED_SIZE = 18
    private const val SIZE = 22

    /** Cuts the ZIP in the middle of [name]'s data (the central directory is gone too). */
    fun cutInside(zip: ByteArray, name: String): ByteArray = zip.copyOf(dataOffset(zip, name) + 4)
}

/** An input that fails with [error] after [goodBytes] bytes: a real I/O error of the source (disk, SAF). */
internal class FailingInput(private val data: ByteArray, private val goodBytes: Int, val error: java.io.IOException) :
    InputStream() {
    private var pos = 0

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (pos >= goodBytes) throw error
        val n = minOf(len, goodBytes - pos, data.size - pos)
        if (n <= 0) return -1
        data.copyInto(b, off, pos, pos + n)
        pos += n
        return n
    }
}
