package app.privatediary.shared.transfer

import app.privatediary.shared.backup.BrokenZip
import app.privatediary.shared.backup.FailingInput
import app.privatediary.shared.backup.uuid
import app.privatediary.shared.backup.zipOf
import app.privatediary.shared.crypto.Sodium
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** SPEC 5.4, 7.1: only the listed names, no unsafe path, no duplicate, zip bomb limits, attachment hashes. */
class PackageZipTest {
    private val pw = newPassword()
    private val wrap = passwordWrap(pw)

    private val base: List<Pair<String, ByteArray>> = listOf(
        "manifest.json" to manifestBytes(),
        "items.jsonl" to ByteArray(0),
    )

    private fun verify(zip: ByteArray, limits: PackageLimits = PackageLimits.DEFAULT) =
        verifyPackage(encryptPackagePayload(zip, wrap), passwordSecret(pw), PackageReader(limits = limits))

    private inline fun <reified T : Throwable> rejected(
        files: List<Pair<String, ByteArray>>,
        limits: PackageLimits = PackageLimits.DEFAULT,
    ): T = assertFailsWith<T> { verify(zipOf(*files.toTypedArray()), limits) }

    /** Rejected as too large, by the limit named [what]. */
    private fun tooLarge(what: String, files: List<Pair<String, ByteArray>>, limits: PackageLimits) {
        assertEquals(what, rejected<PackageException.TooLarge>(files, limits).what)
    }

    @Test
    fun `accepts the minimal archive`() {
        verify(zipOf(*base.toTypedArray())).key.close()
    }

    @Test
    fun `photos are not compressed again`() {
        val id = uuid()
        val photo = ByteArray(500_000)
        val info = attachmentInfo(id, photo)
        val source = MemoryPackage(listOf(item(id, attachments = listOf(info.id))), mapOf(info to photo))
        val file = writePackage(source, wrap)
        assertTrue(file.size > photo.size, "the photo was compressed")
        assertContentEquals(photo, readPackage(file, passwordSecret(pw)).second.attachments.getValue(info.id))
    }

    @Test
    fun `refuses deeply nested JSON in every file`() {
        val nested = "[".repeat(1_000_000)
        val manifest = manifestBytes().decodeToString().dropLast(1)
        val line = itemsBytes(item()).decodeToString().trim().dropLast(1)
        for ((name, text) in listOf(
            "manifest.json" to """$manifest,"later":$nested""",
            "items.jsonl" to """$line,"later":$nested""",
        )) {
            val files = base.map { if (it.first == name) name to text.encodeToByteArray() else it }
            assertEquals("nesting", rejected<PackageException.TooLarge>(files).what, name)
        }
    }

    @Test
    fun `refuses photos declared larger than any package before they are read`() {
        // 1 025 photos of 32 MiB: each is allowed, together they are over 32 GiB. None of them is in the file.
        val huge = List(1_025) { attachmentInfo(NAME0, ByteArray(0)).copy(size = 32L * 1024 * 1024) }
        val files = listOf("manifest.json" to manifestBytes(*huge.toTypedArray())) + base.drop(1)
        tooLarge("declared total", files, PackageLimits.DEFAULT)
        val source = MemoryPackage(emptyList(), huge.associateWith { ByteArray(0) })
        assertEquals("declared total", assertFailsWith<PackageException.TooLarge> { writePackage(source, wrap) }.what)
    }

    @Test
    fun `rejects unsafe or unknown file names`() {
        for (name in listOf(
            "../x", "attachments/../../x", "/etc/passwd", "C:\\x", "attachments\\$NAME0", "evil.txt",
            "attachments/not-a-uuid", "attachments/", "Manifest.json", "entries.jsonl", "tags.json", "./items.jsonl",
        )) {
            rejected<PackageException.BadArchive>(base + (name to ByteArray(1)))
        }
    }

    @Test
    fun `rejects duplicate file names`() {
        // java.util.zip refuses to write duplicates: write "itemz.jsonl" and rename it in the bytes.
        val zip = zipOf(*(base + ("itemz.jsonl" to ByteArray(0))).toTypedArray())
        val latin1 = Charsets.ISO_8859_1
        val renamed = String(zip, latin1).replace("itemz.jsonl", "items.jsonl").toByteArray(latin1)
        assertFailsWith<PackageException.BadArchive> { verify(renamed) }
    }

    @Test
    fun `requires the manifest first and every required file`() {
        rejected<PackageException.BadArchive>(base.reversed())
        rejected<PackageException.BadArchive>(base.take(1))
        rejected<PackageException.BadArchive>(base.drop(1))
        rejected<PackageException.BadArchive>(emptyList())
    }

