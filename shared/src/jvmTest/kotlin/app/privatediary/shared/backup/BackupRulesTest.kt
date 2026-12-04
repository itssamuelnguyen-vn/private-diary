package app.privatediary.shared.backup

import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * SPEC 7.1, 3.2: the content of a backup must be something a restore can write into the schema. The reader and the
 * writer share one set of rules (BackupRules), so "Check backup" never passes a file the restore would refuse, and
 * the phone never writes such a file.
 */
class BackupRulesTest {
    private val pw = randomPasswordText()
    private val keys = passwordKeys(pw, RecoveryKey.generate())
    private val json = Json { encodeDefaults = true }

    /** [source] as a raw archive, written without any check (a hostile or broken file). */
    private fun rawFile(source: MemorySource): ByteArray {
        val m = source.manifest()
        val files = listOf(
            "manifest.json" to json.encodeToString(BackupManifest.serializer(), m).encodeToByteArray(),
            "tags.json" to json.encodeToString(ListSerializer(BackupTag.serializer()), source.tags).encodeToByteArray(),
            "templates.json" to
                json.encodeToString(ListSerializer(BackupTemplate.serializer()), source.templates).encodeToByteArray(),
            "settings.json" to "{}".encodeToByteArray(),
            "entries.jsonl" to source.entries.joinToString("") {
                json.encodeToString(BackupEntry.serializer(), it) + "\n"
            }.encodeToByteArray(),
        ) + source.attachments.map { (info, data) -> "attachments/${info.id}" to data }
        return encryptPayload(zipOf(*files.toTypedArray()), keys)
    }

    /** Refused with [T] by the reader (as a raw file) and by the writer. */
    private inline fun <reified T : BackupException> refused(source: MemorySource) {
        assertFailsWith<T>("reader") { verifyWith(rawFile(source), pw) }
        assertFailsWith<T>("writer") { writeBackup(source, keys) }
    }

    private fun entry(id: String = uuid(), date: String = "2026-12-04", mood: Int? = 3, origin: String = "android") =
        BackupEntry(id, date, 420, 1, 2, "t", "b", mood, origin = origin)

    private fun only(vararg entries: BackupEntry, tags: List<BackupTag> = emptyList()) =
        MemorySource(entries.toList(), tags, emptyList(), BackupSettings(), emptyMap())

    @Test
    fun `accepts the sample diary through reader and writer`() {
        // Regression guard: valid content still round-trips.
        val file = writeBackup(sampleSource(1_000), keys)
        verifyWith(file, pw).use { assertEquals(3, it.summary.entries) }
        verifyWith(rawFile(sampleSource(1_000)), pw).close()
    }

    @Test
    fun `requires unique lower-case UUID entry ids`() {
        refused<BackupException.InvalidContent>(only(entry(id = "not-a-uuid")))
        refused<BackupException.InvalidContent>(only(entry(id = uuid().uppercase())))
        val id = uuid()
        refused<BackupException.InvalidContent>(only(entry(id = id), entry(id = id)))
    }

    @Test
    fun `requires a real entry date`() {
        for (bad in listOf("2026-02-31", "2026-02-29", "2026-13-01", "zzzz", "")) {
            refused<BackupException.InvalidContent>(only(entry(date = bad)))
        }
    }

    @Test
    fun `requires an empty mood or 1 to 5`() {
        refused<BackupException.InvalidContent>(only(entry(mood = 0)))
        refused<BackupException.InvalidContent>(only(entry(mood = 9)))
    }

    @Test
    fun `requires a known origin`() {
        refused<BackupException.InvalidContent>(only(entry(origin = "web")))
        refused<BackupException.InvalidContent>(only(entry(origin = "")))
        for (ok in listOf("android", "desktop", "import")) verifyWith(rawFile(only(entry(origin = ok))), pw).close()
    }

    @Test
    fun `requires unique tag ids and names, compared like the phone does`() {
        refused<BackupException.InvalidContent>(only(tags = listOf(BackupTag("x", "a"))))
        refused<BackupException.InvalidContent>(only(tags = listOf(BackupTag(uuid(), "  "))))
        val id = uuid()
        refused<BackupException.InvalidContent>(only(tags = listOf(BackupTag(id, "a"), BackupTag(id, "b"))))
        val nfd = Normalizer.normalize("đà lạt", Normalizer.Form.NFD)
        refused<BackupException.InvalidContent>(
            only(tags = listOf(BackupTag(uuid(), "Đà Lạt"), BackupTag(uuid(), nfd))),
        )
    }

