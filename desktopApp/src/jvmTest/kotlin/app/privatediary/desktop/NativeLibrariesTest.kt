package app.privatediary.desktop

import app.privatediary.desktop.security.windows.assumeWindows
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * SPEC 5.6: the installed app loads libsodium and JNA from its own folder and unpacks nothing. A JVM is started with
 * the options of the shortcut, a folder with the two DLLs, and an empty temporary folder that must stay empty.
 */
class NativeLibrariesTest {
    private lateinit var dir: File
    private val app get() = dir.resolve("an app folder")
    private val temp get() = dir.resolve("temp")

    @BeforeTest
    fun setUp() {
        assumeWindows()
        dir = Files.createTempDirectory("pd-native").toFile()
        app.mkdirs()
        temp.mkdirs()
        unpack("windows64/libsodium.dll", "libsodium.dll")
        unpack("com/sun/jna/win32-x86-64/jnidispatch.dll", "jnidispatch.dll")
    }

    @AfterTest
    fun tearDown() {
        if (::dir.isInitialized) dir.deleteRecursively()
    }

    private fun unpack(resource: String, name: String) {
        val stream = checkNotNull(javaClass.classLoader.getResourceAsStream(resource)) { resource }
        stream.use { input -> app.resolve(name).outputStream().use(input::copyTo) }
    }

    private class Run(val exitCode: Int, val output: String)

    private fun probe(): Run {
        val options = listOf(
            "-Djava.io.tmpdir=$temp",
            "-Djna.boot.library.path=$app",
            "-Djna.nounpack=true",
            "-Dprivatediary.sodium.library=${app.resolve("libsodium.dll")}",
            "-XX:-UsePerfData",
            "--enable-native-access=ALL-UNNAMED",
            "-cp",
            System.getProperty("java.class.path"),
            NativeLibrariesProbe::class.java.name,
        )
        // In a file: the class path is longer than a Windows command line may be.
        val arguments = dir.resolve("arguments.txt")
        arguments.writeText(options.joinToString("\n") { "\"" + it.replace("\\", "\\\\") + "\"" }, NATIVE)
        val java = File(System.getProperty("java.home"), "bin/java.exe").path
        val process = ProcessBuilder(java, "@$arguments").redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        return Run(process.waitFor(), output)
    }

    private fun assertNothingUnpacked() = assertEquals(emptyList(), temp.list().orEmpty().toList())

    @Test
    fun `both libraries are loaded from the app folder and nothing is unpacked`() {
        val run = probe()
        assertEquals(0, run.exitCode, run.output)
        assertTrue(NativeLibrariesProbe.WORKS in run.output, run.output)
        assertNothingUnpacked()
    }

    @Test
    fun `a missing library stops the app instead of taking another one`() {
        for (name in listOf("libsodium.dll", "jnidispatch.dll")) {
            val file = app.resolve(name)
            val hidden = app.resolve("$name.away")
            assertTrue(file.renameTo(hidden))
            val run = probe()
            assertNotEquals(0, run.exitCode, "$name: ${run.output}")
            assertNothingUnpacked()
            assertTrue(hidden.renameTo(file))
        }
    }

    private companion object {
        /** The encoding the java launcher reads its argument file in. */
        val NATIVE: java.nio.charset.Charset =
            java.nio.charset.Charset.forName(System.getProperty("sun.jnu.encoding") ?: "UTF-8")
    }
}
