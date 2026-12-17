package app.privatediary.shared.backup

import app.privatediary.shared.container.putStoredFile
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.BackupCounts
import app.privatediary.shared.model.BackupManifest
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** SPEC 7.1, 7.2: only the listed names, no unsafe path, no duplicate, zip bomb limits, attachment hashes. */
class BackupZipTest {
    private val pw = randomPasswordText()
    private val keys = passwordKeys(pw, RecoveryKey.generate())

    private fun manifest(vararg attachments: app.privatediary.shared.model.BackupAttachmentInfo, entries: Int = 0) =
        Json.encodeToString(
            BackupManifest(
                schemaVersion = 1, appVersion = "t", createdAt = 1,
                counts = BackupCounts(entries, 0, 0, attachments.size), attachments = attachments.toList(),
            ),
        ).encodeToByteArray()

    /** One valid entry that owns [attachments], as an entries.jsonl file. */
    private fun ownerOf(id: String, vararg attachments: String) = (
        Json.encodeToString(
            app.privatediary.shared.model.BackupEntry(
                id, "2026-12-04", 420, 1, 1, origin = "android", attachmentIds = attachments.toList(),
            ),
        ) + "\n"
        ).encodeToByteArray()

    private val base: List<Pair<String, ByteArray>> = listOf(
        "manifest.json" to manifest(),
        "tags.json" to "[]".encodeToByteArray(),
        "templates.json" to "[]".encodeToByteArray(),
        "settings.json" to "{}".encodeToByteArray(),
        "entries.jsonl" to ByteArray(0),
    )

    private fun verify(zip: ByteArray, limits: BackupLimits = BackupLimits.DEFAULT) = BackupReader(limits = limits)
        .verify(ByteArrayInputStream(encryptPayload(zip, keys)), BackupSecret.WithPassword(Password.fromChars(pw)))

    private inline fun <reified T : Throwable> rejected(
        files: List<Pair<String, ByteArray>>,
        limits: BackupLimits = BackupLimits.DEFAULT,
    ): T = assertFailsWith<T> { verify(zipOf(*files.toTypedArray()), limits) }

    /** Rejected as too large, by the limit named [what]. */
    private fun tooLarge(what: String, files: List<Pair<String, ByteArray>>, limits: BackupLimits) {
        assertEquals(what, rejected<BackupException.TooLarge>(files, limits).what)
    }

    @Test
    fun theMinimalArchiveIsValid() {
        verify(zipOf(*base.toTypedArray())).key.close()
    }

    @Test
    fun unsafeOrUnknownNames() {
        for (name in listOf("../x", "attachments/../../x", "/etc/passwd", "C:\\x", "attachments\\$name0", "evil.txt",
            "attachments/not-a-uuid", "attachments/", "Manifest.json")) {
            rejected<BackupException.BadArchive>(base + (name to ByteArray(1)))
        }
    }

    @Test
    fun duplicateNames() {
        // java.util.zip refuses to write duplicates: write "tagz.json" and rename it in the bytes.
        val zip = zipOf(*(base + ("tagz.json" to "[]".encodeToByteArray())).toTypedArray())
        val latin1 = Charsets.ISO_8859_1
        val renamed = String(zip, latin1).replace("tagz.json", "tags.json").toByteArray(latin1)
        assertFailsWith<BackupException.BadArchive> { verify(renamed) }
    }

    @Test
    fun manifestFirstAndEveryFilePresent() {
        rejected<BackupException.BadArchive>(base.drop(1) + base.first())
        rejected<BackupException.BadArchive>(base.filter { it.first != "entries.jsonl" })
    }

    @Test
    fun filesMustComeInTheOrderTheWriterUses() {
        // SPEC 7.1: manifest, tags, templates, settings, entries, then attachments (so a Room sink meets every
        // foreign key in order: tags before entry_tags, entries before attachments).
        val (manifest, tags, templates, settings, entries) = base
        rejected<BackupException.BadArchive>(listOf(manifest, templates, tags, settings, entries))
        rejected<BackupException.BadArchive>(listOf(manifest, tags, templates, entries, settings))
        rejected<BackupException.BadArchive>(listOf(manifest, entries, tags, templates, settings))
        val data = Sodium.primitives.randomBytes(100)
        val info = attachment(uuid(), data)
        val withManifest = listOf("manifest.json" to manifest(info)) + base.drop(1)
        val early = withManifest.take(4) + ("attachments/${info.id}" to data) + withManifest.last()
        rejected<BackupException.BadArchive>(early)
    }