    @Test
    fun `requires unique UUID template ids`() {
        val id = uuid()
        for (templates in listOf(
            listOf(BackupTemplate("x", "n", "b", 0)),
            listOf(BackupTemplate(id, "n", "b", 0), BackupTemplate(id, "m", "c", 1)),
        )) {
            refused<BackupException.InvalidContent>(
                MemorySource(emptyList(), emptyList(), templates, BackupSettings(), emptyMap()),
            )
        }
    }

    @Test
    fun `requires every tag id of an entry to be a tag of the backup, once`() {
        val tag = BackupTag(uuid(), "Việc")
        refused<BackupException.InvalidContent>(only(entry().copy(tagIds = listOf(uuid())), tags = listOf(tag)))
        refused<BackupException.InvalidContent>(
            only(entry().copy(tagIds = listOf(tag.id, tag.id)), tags = listOf(tag)),
        )
    }

    @Test
    fun `requires an image type, a SHA-256 and a size for every attachment`() {
        val e = entry()
        val data = Sodium.primitives.randomBytes(100)
        val good = attachment(e.id, data)
        for (bad in listOf(
            good.copy(kind = "video"),
            good.copy(mime = "text/html"),
            good.copy(sha256 = good.sha256.uppercase()),
            good.copy(sha256 = "00"),
            good.copy(size = -1),
            good.copy(entryId = "not-a-uuid"),
        )) {
            refused<BackupException.ManifestMismatch>(withAttachment(e, bad, data))
        }
    }

    @Test
    fun `requires every attachment to belong to exactly one entry with none left over`() {
        val a = entry()
        val b = entry()
        val data = Sodium.primitives.randomBytes(100)
        val info = attachment(a.id, data)
        fun source(vararg entries: BackupEntry) = MemorySource(
            entries.toList(), emptyList(), emptyList(), BackupSettings(),
            linkedMapOf(info to data),
        )
        // No entry refers to it.
        refused<BackupException.ManifestMismatch>(source(a, b))
        // Another entry than the one the manifest names refers to it.
        refused<BackupException.ManifestMismatch>(source(a, b.copy(attachmentIds = listOf(info.id))))
        // Referred to twice.
        refused<BackupException.ManifestMismatch>(source(a.copy(attachmentIds = listOf(info.id, info.id)), b))
        // An id that is not in the manifest.
        refused<BackupException.ManifestMismatch>(source(a.copy(attachmentIds = listOf(info.id, uuid())), b))
    }

    @Test
    fun `requires a real time zone offset and non-negative timestamps on entries`() {
        for (bad in listOf(
            entry().copy(tzOffsetMin = 1081),
            entry().copy(tzOffsetMin = -1081),
            entry().copy(tzOffsetMin = Int.MAX_VALUE),
            entry().copy(createdAt = -1), entry().copy(updatedAt = -1),
        )) {
            refused<BackupException.InvalidContent>(only(bad))
        }
        // The edges pass.
        for (ok in listOf(entry().copy(tzOffsetMin = 1080), entry().copy(tzOffsetMin = -1080, createdAt = 0))) {
            verifyWith(rawFile(only(ok)), pw).close()
        }
    }

    @Test
    fun `requires sane attachment dimensions, position and time`() {
        val e = entry()
        val data = Sodium.primitives.randomBytes(100)
        val good = attachment(e.id, data)
        for (bad in listOf(
            good.copy(width = 0), good.copy(height = 0), good.copy(width = -5), good.copy(height = Int.MAX_VALUE),
            good.copy(width = 16_385), good.copy(position = -1), good.copy(createdAt = -1),
        )) {
            refused<BackupException.ManifestMismatch>(withAttachment(e, bad, data))
        }
        for (ok in listOf(good.copy(width = null, height = null), good.copy(width = 16_384, height = 1))) {
            verifyWith(rawFile(withAttachment(e, ok, data)), pw).close()
        }
    }

    /** One entry owning one attachment described by [info]. */
    private fun withAttachment(e: BackupEntry, info: BackupAttachmentInfo, data: ByteArray) = MemorySource(
        listOf(e.copy(attachmentIds = listOf(info.id))), emptyList(), emptyList(),
        BackupSettings(), linkedMapOf(info to data),
    )
}