    @Test
    fun `requires attachments after items, in the order the writer uses`() {
        val data = Sodium.primitives.randomBytes(100)
        val owner = item()
        val info = attachmentInfo(owner.itemId, data)
        rejected<PackageException.BadArchive>(
            listOf(
                "manifest.json" to manifestBytes(info, items = 1),
                "attachments/${info.id}" to data,
                "items.jsonl" to itemsBytes(owner.copy(attachmentIds = listOf(info.id))),
            ),
        )
    }

    @Test
    fun `rejects attachments that differ from the manifest`() {
        val data = Sodium.primitives.randomBytes(1_000)
        val owner = item()
        val info = attachmentInfo(owner.itemId, data)
        val listed = listOf(
            "manifest.json" to manifestBytes(info, items = 1),
            "items.jsonl" to itemsBytes(owner.copy(attachmentIds = listOf(info.id))),
        )
        // A file not in the manifest.
        rejected<PackageException.ManifestMismatch>(base + ("attachments/${info.id}" to data))
        // Listed but missing.
        rejected<PackageException.ManifestMismatch>(listed)
        // SHA-256 differs.
        val altered = data.copyOf().also { it[0]++ }
        rejected<PackageException.AttachmentMismatch>(listed + ("attachments/${info.id}" to altered))
        // Size differs.
        rejected<PackageException.AttachmentMismatch>(listed + ("attachments/${info.id}" to data + byteArrayOf(1)))
        // And the right one passes.
        verify(zipOf(*(listed + ("attachments/${info.id}" to data)).toTypedArray())).key.close()
    }

    @Test
    fun `counts zip bomb limits on the bytes really read`() {
        // 8 MiB of spaces compress to a few KiB: the limit applies to what is decompressed.
        val bomb = manifestBytes().decodeToString().dropLast(1) + " ".repeat(8 * 1024 * 1024) + "}"
        tooLarge(
            "manifest",
            listOf("manifest.json" to bomb.encodeToByteArray()) + base.drop(1),
            PackageLimits(maxManifestBytes = 1024 * 1024),
        )
        tooLarge("archive", base, PackageLimits(maxTotalBytes = 64))
        val longLine = ("{" + "x".repeat(5_000) + "}\n").encodeToByteArray()
        tooLarge(
            "item",
            listOf(base[0], "items.jsonl" to longLine),
            PackageLimits(maxItemLineBytes = 1024),
        )
        tooLarge(
            "items",
            listOf(base[0], "items.jsonl" to itemsBytes(item(), item())),
            PackageLimits(maxItemsBytes = 300),
        )
    }

    @Test
    fun `refuses a manifest listing more attachments than the limit`() {
        // The manifest's own count check: it fires before any attachment file is read.
        val owner = item()
        val a = attachmentInfo(owner.itemId, ByteArray(10))
        val b = attachmentInfo(owner.itemId, ByteArray(10))
        tooLarge(
            "attachments",
            listOf(
                "manifest.json" to manifestBytes(a, b, items = 1),
                "items.jsonl" to itemsBytes(owner.copy(attachmentIds = listOf(a.id, b.id))),
                "attachments/${a.id}" to ByteArray(10),
                "attachments/${b.id}" to ByteArray(10),
            ),
            PackageLimits(maxAttachments = 1),
        )
    }

    @Test
    fun `rejects a 33 MiB attachment while reading although the manifest declares 1000 bytes`() {
        assertEquals("attachment", hostileAttachment(declared = 1_000L).what)
    }

    @Test
    fun `rejects a manifest declaring an attachment over 32 MiB before reading it`() {
        assertEquals("declared attachment", hostileAttachment(declared = 33L * 1024 * 1024).what)
    }