    @Test
    fun attachmentsMustMatchTheManifest() {
        val data = Sodium.primitives.randomBytes(1_000)
        val owner = uuid()
        val info = attachment(owner, data)
        val withManifest = listOf("manifest.json" to manifest(info, entries = 1)) + base.drop(1).dropLast(1) +
            ("entries.jsonl" to ownerOf(owner, info.id))
        // Not in the manifest.
        rejected<BackupException.ManifestMismatch>(base + ("attachments/${info.id}" to data))
        // Listed but missing.
        rejected<BackupException.ManifestMismatch>(withManifest)
        // SHA-256 differs.
        val altered = data.copyOf().also { it[0]++ }
        rejected<BackupException.AttachmentMismatch>(withManifest + ("attachments/${info.id}" to altered))
        // Size differs.
        rejected<BackupException.AttachmentMismatch>(withManifest + ("attachments/${info.id}" to data + byteArrayOf(1)))
        // And the right one passes.
        verify(zipOf(*(withManifest + ("attachments/${info.id}" to data)).toTypedArray())).key.close()
    }

    @Test
    fun zipBombLimitsCountTheBytesReallyRead() {
        // 8 MiB of spaces compress to a few KiB: the limit applies to what is decompressed.
        val bomb = "[" + " ".repeat(8 * 1024 * 1024) + "]"
        tooLarge(
            "tags",
            listOf(base[0], "tags.json" to bomb.encodeToByteArray()) + base.drop(2),
            BackupLimits(maxSmallFileBytes = 1024 * 1024),
        )
        tooLarge("archive", base, BackupLimits(maxTotalBytes = 64))
        tooLarge(
            "entry",
            listOf(base[0]) + base.drop(1).dropLast(1) + ("entries.jsonl" to longLine()),
            BackupLimits(maxEntryLineBytes = 1024),
        )
    }

    @Test
    fun aManifestListingMoreAttachmentsThanTheLimitIsRefused() {
        // The manifest's own count check: it fires before any attachment file is read.
        val info = attachment(uuid(), ByteArray(10))
        val info2 = attachment(uuid(), ByteArray(10))
        tooLarge(
            "attachments",
            listOf("manifest.json" to manifest(info, info2)) + base.drop(1) +
                ("attachments/${info.id}" to ByteArray(10)) + ("attachments/${info2.id}" to ByteArray(10)),
            BackupLimits(maxAttachments = 1),
        )
    }

    @Test
    fun malformedJsonInsideTheArchiveIsABadArchive() {
        for ((name, bytes) in listOf(
            "manifest.json" to "{not json".encodeToByteArray(),
            "tags.json" to "[{]".encodeToByteArray(),
            "entries.jsonl" to byteArrayOf(0xC3.toByte(), 0x28, '\n'.code.toByte()), // invalid UTF-8
        )) {
            val files = base.map { if (it.first == name) name to bytes else it }
            val e = assertFailsWith<BackupException.BadArchive>(name) { verify(zipOf(*files.toTypedArray())) }
            assertNotNull(e.cause, name)
        }
    }

    /** A valid archive with one compressible attachment, then damaged by [damage]. */
    private fun damagedAttachment(damage: (ByteArray, String) -> ByteArray): ByteArray {
        val data = "PUBLIC FIXTURE: compressible image bytes ".repeat(2_000).encodeToByteArray()
        val info = attachment(uuid(), data)
        val name = "attachments/${info.id}"
        val files = listOf("manifest.json" to manifest(info)) + base.drop(1) + (name to data)
        return damage(zipOf(*files.toTypedArray()), name)
    }

    @Test
    fun badDeflateDataInsideAnEntryIsABadArchive() {
        val e = assertFailsWith<BackupException.BadArchive> { verify(damagedAttachment(BrokenZip::badDeflate)) }
        assertIs<java.util.zip.ZipException>(e.cause)
    }

    @Test
    fun aWrongEntryCrcIsABadArchive() {
        val e = assertFailsWith<BackupException.BadArchive> { verify(damagedAttachment(BrokenZip::badCrc)) }
        assertIs<java.util.zip.ZipException>(e.cause)
    }

    @Test
    fun anArchiveCutInsideAnEntryIsABadArchive() {
        val e = assertFailsWith<BackupException.BadArchive> { verify(damagedAttachment(BrokenZip::cutInside)) }
        assertIs<java.io.EOFException>(e.cause)
    }

    @Test
    fun aReadErrorOfTheSourceIsNotReportedAsABadArchive() {
        // Regression guard: the source's own I/O errors must reach the caller unchanged (not "bad archive").
        val file = encryptPayload(zipOf(*base.toTypedArray()), keys)
        val error = java.io.IOException("disk")
        val thrown = assertFailsWith<java.io.IOException> {
            BackupReader().verify(
                FailingInput(file, file.size - 20, error),
                BackupSecret.WithPassword(Password.fromChars(pw)),
            )
        }
        assertSame(error, thrown)
    }

