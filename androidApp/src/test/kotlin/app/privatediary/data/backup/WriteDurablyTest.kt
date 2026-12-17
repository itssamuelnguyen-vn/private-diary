package app.privatediary.data.backup

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.junit.After
import org.junit.Test

/** SPEC 3.4, review phase-3a #5: a photo file is on the disk, not only in the system's cache, before its row exists. */
class WriteDurablyTest {
    private val dir: File = Files.createTempDirectory("att").toFile()
    private val file = File(dir, "a.bin")

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun `the whole file is forced to the disk once before the call returns`() {
        val sizes = mutableListOf<Long>()
        writeDurably(file, byteArrayOf(1, 2, 3)) {
            it.sync()
            sizes += file.length()
        }
        assertEquals(listOf(3L), sizes)
        assertContentEquals(byteArrayOf(1, 2, 3), file.readBytes())
    }

    @Test
    fun `a file that cannot be forced to the disk is deleted and reported`() {
        assertFailsWith<IOException> { writeDurably(file, byteArrayOf(1)) { throw IOException("test") } }
        assertFalse(file.exists(), "a file that may be lost was kept")
    }
}
