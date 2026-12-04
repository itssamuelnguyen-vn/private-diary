package app.privatediary.desktop.ui.main

import androidx.compose.ui.text.TextRange

/** The result of a toolbar action: the new text and selection. */
data class FormatEdit(val text: String, val selection: TextRange)

/**
 * Same as the Android editor's MarkdownFormat (kept apart: the Android one lives in androidApp). Desktop shortcuts
 * Ctrl+B / Ctrl+I use [wrap] (SPEC 5.2).
 *
 * Markdown toolbar of the editor (SPEC 4.4) as pure functions: wrap the selection (bold, italic), toggle a prefix on
 * every selected line (heading, list, checklist, quote), insert a horizontal rule on its own line.
 */
object MarkdownFormat {
    fun wrap(text: String, selection: TextRange, marker: String): FormatEdit {
        val s = selection.min
        val e = selection.max
        val m = marker.length
        val wrapped = s >= m && e + m <= text.length && text.startsWith(marker, s - m) && text.startsWith(marker, e)
        return when {
            s != e && wrapped -> FormatEdit(
                text.substring(0, s - m) + text.substring(s, e) + text.substring(e + m),
                TextRange(s - m, e - m),
            )
            s == e -> FormatEdit(text.substring(0, s) + marker + marker + text.substring(s), TextRange(s + m))
            else -> FormatEdit(
                text.substring(0, s) + marker + text.substring(s, e) + marker + text.substring(e),
                TextRange(s + m, e + m),
            )
        }
    }

    fun linePrefix(text: String, selection: TextRange, prefix: String): FormatEdit {
        val start = text.lastIndexOf('\n', selection.min - 1) + 1
        val end = text.indexOf('\n', selection.max).let { if (it < 0) text.length else it }
        val lines = text.substring(start, end).split('\n')
        val remove = lines.all { it.startsWith(prefix) }
        val block = lines.joinToString("\n") {
            when {
                remove -> it.removePrefix(prefix)
                it.startsWith(prefix) -> it
                else -> prefix + it
            }
        }
        val newText = text.substring(0, start) + block + text.substring(end)
        val newSelection = if (selection.collapsed) {
            val shift = if (remove) -prefix.length else if (lines.first().startsWith(prefix)) 0 else prefix.length
            TextRange((selection.min + shift).coerceIn(start, start + block.length))
        } else {
            TextRange(start, start + block.length)
        }
        return FormatEdit(newText, newSelection)
    }

    fun rule(text: String, selection: TextRange): FormatEdit {
        val at = selection.min
        val before = when {
            at == 0 -> ""
            text[at - 1] == '\n' -> "\n"
            else -> "\n\n"
        }
        val insert = before + "---\n\n"
        return FormatEdit(text.substring(0, at) + insert + text.substring(selection.max), TextRange(at + insert.length))
    }
}
