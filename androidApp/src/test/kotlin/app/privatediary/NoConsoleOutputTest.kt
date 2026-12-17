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
    private val forbidden = Regex(
        listOf(
            """\b(println|print|printStackTrace)\s*\(""", // a call
            """::\s*(println|print|printStackTrace)\b""", // a function reference
            """\bSystem\s*\.\s*(out|err|console|getLogger)\b""",
            """\bFileDescriptor\s*\.\s*(out|err)\b""",
            """\bandroid\.util\.Log\b""", // by its full name, which detekt's import rule does not see
            """\bjava\.util\.logging\b""",
        ).joinToString("|"),
    )

    private fun mainSources(): List<File> =
        listOf("androidApp", "shared", "desktopApp").flatMap { module ->
            root.resolve("$module/src").listFiles().orEmpty()
                .filter { !it.name.contains("test", ignoreCase = true) }
                .flatMap { set -> set.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList() }
        }

    /** Comment lines are skipped; a trailing comment is not cut off, so a string holding "//" hides nothing. */
    private fun isCode(line: String) =
        line.trimStart().let { !it.startsWith("*") && !it.startsWith("//") && !it.startsWith("/*") }

    @Test
    fun `no main source writes to the console`() {
        val sources = mainSources()
        assertTrue(sources.size > 100, "found only ${sources.size} sources under $root")
        val found = sources.flatMap { file ->
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (path in allowed) return@flatMap emptyList()
            file.readLines().mapIndexedNotNull { i, line ->
                "$path:${i + 1}".takeIf { isCode(line) && forbidden.containsMatchIn(line) }
            }
        }
        assertEquals(emptyList(), found)
    }

    @Test
    fun `the check sees what it looks for`() {
        val bad = listOf(
            "println(x)", "e.printStackTrace()", "System.err.println(1)", "System.out.flush()", "forEach(::println)",
            "onFailure(Throwable::printStackTrace)", "android.util.Log.e(tag, m)",
            "java.util.logging.Logger.getLogger(n)",
            "System.getLogger(n)", "System.console()?.printf(s)", "FileOutputStream(FileDescriptor.err)",
            "val url = \"https://x\"; println(url)",
        )
        for (line in bad) {
            assertTrue(forbidden.containsMatchIn(line), line)
        }
        for (line in listOf("blueprint(x)", "printer.render()", "val printed = 1")) {
            assertTrue(!forbidden.containsMatchIn(line), line)
        }
    }
}
