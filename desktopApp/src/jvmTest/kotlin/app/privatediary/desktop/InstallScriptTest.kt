package app.privatediary.desktop

import app.privatediary.desktop.security.windows.assumeWindows
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * SPEC 9.2: the shortcut of the packaged app never carries a development flag (`privatediary.dev.*`, e.g. the one
 * that lets screenshots see the windows). install.ps1 builds the shortcut arguments from jvm-options.txt, and
 * verifyPortableLauncher reads them through `install.ps1 -PrintArguments`: run in that mode here, on a copy of the
 * real script.
 */
class InstallScriptTest {
    private lateinit var dir: File

    @BeforeTest
    fun setUp() {
        assumeWindows()
        dir = Files.createTempDirectory("pd-install-script").toFile()
        File("packaging/install.ps1").copyTo(dir.resolve("install.ps1"))
        dir.resolve("version.txt").writeText("0.0.0")
    }

    @AfterTest
    fun tearDown() {
        if (::dir.isInitialized) dir.deleteRecursively()
    }

    private class Run(val exitCode: Int, val output: String)

    private fun printArguments(vararg jvmOptions: String): Run {
        dir.resolve("jvm-options.txt").writeText(jvmOptions.joinToString("\n", postfix = "\n"))
        val process = ProcessBuilder(
            "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", dir.resolve("install.ps1").path,
            "-PrintArguments", "-InstallRoot", dir.resolve("root").path,
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
        return Run(process.waitFor(), output)
    }

    @Test
    fun `the packaged options give the shortcut arguments`() {
        val run = printArguments("-XX:+DisableAttachMechanism", "-Dskiko.library.path=\$APPDIR")
        assertEquals(0, run.exitCode, run.output)
        assertTrue("-XX:+DisableAttachMechanism" in run.output, run.output)
        assertTrue("app.privatediary.desktop.MainKt" in run.output, run.output)
        assertFalse("privatediary.dev." in run.output, run.output)
    }

    @Test
    fun `a development flag in the options is refused`() {
        val run = printArguments("-XX:+DisableAttachMechanism", "-Dprivatediary.dev.allowCapture=true")
        assertNotEquals(0, run.exitCode, run.output)
        assertFalse("app.privatediary.desktop.MainKt" in run.output, "no arguments printed: ${run.output}")
        assertTrue("privatediary.dev." in run.output, "the error names the flag: ${run.output}")
    }

    @Test
    fun `the development run marker is refused too`() {
        val run = printArguments("-Dprivatediary.dev.run=true")
        assertNotEquals(0, run.exitCode, run.output)
    }
}
