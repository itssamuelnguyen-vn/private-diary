package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Review 7e-D L1: a main keyfile that exists but cannot be read right now (held by another program, an I/O error) never
 * sends the read to `.prev`, which may hold the keyfile of an older password. A held file is read again first.
 */
class GuardedFileStoreReadTest {
    private val dir: File = Files.createTempDirectory("pd-guarded").toFile()
    private val sleeps = mutableListOf<Long>()
    // Larger than a folder's length on Linux (4096), so a folder in place of the file is an I/O error, not "too large".
    private fun store() = GuardedFileStore(dir, "k.json", MAX_BYTES, sleep = { sleeps += it })
    private val decode: (ByteArray) -> String = { it.decodeToString() }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `a main file that cannot be read is reported and the previous copy is left alone`() {
        // A folder in place of the main file: it exists, and reading it is an I/O error (not a bad keyfile).
        File(dir, "k.json").mkdirs()
        File(dir, "k.json.prev").writeText("old password")
        val e = assertFailsWith<CryptoException.KeyfileUnavailable> { store().read(decode) }
        assertTrue(e.cause is IOException)
        assertEquals("old password", File(dir, "k.json.prev").readText())
        // On Windows opening a folder is access denied, as for a held file: it went through the retries first.
        if (System.getProperty("os.name").startsWith("Windows")) assertEquals(HELD_FILE_TRIES - 1, sleeps.size)
    }

    @Test
    fun `a main file that is too large still falls back to the previous copy`() {
        File(dir, "k.json").writeBytes(ByteArray(MAX_BYTES + 1))
        File(dir, "k.json.prev").writeText("previous")
        val read = store().read(decode)
        assertEquals("previous", read.value)
        assertEquals(KeyfileSource.PREVIOUS, read.source)
    }

    @Test
    fun `a readable main file is read and the previous copy is not`() {
        File(dir, "k.json").writeText("current")
        File(dir, "k.json.prev").writeText("previous")
        val read = store().read(decode)
        assertEquals("current", read.value)
        assertEquals(KeyfileSource.MAIN, read.source)
    }

    @Test
    fun `a held file is tried again and read once it is released`() {
        var refusals = 2
        val value = retryWhileHeld({ sleeps += it }) {
            if (refusals-- > 0) throw AccessDeniedException("k.json")
            "read"
        }
        assertEquals("read", value)
        assertEquals(listOf(50L, 100L), sleeps)
    }

    @Test
    fun `a file held every time is reported after about 2 seconds`() {
        var tries = 0
        assertFailsWith<AccessDeniedException> {
            retryWhileHeld<Unit>({ sleeps += it }) {
                tries++
                throw AccessDeniedException("k.json")
            }
        }
        assertEquals(HELD_FILE_TRIES, tries)
        assertEquals(1950L, sleeps.sum())
    }

    @Test
    fun `a missing file and other errors are not tried again`() {
        val record: (Long) -> Unit = { sleeps += it }
        assertFailsWith<NoSuchFileException> { retryWhileHeld<Unit>(record) { throw NoSuchFileException("k") } }
        assertFailsWith<IOException> { retryWhileHeld<Unit>(record) { throw IOException("disk") } }
        assertEquals(emptyList(), sleeps)
    }

    private companion object {
        const val MAX_BYTES = 8192
    }
}
