package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.AtomicFiles
import app.privatediary.desktop.tempDir
import java.io.IOException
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
    fun `a missing source is an IOException and the target is unchanged`() {
        val to = dir.resolve("b").apply { writeText("old") }
        assertFailsWith<IOException> { WindowsFileOps.moveReplacing(dir.resolve("missing"), to) }
        assertEquals("old", to.readText())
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
