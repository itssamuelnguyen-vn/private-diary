package app.privatediary

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * SPEC 9.3: the code of the apps writes nothing to the console or a log: no println, print, printStackTrace,
 * System.out or System.err in the main sources of any module. The one exception is DevCapture.printLine of the desktop
 * app, which writes in a development run only. android.util.Log is forbidden by detekt (config/detekt/detekt.yml).
 * Runs with the androidApp unit tests, so the laptop checks the three modules (quickCheck).
 */
class NoConsoleOutputTest {
    private val root = File("..").canonicalFile
    private val allowed = setOf("desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/security/DevCapture.kt")
    private val forbidden = Regex("""\b(println|print|printStackTrace)\s*\(|\bSystem\s*\.\s*(out|err)\b""")

    private fun mainSources(): List<File> =
        listOf("androidApp", "shared", "desktopApp").flatMap { module ->
            root.resolve("$module/src").listFiles().orEmpty()
                .filter { !it.name.contains("test", ignoreCase = true) }
                .flatMap { set -> set.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList() }
        }

    private fun isCode(line: String) = !line.trimStart().startsWith("*")

    @Test
    fun `no main source writes to the console`() {
        val sources = mainSources()
        assertTrue(sources.size > 100, "found only ${sources.size} sources under $root")
        val found = sources.flatMap { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (path in allowed) return@flatMap emptyList()
            file.readLines().mapIndexedNotNull { i, line ->
                val code = line.substringBefore("//")
                "$path:${i + 1}".takeIf { isCode(code) && forbidden.containsMatchIn(code) }
            }
        }
        assertEquals(emptyList(), found)
    }

    @Test
    fun `the check sees what it looks for`() {
        for (line in listOf("println(x)", "e.printStackTrace()", "System.err.println(1)", "System.out.flush()")) {
            assertTrue(forbidden.containsMatchIn(line), line)
        }
        for (line in listOf("blueprint(x)", "printer.render()", "val printed = 1")) {
            assertTrue(!forbidden.containsMatchIn(line), line)
        }
    }
}
