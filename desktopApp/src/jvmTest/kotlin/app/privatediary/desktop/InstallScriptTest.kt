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

    private fun script(name: String, vararg args: String): Run {
        val process = ProcessBuilder(
            listOf("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", dir.resolve(name).path) +
                args,
        ).redirectErrorStream(true)
        process.environment()["LOCALAPPDATA"] = dir.resolve("local").path
        val started = process.start()
        val output = started.inputStream.bufferedReader(Charsets.UTF_8).readText()
        return Run(started.waitFor(), output)
    }

    /** The files install.ps1 copies, as stubs: without the checks, it would get as far as deleting. */
    private fun stubPackage() {
        dir.resolve("jvm-options.txt").writeText("-XX:+DisableAttachMechanism\n")
        dir.resolve("runtime/bin/javaw.exe").apply { parentFile.mkdirs(); writeText("stub") }
        dir.resolve("app/app.jar").apply { parentFile.mkdirs(); writeText("stub") }
        dir.resolve("NhatKy.ico").writeText("stub")
        File("packaging/uninstall.ps1").copyTo(dir.resolve("uninstall.ps1"), overwrite = true)
    }

    @Test
    fun `a version that is not a plain number is refused before anything is deleted`() {
        // Review 7e-D L8: "..\\.." made the folder to replace the parent of the install root.
        stubPackage()
        dir.resolve("version.txt").writeText("..\\..")
        val keep = dir.resolve("local/keep.txt").apply { parentFile.mkdirs(); writeText("x") }
        val run = script("install.ps1", "-InstallRoot", dir.resolve("local/Programs/NhatKy").path)
        assertNotEquals(0, run.exitCode, run.output)
        assertTrue("version.txt" in run.output, run.output)
        assertTrue(keep.exists())
    }

    @Test
    fun `an install root not named NhatKy is refused, by install and by uninstall`() {
        stubPackage()
        val shared = dir.resolve("local/Programs")
        val other = shared.resolve("OtherApp/app.exe").apply { parentFile.mkdirs(); writeText("x") }
        val install = script("install.ps1", "-InstallRoot", shared.path)
        assertNotEquals(0, install.exitCode)
        assertTrue("NhatKy" in install.output, install.output)
        assertFalse(shared.resolve("0.0.0").exists(), "nothing was installed into the shared folder")
        assertNotEquals(0, script("uninstall.ps1", "-InstallRoot", shared.path, "-KeepData").exitCode)
        assertTrue(other.exists())
    }

    @Test
    fun `uninstall deletes the installed versions only`() {
        File("packaging/uninstall.ps1").copyTo(dir.resolve("uninstall.ps1"))
        val root = dir.resolve("local/Programs/NhatKy")
        val version = root.resolve("1.0.0/runtime/bin/javaw.exe").apply { parentFile.mkdirs(); writeText("x") }
        val partial = root.resolve("1.0.1.partial/app.jar").apply { parentFile.mkdirs(); writeText("x") }
        val foreign = root.resolve("notes/mine.txt").apply { parentFile.mkdirs(); writeText("x") }
        val start = dir.resolve("start").path
        val run = script("uninstall.ps1", "-InstallRoot", root.path, "-ShortcutDir", start, "-KeepData")
        assertEquals(0, run.exitCode, run.output)
        assertFalse(version.exists())
        assertFalse(partial.exists())
        assertTrue(foreign.exists(), "a folder that is not an installed version stays")
    }
}
