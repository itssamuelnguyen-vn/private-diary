package app.privatediary.desktop.security

import app.privatediary.desktop.tempDir
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Reading a file that Windows reports as held (`AccessDeniedException` while it is being replaced, seen on CI for an
 * outbox draft): the read is tried again for about 2 s, then the error is thrown as before (callers fail closed).
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class AtomicFilesReadTest {
    private val dir: Path = tempDir()
    private val sleeps = mutableListOf<Long>()
    private val sleep: (Long) -> Unit = { sleeps += it }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `a file within the limit is read whole without waiting`() {
        val file = dir.resolve("a.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertContentEquals(byteArrayOf(1, 2, 3), AtomicFiles.readBounded(file, 3, sleep))
        assertEquals(emptyList(), sleeps)
    }

    @Test
    fun `a file over the limit gives null`() {
        val file = dir.resolve("a.bin").apply { writeBytes(ByteArray(4)) }
        assertNull(AtomicFiles.readBounded(file, 3, sleep))
    }

    @Test
    fun `a missing file is reported at once`() {
        assertFailsWith<NoSuchFileException> { AtomicFiles.readBounded(dir.resolve("none.bin"), 3, sleep) }
        assertEquals(emptyList(), sleeps)
    }

    @Test
    fun `a read refused for a while succeeds once the file is free`() {
        var refusals = 2
        val result = AtomicFiles.retryWhileHeld(sleep) {
            if (refusals-- > 0) throw AccessDeniedException("draft.bin")
            "read"
        }
        assertEquals("read", result)
        assertEquals(listOf(50L, 100L), sleeps)
    }

    @Test
    fun `a read refused every time throws the last error after about 2 seconds`() {
        var tries = 0
        val last = AccessDeniedException("draft.bin")
        val thrown = assertFailsWith<AccessDeniedException> {
            AtomicFiles.retryWhileHeld<Unit>(sleep) {
                tries++
                throw if (tries == AtomicFiles.READ_TRIES) last else AccessDeniedException("draft.bin")
            }
        }
        assertSame(last, thrown)
        assertEquals(AtomicFiles.READ_TRIES, tries)
        assertEquals(listOf(50L, 100L, 200L, 400L, 400L, 400L, 400L), sleeps)
        assertEquals(1950L, sleeps.sum())
    }

    @Test
    fun `another file system error is also tried again`() {
        var refusals = 1
        AtomicFiles.retryWhileHeld(sleep) {
            if (refusals-- > 0) throw FileSystemException("draft.bin", null, "sharing violation")
        }
        assertEquals(listOf(50L), sleeps)
    }

    @Test
    fun `an error that is not about the file being held is not tried again`() {
        var tries = 0
        assertFailsWith<IOException> {
            AtomicFiles.retryWhileHeld<Unit>(sleep) {
                tries++
                throw IOException("File changed while it was read")
            }
        }
        assertEquals(1, tries)
        assertEquals(emptyList(), sleeps)
    }
}
