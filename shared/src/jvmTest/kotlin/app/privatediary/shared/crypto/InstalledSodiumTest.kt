package app.privatediary.shared.crypto

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** SPEC 5.6: which libsodium the desktop app loads. Loads none, so it runs where Windows blocks unsigned DLLs. */
class InstalledSodiumTest {
    private val dir = Files.createTempDirectory("pd-sodium").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `without the property no file is named (the library in the jar is used)`() {
        assertNull(installedSodium(null))
    }

    @Test
    fun `the file the property names is used`() {
        val file = dir.resolve("libsodium.dll").apply { writeText("x") }
        assertEquals(file.path, installedSodium(file.path))
    }

    @Test
    fun `a missing file, a folder or a relative path is an error, not another library`() {
        for (bad in listOf(File(dir, "gone.dll").path, dir.path, "libsodium.dll", "")) {
            assertFailsWith<IllegalStateException>(bad) { installedSodium(bad) }
        }
    }
}
