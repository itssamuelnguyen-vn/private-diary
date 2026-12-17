package app.privatediary.data.export

import app.privatediary.domain.ExportEntry
import app.privatediary.domain.ExportPhoto
import app.privatediary.domain.ExportReport
import app.privatediary.domain.FakeExportSource
import app.privatediary.domain.exportEntry
import app.privatediary.security.SessionLockedException
import app.privatediary.shared.crypto.CryptoException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 4.5, 4.15 (phase 3e-2): what an export holds, and what a title or a lost photo can do to it. */
class MarkdownZipTest {
    private val photo = ExportPhoto("p1", "image/jpeg")

    private fun all(source: FakeExportSource): Pair<ExportReport, Map<String, ByteArray>> {
        val out = ByteArrayOutputStream()
        val report = MarkdownZip().writeAll(out, source)
        return report to unzip(out.toByteArray())
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = buildMap {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readBytes())
            }
        }
    }

    private fun text(entry: ExportEntry) = MarkdownZip.markdown(entry, emptyList())

    @Test
    fun `an entry has its fields on top, then its title and text`() {
        val entry = exportEntry("Đi chợ", "- [x] cá", mood = 4, favorite = true, tags = listOf("Gia đình", "Nhà"))
        val expected = """
            ---
            date: 2026-12-16
            title: "Đi chợ"
            mood: 4
            favorite: true
            tags: ["Gia đình", "Nhà"]
            ---

            # Đi chợ

            - [x] cá

        """.trimIndent()
        assertEquals(expected, text(entry))
    }

    @Test
    fun `fields that were not set are left out`() {
        val expected = """
            ---
            date: 2026-12-16
            ---

            chữ

        """.trimIndent()
        assertEquals(expected, text(exportEntry("", "chữ")))
    }

    @Test
    fun `a title or a tag cannot add a field`() {
        val title = "a" + '"' + System.lineSeparator().last() + """mood: 5\"""
        val tags = listOf("""x", "y""", "z" + Char(13) + Char(10) + "---")
        val lines = text(exportEntry(title, tags = tags)).lines()
        assertEquals("title: " + '"' + """a\" mood: 5\\""" + '"', lines[2])
        assertEquals("""tags: ["x\", \"y", "z  ---"]""", lines[3])
        assertEquals("---", lines[4])
    }

    @Test
    fun `a file name holds only plain letters, whatever the title is`() {
        assertEquals("2026-12-16-di-cho-dong-xuan", MarkdownZip.fileName(exportEntry("Đi chợ Đồng Xuân!")))
        assertEquals("2026-12-16-etc-passwd", MarkdownZip.fileName(exportEntry("../../etc/passwd")))
        assertEquals("2026-12-16", MarkdownZip.fileName(exportEntry("🌙")))
        assertTrue(MarkdownZip.fileName(exportEntry("a b ".repeat(100))).length <= 61)
    }

    @Test
    fun `entries of a day with the same title do not overwrite each other`() {
        val (report, files) = all(
            FakeExportSource(exportEntry("Chợ", "một"), exportEntry("cho", "hai"), exportEntry("Chợ 2", "ba")),
        )
        assertEquals(setOf("2026-12-16-cho.md", "2026-12-16-cho-2.md", "2026-12-16-cho-2-2.md"), files.keys)
        assertEquals(ExportReport(entries = 3, photos = 0, lostPhotos = 0), report)
    }

    @Test
    fun `photos go to their own folder, linked from the entry, and are wiped once written`() {
        val source = FakeExportSource(exportEntry("Biển", photos = listOf(photo, ExportPhoto("p2", "image/png"))))
        source.photos["p1"] = byteArrayOf(1, 2, 3)
        source.photos["p2"] = byteArrayOf(4)
        val (report, files) = all(source)
        assertContentEquals(byteArrayOf(1, 2, 3), files["photos/2026-12-16-bien-1.jpg"])
        assertContentEquals(byteArrayOf(4), files["photos/2026-12-16-bien-2.png"])
        val entry = files.getValue("2026-12-16-bien.md").decodeToString()
        val links = listOf("![1](photos/2026-12-16-bien-1.jpg)", "![2](photos/2026-12-16-bien-2.png)")
        assertEquals(links, entry.trimEnd().lines().takeLast(2))
        assertEquals(2, report.photos)
        assertEquals(2, source.given.size)
        assertTrue(source.given.all { bytes -> bytes.all { it == 0.toByte() } }, "a photo stayed in memory")
    }

    @Test
    fun `photos are not compressed again, and text still is`() {
        val source = FakeExportSource(exportEntry("Biển", body = "sóng ".repeat(20_000), photos = listOf(photo)))
        source.photos["p1"] = ByteArray(200_000)
        val out = ByteArrayOutputStream()
        MarkdownZip().writeAll(out, source)
        assertTrue(out.size() in 200_000..210_000, "${out.size()} bytes")
    }

    @Test
    fun `a lost or damaged photo is counted and named, and the rest is exported`() {
        val source = FakeExportSource(
            exportEntry("a", photos = listOf(photo, ExportPhoto("bad", "image/jpeg"), ExportPhoto("ok", "image/jpeg"))),
            exportEntry("b"),
        )
        source.photos["ok"] = byteArrayOf(9)
        source.onPhoto = { if (it == "bad") throw CryptoException.AuthenticationFailed() }
        val (report, files) = all(source)
        assertEquals(ExportReport(entries = 2, photos = 1, lostPhotos = 2), report)
        val entry = files.getValue("2026-12-16-a.md").decodeToString()
        val links = listOf("[photo 1: lost]", "[photo 2: lost]", "![3](photos/2026-12-16-a-3.jpg)")
        assertEquals(links, entry.trimEnd().lines().takeLast(3))
        assertTrue("2026-12-16-b.md" in files)
    }

    @Test
    fun `a lock while a photo is read is not taken for a lost photo`() {
        val source = FakeExportSource(exportEntry("a", photos = listOf(photo)))
        source.onPhoto = { throw SessionLockedException() }
        assertFailsWith<SessionLockedException> { MarkdownZip().writeAll(ByteArrayOutputStream(), source) }
    }

    @Test
    fun `one entry is a Markdown file, or a ZIP once it has photos`() {
        val plain = exportEntry("Một", "chữ")
        val out = ByteArrayOutputStream()
        MarkdownZip().writeOne(out, plain, FakeExportSource(plain))
        assertEquals(text(plain), out.toByteArray().decodeToString())
        val withPhoto = exportEntry("Hai", photos = listOf(photo))
        val source = FakeExportSource(withPhoto).apply { photos["p1"] = byteArrayOf(1) }
        val zip = ByteArrayOutputStream().also { MarkdownZip().writeOne(it, withPhoto, source) }.toByteArray()
        assertEquals(setOf("photos/2026-12-16-hai-1.jpg", "2026-12-16-hai.md"), unzip(zip).keys)
    }

    @Test
    fun `the content is never printed`() {
        assertFalse("bí mật" in exportEntry("bí mật", "bí mật", tags = listOf("bí mật")).toString())
    }
}
