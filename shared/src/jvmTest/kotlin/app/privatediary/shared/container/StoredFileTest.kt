package app.privatediary.shared.container

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Photos go into the archives as they are, text is still compressed, and the reader of the app takes both. */
class StoredFileTest {
    private val photo = ByteArray(SIZE) { 7 } // would shrink to almost nothing

    @Test
    fun `a stored file is not compressed, and the text around it still is`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for (name in listOf("a.json", "b.json")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(photo)
                zip.closeEntry()
                zip.putStoredFile("$name.jpg", photo)
            }
            zip.putStoredFile("empty", ByteArray(0))
        }
        assertTrue(out.size() in 2 * SIZE..2 * SIZE + SIZE / 10, "${out.size()} bytes")

        val methods = LinkedHashMap<String, Int>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach {
                assertContentEquals(if (it.name == "empty") ByteArray(0) else photo, zip.readBytes(), it.name)
                methods[it.name] = it.method
            }
        }
        val (stored, text) = methods.entries.partition { it.value == ZipEntry.STORED }
        assertEquals(listOf("a.json.jpg", "b.json.jpg", "empty"), stored.map { it.key })
        assertEquals(listOf("a.json", "b.json"), text.map { it.key })
    }

    private companion object {
        const val SIZE = 200_000
    }
}