    /** A package whose attachment is really 33 MiB of zeros, declared as [declared] bytes in the manifest. */
    private fun hostileAttachment(declared: Long): PackageException.TooLarge {
        val big = 33 * 1024 * 1024
        val owner = item()
        val info = attachmentInfo(owner.itemId, ByteArray(0)).copy(size = declared, sha256 = "00".repeat(32))
        val file = ByteArrayOutputStream().also { out ->
            PackageWriter().writePayload(out, wrap) { payload ->
                val zip = ZipOutputStream(payload)
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifestBytes(info, items = 1))
                zip.putNextEntry(ZipEntry("items.jsonl"))
                zip.write(itemsBytes(owner.copy(attachmentIds = listOf(info.id))))
                zip.putNextEntry(ZipEntry("attachments/${info.id}"))
                zeros(big).copyTo(zip)
                zip.closeEntry()
                zip.finish()
            }
        }.toByteArray()
        return assertFailsWith<PackageException.TooLarge> { verifyPackage(file, passwordSecret(pw)) }
    }

    @Test
    fun `refuses to write an attachment over 32 MiB`() {
        // Declared too large (refused at once) and declared small but really 33 MiB (refused while reading).
        val big = 33 * 1024 * 1024
        for ((declared, what) in listOf(big.toLong() to "declared attachment", 1_000L to "attachment")) {
            val owner = item()
            val info = attachmentInfo(owner.itemId, ByteArray(0)).copy(size = declared, sha256 = "00".repeat(32))
            val source = object : PackageSource {
                override fun manifest() = MemoryPackage(listOf(owner)).manifest()
                    .copy(counts = app.privatediary.shared.model.PackageCounts(1, 1), attachments = listOf(info))

                override fun items() = sequenceOf(owner.copy(attachmentIds = listOf(info.id)))

                override fun openAttachment(id: String): InputStream = zeros(big)
            }
            assertEquals(what, assertFailsWith<PackageException.TooLarge> { writePackage(source, wrap) }.what)
        }
    }

    @Test
    fun `reports malformed JSON inside the archive as a bad archive`() {
        for (files in listOf(
            listOf("manifest.json" to "{not json".encodeToByteArray(), base[1]),
            listOf(base[0], "items.jsonl" to "{]\n".encodeToByteArray()),
        )) {
            val e = assertFailsWith<PackageException.BadArchive> { verify(zipOf(*files.toTypedArray())) }
            assertNotNull(e.cause)
        }
    }

    /** A valid package with one compressible attachment, then damaged by [damage]. */
    private fun damagedAttachment(damage: (ByteArray, String) -> ByteArray): ByteArray {
        val data = "PUBLIC FIXTURE: compressible image bytes ".repeat(2_000).encodeToByteArray()
        val owner = item()
        val info = attachmentInfo(owner.itemId, data)
        val name = "attachments/${info.id}"
        val zip = zipOf(
            "manifest.json" to manifestBytes(info, items = 1),
            "items.jsonl" to itemsBytes(owner.copy(attachmentIds = listOf(info.id))),
            name to data,
        )
        return damage(zip, name)
    }

    @Test
    fun `reports bad deflate data inside an entry as a bad archive`() {
        val e = assertFailsWith<PackageException.BadArchive> { verify(damagedAttachment(BrokenZip::badDeflate)) }
        assertIs<java.util.zip.ZipException>(e.cause)
    }

    @Test
    fun `reports a wrong entry CRC as a bad archive`() {
        val e = assertFailsWith<PackageException.BadArchive> { verify(damagedAttachment(BrokenZip::badCrc)) }
        assertIs<java.util.zip.ZipException>(e.cause)
    }

    @Test
    fun `reports an archive cut inside an entry as a bad archive`() {
        val e = assertFailsWith<PackageException.BadArchive> { verify(damagedAttachment(BrokenZip::cutInside)) }
        assertIs<java.io.EOFException>(e.cause)
    }

    @Test
    fun `passes a read error of the source through unchanged`() {
        // Regression guard: the source's own I/O errors must reach the caller unchanged (not "bad archive").
        val file = encryptPackagePayload(zipOf(*base.toTypedArray()), wrap)
        val error = java.io.IOException("disk")
        val thrown = assertFailsWith<java.io.IOException> {
            PackageReader().verify(FailingInput(file, file.size - 20, error), passwordSecret(pw))
        }
        assertSame(error, thrown)
    }

    @Test
    fun `reports an unknown manifest format as a bad archive`() {
        // Regression guard.
        val manifest = testJson.encodeToString(
            app.privatediary.shared.model.PackageManifest.serializer(),
            app.privatediary.shared.model.PackageManifest(
                format = 2, appVersion = "t", createdAt = CREATED_AT, deviceId = DEVICE_ID,
                counts = app.privatediary.shared.model.PackageCounts(0, 0), attachments = emptyList(),
            ),
        ).encodeToByteArray()
        rejected<PackageException.BadArchive>(listOf("manifest.json" to manifest, base[1]))
    }

    /** [size] zero bytes, generated as they are read (never held whole). */
    private fun zeros(size: Int): InputStream = object : InputStream() {
        private var left = size

        override fun read(): Int = if (left-- > 0) 0 else -1

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = minOf(len, left)
            b.fill(0, off, off + n)
            left -= n
            return n
        }
    }

    private companion object {
        val NAME0 = uuid()
    }
}
