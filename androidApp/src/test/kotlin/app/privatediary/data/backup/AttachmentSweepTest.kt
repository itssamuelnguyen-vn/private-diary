package app.privatediary.data.backup

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Safety addition 2 of the 4b plan: at database open, image files without a row are deleted, but only the app's own
 * `<name>.bin` files in its own folder, and never one written in the last minutes (its row may come next).
 */
class AttachmentSweepTest {
    private val dir: File = Files.createTempDirectory("att").toFile()
    private val now = 1_800_000_000_000L
    private val old = now - AttachmentSweep.GRACE_MS - 1

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun file(name: String, modified: Long = old) = File(dir, name).also {
        it.writeBytes(byteArrayOf(1))
        it.setLastModified(modified)
    }

    @Test
    fun `only old files of the app that no row refers to are deleted`() {
        val referenced = file("0190a1b2c3d4e5f60718293a4b5c6d7e.bin")
        val orphan = file("0190a1b2c3d4e5f60718293a4b5c6d7f.bin")
        val justWritten = file("0190a1b2c3d4e5f60718293a4b5c6d80.bin", modified = now - 1_000)
        val notOurs = file("notes.txt")
        val oddName = file("a b.bin")
        val sub = File(dir, "sub.bin").also { it.mkdirs() }

        val deleted = AttachmentSweep.sweep(dir, setOf("0190a1b2c3d4e5f60718293a4b5c6d7e"), now)

        assertEquals(1, deleted)
        assertFalse(orphan.exists())
        assertTrue(referenced.exists())
        assertTrue(justWritten.exists(), "an image written but whose row is not inserted yet stays")
        assertTrue(notOurs.exists())
        assertTrue(oddName.exists())
        assertTrue(sub.exists())
    }

    @Test
    fun `a missing folder is nothing to sweep`() {
        assertEquals(0, AttachmentSweep.sweep(File(dir, "missing"), emptySet(), now))
    }
}
