package app.privatediary.desktop.security.windows

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.security.AtomicFiles
import app.privatediary.desktop.security.AttemptsFileBusy
import app.privatediary.desktop.security.FailedAttempts
import app.privatediary.desktop.tempDir
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinNT
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Review 5b #4: renames through `MoveFileExW(MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH)`. */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class WindowsFileOpsTest {
    private val dir = tempDir()

    @BeforeTest
    fun onlyOnWindows() = assumeWindows()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `a rename replaces the target and removes the source`() {
        val from = dir.resolve("a.tmp").apply { writeText("new") }
        val to = dir.resolve("a").apply { writeText("old") }
        WindowsFileOps.moveReplacing(from, to)
        assertEquals("new", to.readText())
        assertFalse(from.exists())
    }

    @Test
    fun `a missing source is a NoSuchFileException and the target is unchanged`() {
        val to = dir.resolve("b").apply { writeText("old") }
        assertFailsWith<NoSuchFileException> { WindowsFileOps.moveReplacing(dir.resolve("missing"), to) }
        assertEquals("old", to.readText())
    }

    @Test
    fun `Win32 errors map to the file exceptions Java uses, with the code only in the message`() {
        assertIs<NoSuchFileException>(WindowsFileOps.moveError(2))
        assertIs<NoSuchFileException>(WindowsFileOps.moveError(3))
        for (held in listOf(5, 32, 33, 1224)) assertIs<AccessDeniedException>(WindowsFileOps.moveError(held))
        val other = WindowsFileOps.moveError(112)
        assertEquals(IOException::class, other::class)
        assertEquals("MoveFileEx failed: 112", other.message)
    }

    /** Opens [file] with no sharing, as an antivirus or indexer can, until the handle is closed. */
    private fun hold(file: Path): WinNT.HANDLE {
        val handle = Kernel32.INSTANCE.CreateFile(
            file.toString(), WinNT.GENERIC_READ, 0, null, WinNT.OPEN_EXISTING, WinNT.FILE_ATTRIBUTE_NORMAL, null,
        )
        check(handle != WinBase.INVALID_HANDLE_VALUE) { "could not hold the file" }
        return handle
    }

    @Test
    fun `a rename onto a file another program holds is an AccessDeniedException`() {
        // Review 7e-D M1: before, a plain IOException, so the attempt counter never waited for the file.
        val from = dir.resolve("c.tmp").apply { writeText("new") }
        val to = dir.resolve("c").apply { writeText("old") }
        val handle = hold(to)
        try {
            assertFailsWith<AccessDeniedException> { WindowsFileOps.moveReplacing(from, to) }
        } finally {
            Kernel32.INSTANCE.CloseHandle(handle)
        }
        assertEquals("old", to.readText())
    }

    @Test
    fun `the attempt counter waits for a held file and goes on once it is released`() {
        val file = dir.resolve(FailedAttempts.FILE_NAME)
        val sleeps = mutableListOf<Long>()
        var handle: WinNT.HANDLE? = null
        val attempts = FailedAttempts(file, FakeClock(), WindowsFileOps, sleep = { ms ->
            sleeps += ms
            if (sleeps.size == 3) handle?.let { Kernel32.INSTANCE.CloseHandle(it) }.also { handle = null }
        })
        attempts.beforeAttempt()
        handle = hold(file)
        attempts.onSuccess()
        assertEquals(3, sleeps.size)
        assertEquals("""{"failures":0}""", file.readText())
        assertEquals(0, attempts.failures())
    }

    @Test
    fun `the attempt counter reports a file that stays held, and keeps its count`() {
        val file = dir.resolve(FailedAttempts.FILE_NAME)
        val attempts = FailedAttempts(file, FakeClock(), WindowsFileOps, sleep = {})
        attempts.beforeAttempt()
        val before = file.readText()
        val handle = hold(file)
        try {
            assertFailsWith<AttemptsFileBusy> { attempts.onSuccess() }
        } finally {
            Kernel32.INSTANCE.CloseHandle(handle)
        }
        assertEquals(before, file.readText())
        assertEquals(1, attempts.failures())
    }

    @Test
    fun `atomic writes and the keyfile rename go through it`() {
        val target = dir.resolve("index.bin")
        AtomicFiles.write(target, byteArrayOf(1, 2), WindowsFileOps)
        AtomicFiles.write(target, byteArrayOf(3), WindowsFileOps)
        assertEquals(listOf<Byte>(3), target.toFile().readBytes().toList())
        val from = dir.resolve("k.tmp").apply { writeText("k") }
        WindowsFileOps.rename.replace(from.toFile(), dir.resolve("k").toFile())
        assertEquals("k", dir.resolve("k").readText())
    }
}
