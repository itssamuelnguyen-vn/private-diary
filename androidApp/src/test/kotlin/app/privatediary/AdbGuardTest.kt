package app.privatediary

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * Owner, 2026-12-18: no script deletes or reads the data of the release app `app.privatediary`. Every adb uninstall,
 * pm clear and run-as goes through tool/adb_guard.ps1, which refuses the release package; checked here by running the
 * script in dry-run mode, and by scanning the other scripts of tool/.
 */
class AdbGuardTest {
    private val root = File("..").canonicalFile
    private val guard = root.resolve("tool/adb_guard.ps1")

    private fun dryRun(vararg adb: String): Int {
        assumeTrue("PowerShell on Windows only", System.getProperty("os.name").startsWith("Windows"))
        val command = listOf("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", guard.path, "-DryRun") +
            adb
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.inputStream.readBytes()
        check(process.waitFor(60, TimeUnit.SECONDS)) { "adb_guard.ps1 did not finish" }
        return process.exitValue()
    }

    @Test
    fun `the guard refuses to clear, uninstall or enter the release package`() {
        assertEquals(3, dryRun("shell", "pm", "clear", "app.privatediary"))
        assertEquals(3, dryRun("uninstall", "app.privatediary"))
        assertEquals(3, dryRun("shell", "pm", "uninstall", "app.privatediary"))
        assertEquals(3, dryRun("shell", "run-as", "app.privatediary", "ls"))
        assertEquals(3, dryRun("shell", "run-as app.privatediary ls"))
    }

    @Test
    fun `the guard refuses the release package hidden in a compound or quoted command`() {
        // Review fix-separate-debug-packages #2.
        assertEquals(3, dryRun("shell", "pm clear app.privatediary.debug ; pm clear app.privatediary;"))
        assertEquals(3, dryRun("shell", "pm clear app.privatediary.debug && pm clear 'app.privatediary'"))
        assertEquals(3, dryRun("shell", "run-as app.privatediary.debug sh -c 'ls; ls'"))
        assertEquals(3, dryRun("shell", "dumpsys package app.privatediary; pm clear app.privatediary"))
    }

    @Test
    fun `the guard refuses every command that names the release package unless it only reads`() {
        // Review fix-separate-debug-packages #3: cmd package is what pm wraps.
        assertEquals(3, dryRun("shell", "cmd", "package", "clear", "app.privatediary"))
        assertEquals(3, dryRun("shell", "cmd", "package", "uninstall", "app.privatediary"))
        assertEquals(3, dryRun("shell", "am", "clear-debug-app", "app.privatediary"))
        assertEquals(3, dryRun("shell", "rm", "-r", "/sdcard/Android/data/app.privatediary"))
        assertEquals(0, dryRun("shell", "dumpsys", "package", "app.privatediary"))
        assertEquals(0, dryRun("shell", "pm", "list", "packages", "app.privatediary"))
        assertEquals(0, dryRun("shell", "am", "force-stop", "app.privatediary"))
    }

    @Test
    fun `the old test APK may be uninstalled but not cleared`() {
        // Review fix-separate-debug-packages #6: it targets the release package and may still be on the phone.
        assertEquals(0, dryRun("uninstall", "app.privatediary.test"))
        assertEquals(3, dryRun("shell", "pm", "clear", "app.privatediary.test"))
    }

    @Test
    fun `the guard refuses a destructive command that names no test package`() {
        assertEquals(3, dryRun("shell", "pm", "clear", "com.example.other"))
        assertEquals(3, dryRun("shell", "pm", "clear", "app.privatediary.debug", "app.privatediary"))
    }

    @Test
    fun `the guard lets commands through for the debug and benchmark builds`() {
        assertEquals(0, dryRun("shell", "pm", "clear", "app.privatediary.debug"))
        assertEquals(0, dryRun("uninstall", "app.privatediary.benchmark"))
        assertEquals(0, dryRun("uninstall", "app.privatediary.debug.test"))
        assertEquals(0, dryRun("shell", "run-as", "app.privatediary.debug", "ls", "no_backup"))
        assertEquals(0, dryRun("shell", "bmgr", "backupnow", "app.privatediary"))
    }

    private fun isComment(line: String) =
        line.trimStart().let { it.startsWith("#") || it.startsWith("*") || it.startsWith("//") }

    @Test
    fun `no other script, workflow or phone test runs uninstall, pm clear or run-as itself`() {
        val forbidden = Regex(
            """(^|\s|['"])(uninstall|run-as|pm\s+clear|pm\s+uninstall|cmd\s+package\s+(clear|uninstall))(\s|['"]|$)""",
        )
        // Review fix-separate-debug-packages, Info 10: workflows and phone tests too.
        val scripts = root.resolve("tool").walkTopDown().filter { it.extension == "ps1" && it != guard }.toList() +
            root.resolve(".github/workflows").walkTopDown().filter { it.extension == "yml" }.toList() +
            root.resolve("androidApp/src/androidTest").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(scripts.size >= 20, "found only ${scripts.size} files")
        val found = scripts.flatMap { file ->
            file.readLines().withIndex()
                .filter { (_, line) -> !isComment(line) }
                .filter { (_, line) -> forbidden.containsMatchIn(line) }
                .map { (i, line) -> "${file.relativeTo(root).invariantSeparatorsPath}:${i + 1}: ${line.trim()}" }
        }
        assertEquals(emptyList(), found)
    }
}
