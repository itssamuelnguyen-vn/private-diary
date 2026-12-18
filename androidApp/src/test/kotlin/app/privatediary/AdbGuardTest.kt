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

    @Test
    fun `no other script in tool runs uninstall, pm clear or run-as itself`() {
        val forbidden = Regex("""(^|\s|['"])(uninstall|run-as|pm\s+clear|pm\s+uninstall)(\s|['"]|$)""")
        val scripts = root.resolve("tool").walkTopDown().filter { it.extension == "ps1" && it != guard }.toList()
        assertTrue(scripts.size >= 5, "found only ${scripts.size} scripts")
        val found = scripts.flatMap { file ->
            file.readLines().withIndex()
                .filter { (_, line) -> !line.trimStart().startsWith("#") && forbidden.containsMatchIn(line) }
                .map { (i, line) -> "${file.relativeTo(root).invariantSeparatorsPath}:${i + 1}: ${line.trim()}" }
        }
        assertEquals(emptyList(), found)
    }
}