    private fun manifestWith(counts: BackupCounts, format: Int = BackupManifest.FORMAT) = Json.encodeToString(
        BackupManifest(format, 1, "t", 1, counts, emptyList()),
    ).encodeToByteArray()

    @Test
    fun countsOfEntriesTagsAndTemplatesMustMatchTheManifest() {
        // Regression guards: each count of the manifest against what the archive really holds.
        for (counts in listOf(BackupCounts(1, 0, 0, 0), BackupCounts(0, 1, 0, 0), BackupCounts(0, 0, 1, 0))) {
            rejected<BackupException.ManifestMismatch>(listOf("manifest.json" to manifestWith(counts)) + base.drop(1))
        }
    }

    @Test
    fun anUnknownManifestFormatIsABadArchive() {
        // Regression guard.
        val files = listOf("manifest.json" to manifestWith(BackupCounts(0, 0, 0, 0), format = 2)) + base.drop(1)
        rejected<BackupException.BadArchive>(files)
    }

    @Test
    fun aDuplicateAttachmentIdInTheManifestIsRefused() {
        // Regression guard.
        val info = attachment(uuid(), ByteArray(10))
        rejected<BackupException.ManifestMismatch>(listOf("manifest.json" to manifest(info, info)) + base.drop(1))
    }

    @Test
    fun theManifestAndEntriesSizeLimitsCountTheBytesRead() {
        // Regression guards for the .pdbak limits of SPEC 7.1 (only .pdpkg had them), with small limits.
        tooLarge("manifest", base, BackupLimits(maxManifestBytes = 16))
        val twoLines = longLine() + longLine()
        tooLarge("entries", base.dropLast(1) + ("entries.jsonl" to twoLines), BackupLimits(maxEntriesBytes = 6_000))
    }

    private val nested = "[".repeat(1_000_000)

    @Test
    fun deeplyNestedJsonIsRefusedInEveryFile() {
        val m = manifest().decodeToString().dropLast(1)
        val line = ownerOf(uuid()).decodeToString().trim().dropLast(1)
        for ((name, text) in listOf(
            "manifest.json" to """$m,"later":$nested""",
            "tags.json" to """[{"id":"$name0","name":"a","later":$nested""",
            "templates.json" to nested,
            "settings.json" to """{"later":$nested""",
            "entries.jsonl" to """$line,"later":$nested""",
        )) {
            val files = base.map { if (it.first == name) name to text.encodeToByteArray() else it }
            assertEquals("nesting", rejected<BackupException.TooLarge>(files).what, name)
        }
    }

    @Test
    fun photosDeclaredLargerThanAnyBackupAreRefusedBeforeTheyAreRead() {
        // 1 025 photos of 32 MiB: each is allowed, together they are over 32 GiB. None of them is in the file.
        val huge = List(1_025) { attachment(name0, ByteArray(0)).copy(size = 32L * 1024 * 1024) }
        tooLarge(
            "declared total",
            listOf("manifest.json" to manifest(*huge.toTypedArray())) + base.drop(1),
            BackupLimits.DEFAULT,
        )
        val source = MemorySource(
            emptyList(), emptyList(), emptyList(), app.privatediary.shared.model.BackupSettings(),
            huge.associateWith { ByteArray(0) },
        )
        val written = assertFailsWith<BackupException.TooLarge> { writeBackup(source, keys) }
        assertEquals("declared total", written.what)
    }

