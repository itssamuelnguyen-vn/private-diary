package app.privatediary.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * docs/design/android-ui.md section 6: every string the user sees comes from resources (Vietnamese and English).
 * Android Lint's HardcodedText only checks XML layouts, so this test reads the Compose code: no string literal in
 * `Text(…)`, `contentDescription`, `label`, `placeholder` or `title`, and no Unicode symbol or emoji used as an
 * icon. Not checked on purpose: file-format strings, JSON keys, internal file names, tags (`UiTags`), log-free code.
 */
class NoHardcodedUiTextTest {
    private val root = File("src/main/kotlin/app/privatediary/ui")

    private val uiLiteral = Regex(
        """(?:\bText\(\s*(?:text\s*=\s*)?|\b(?:contentDescription|label|placeholder|title)\s*=\s*)"""",
    )

    /** A string literal, token by token from the start of the line, so text between two literals is never read. */
    private val literal = Regex(""""((?:[^"\\\n]|\\.)*)"""")

    /**
     * A symbol or emoji used as an icon: Unicode So (★ ☰ ☐ ❝ …), the emoji planes, and "×". Other math symbols
     * (`>`, `+`, `=`) are Markdown syntax or code, not icons.
     */
    private val symbol = Regex("""[\p{So}\x{1F300}-\x{1FAFF}×]""")

    private fun code(file: File): List<Pair<Int, String>> {
        var inBlock = false
        return file.readLines().mapIndexedNotNull { i, raw ->
            var line = raw
            if (inBlock) {
                val end = line.indexOf("*/")
                if (end < 0) return@mapIndexedNotNull null
                line = line.substring(end + 2)
                inBlock = false
            }
            val start = line.indexOf("/*")
            if (start >= 0 && !line.substring(0, start).contains('"')) {
                inBlock = !line.substring(start).contains("*/")
                line = line.substring(0, start)
            }
            line = line.replace(Regex("""(^|\s)//.*$"""), "")
            if (line.isBlank()) null else (i + 1) to line
        }
    }

    private fun findings(): Map<String, Int> {
        val found = sortedMapOf<String, Int>()
        root.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val name = file.relativeTo(root).invariantSeparatorsPath
            // Regex patterns are code, not text: their symbols are not icons.
            code(file).filterNot { (_, line) -> line.contains("Regex(") }.forEach { (_, line) ->
                val symbols = literal.findAll(line).count { symbol.containsMatchIn(it.groupValues[1]) }
                val hits = uiLiteral.findAll(line).count() + symbols
                if (hits > 0) found[name] = (found[name] ?: 0) + hits
            }
        }
        return found
    }

    @Test
    fun `no user-visible text or symbol icon is written in the kotlin code`() {
        assertEquals(KNOWN, findings(), "Move the text into res/values*/strings.xml, or the icon into DiaryIcons")
    }

    private companion object {
        /**
         * Places not converted yet, removed screen group by screen group (docs/design/android-ui-audit.md section 3).
         * The test fails when an entry disappears too, so this list only shrinks.
         */
        val KNOWN: Map<String, Int> = sortedMapOf(
            "onboarding/OnboardingScreens.kt" to 1,
        )
    }
}
