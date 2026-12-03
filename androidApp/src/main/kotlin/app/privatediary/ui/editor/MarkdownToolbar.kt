package app.privatediary.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import app.privatediary.ui.UiTags

/** Bold, italic, heading, list, checklist, quote, rule (SPEC 4.4). Each action is one undoable edit. */
@Composable
fun MarkdownToolbar(body: TextFieldState) {
    val tools = listOf<Triple<String, String, (String, TextRange) -> FormatEdit>>(
        Triple(UiTags.TOOL_BOLD, "B") { t, s -> MarkdownFormat.wrap(t, s, "**") },
        Triple(UiTags.TOOL_ITALIC, "I") { t, s -> MarkdownFormat.wrap(t, s, "_") },
        Triple(UiTags.TOOL_HEADING, "H") { t, s -> MarkdownFormat.linePrefix(t, s, "# ") },
        Triple(UiTags.TOOL_LIST, "•") { t, s -> MarkdownFormat.linePrefix(t, s, "- ") },
        Triple(UiTags.TOOL_CHECKLIST, "☐") { t, s -> MarkdownFormat.linePrefix(t, s, "- [ ] ") },
        Triple(UiTags.TOOL_QUOTE, "❝") { t, s -> MarkdownFormat.linePrefix(t, s, "> ") },
        Triple(UiTags.TOOL_RULE, "—") { t, s -> MarkdownFormat.rule(t, s) },
    )
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag(UiTags.EDITOR_TOOLBAR)) {
        tools.forEach { (tag, label, action) ->
            TextButton(onClick = { body.apply(action) }, modifier = Modifier.testTag(tag)) { Text(label) }
        }
    }
}

private fun TextFieldState.apply(action: (String, TextRange) -> FormatEdit) {
    val result = action(text.toString(), selection)
    edit {
        replace(0, length, result.text)
        selection = result.selection
    }
}