    @Test
    fun aSizeDeclaredInTheZipIsNotBelieved() {
        val data = ByteArray(1_000) { 1 }
        val info = attachment(uuid(), data)
        val name = "attachments/${info.id}"
        val zip = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { z ->
                for ((file, bytes) in listOf("manifest.json" to manifest(info)) + base.drop(1)) {
                    z.putStoredFile(file, bytes)
                }
                z.putStoredFile(name, data)
            }
        }.toByteArray()
        // As written, only the entry that owns the photo is missing: the reader gets that far.
        assertFailsWith<BackupException.ManifestMismatch> { verify(zip) }
        val e = assertFailsWith<BackupException.BadArchive> { verify(BrokenZip.declare(zip, name, Int.MAX_VALUE)) }
        assertIs<java.util.zip.ZipException>(e.cause) // the end of the file came first, nothing else is wrong
    }

    @Test
    fun moreTagsOrTemplatesThanTheLimitAreRefused() {
        val counted = listOf("manifest.json" to manifestWith(BackupCounts(0, 2, 0, 0))) + base.drop(1)
        tooLarge("tags", counted, BackupLimits(maxTags = 1))
        val tags = List(2) { """{"id":"${uuid()}","name":"t$it"}""" }.joinToString(",", "[", "]").encodeToByteArray()
        tooLarge("tags", base.map { if (it.first == "tags.json") it.first to tags else it }, BackupLimits(maxTags = 1))
        val templates = listOf("manifest.json" to manifestWith(BackupCounts(0, 0, 2, 0))) + base.drop(1)
        tooLarge("templates", templates, BackupLimits(maxTemplates = 1))
        val two = List(2) { """{"id":"${uuid()}","name":"t$it","body":"","position":0}""" }
        val listed = two.joinToString(",", "[", "]").encodeToByteArray()
        val files = base.map { if (it.first == "templates.json") it.first to listed else it }
        tooLarge("templates", files, BackupLimits(maxTemplates = 1))
    }

    @Test
    fun moreEntriesThanTheLimitAreRefused() {
        val counted = listOf("manifest.json" to manifest(entries = 2)) + base.drop(1)
        tooLarge("entry count", counted, BackupLimits(maxEntries = 1))
        val lines = base.dropLast(1) + ("entries.jsonl" to ownerOf(uuid()) + ownerOf(uuid()))
        tooLarge("entry count", lines, BackupLimits(maxEntries = 1))
    }

    @Test
    fun aTagNameOfMoreThan256CharactersIsRefusedOnBothSides() {
        // Compared only after this check: such a run of marks would keep the phone busy for hours.
        for (name in listOf("a".repeat(257), "a" + "\u0301\u0323".repeat(1_000_000))) {
            val tags = """[{"id":"${uuid()}","name":"$name"}]""".encodeToByteArray()
            rejected<BackupException.InvalidContent>(base.map { if (it.first == "tags.json") it.first to tags else it })
        }
        fun written(name: String) = writeBackup(
            MemorySource(
                emptyList(), listOf(app.privatediary.shared.model.BackupTag(uuid(), name)), emptyList(),
                app.privatediary.shared.model.BackupSettings(), emptyMap(),
            ),
            keys,
        )
        // Typed on a phone before there was a limit: still backed up and restored.
        val old = ByteArrayInputStream(written("a".repeat(256)))
        BackupReader().verify(old, BackupSecret.WithPassword(Password.fromChars(pw))).key.close()
        assertFailsWith<BackupException.InvalidContent> { written("a".repeat(257)) }
    }

    @Test
    fun aTooLongTagIsNamedByItsIdAndRefusedBeforeAnythingIsWritten() {
        val id = uuid()
        val source = MemorySource(
            emptyList(), listOf(app.privatediary.shared.model.BackupTag(id, "a".repeat(257))), emptyList(),
            app.privatediary.shared.model.BackupSettings(), emptyMap(),
        )
        val refused = assertFailsWith<BackupException.TagTooLong> { BackupWriter().check(source) }
        assertEquals(id, refused.tagId)
        assertFalse(refused.message.orEmpty().contains("aaa"), "the name never goes into the message")
    }

    @Test
    fun theSettingsHaveALimitOfTheirOwn() {
        val long = """{"values":{"later":"${"x".repeat(1024 * 1024)}"}}""".encodeToByteArray()
        val files = base.map { if (it.first == "settings.json") it.first to long else it }
        tooLarge("settings", files, BackupLimits.DEFAULT)
    }

    @Test
    fun theWriterRefusesAnEntryWithMoreTagsOrPhotosThanTheReaderTakes() {
        fun refused(entry: app.privatediary.shared.model.BackupEntry) = assertFailsWith<BackupException.TooLarge> {
            val settings = app.privatediary.shared.model.BackupSettings()
            writeBackup(MemorySource(listOf(entry), emptyList(), emptyList(), settings, emptyMap()), keys)
        }.what
        val entry = app.privatediary.shared.model.BackupEntry(uuid(), "2026-12-17", 0, 1, 1, origin = "android")
        val over = List(app.privatediary.shared.model.BackupEntry.MAX_LIST + 1) { name0 }
        assertEquals("tags of one entry", refused(entry.copy(tagIds = over)))
        assertEquals("images of one entry", refused(entry.copy(attachmentIds = over)))
    }

    private fun longLine() = ("{" + "x".repeat(5_000) + "}").encodeToByteArray() + byteArrayOf('\n'.code.toByte())

    private companion object {
        const val name0 = "00000000-0000-7000-8000-000000000000"
    }
}
