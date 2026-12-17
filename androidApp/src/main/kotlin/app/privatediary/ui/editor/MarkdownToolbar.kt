package app.privatediary.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.IconAction
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons

private class Tool(
    val tag: String,
    val icon: ImageVector,
    val label: Int,
    val action: (String, TextRange) -> FormatEdit,
)

private val INLINE = listOf(
    Tool(UiTags.TOOL_BOLD, DiaryIcons.Bold, R.string.tool_bold) { t, s -> MarkdownFormat.wrap(t, s, "**") },
    Tool(UiTags.TOOL_ITALIC, DiaryIcons.Italic, R.string.tool_italic) { t, s -> MarkdownFormat.wrap(t, s, "_") },
    Tool(UiTags.TOOL_HEADING, DiaryIcons.Heading, R.string.tool_heading) { t, s ->
        MarkdownFormat.linePrefix(t, s, "# ")
    },
)

private val BLOCKS = listOf(
    Tool(UiTags.TOOL_LIST, DiaryIcons.BulletList, R.string.tool_list) { t, s -> MarkdownFormat.linePrefix(t, s, "- ") },
    Tool(UiTags.TOOL_CHECKLIST, DiaryIcons.TaskList, R.string.tool_checklist) { t, s ->
        MarkdownFormat.linePrefix(t, s, "- [ ] ")
    },
    Tool(UiTags.TOOL_QUOTE, DiaryIcons.Quote, R.string.tool_quote) { t, s -> MarkdownFormat.linePrefix(t, s, "> ") },
    Tool(UiTags.TOOL_RULE, DiaryIcons.Rule, R.string.tool_rule) { t, s -> MarkdownFormat.rule(t, s) },
)

/** The photo button at the end of the format bar (phase 3a): disabled when the entry has 20 photos or is adding. */
class PhotoTool(val enabled: Boolean, val onClick: () -> Unit)

/**
 * Bold, italic, heading | list, checklist, quote, rule | photo (SPEC 4.4), docked at the bottom right above the
 * keyboard (docs/design/android-ui.md section 5.5). Icon buttons of 48 dp, each named for TalkBack; the row scrolls
 * when it does not fit, so no button is ever cut off. Each format action is one undoable edit.
 */
@Composable
fun MarkdownToolbar(body: TextFieldState, modifier: Modifier = Modifier, photo: PhotoTool? = null) {
    Surface(color = Diary.colors.surface, modifier = modifier.fillMaxWidth()) {
        Box {
            HorizontalDivider(color = Diary.colors.border)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)
                    .testTag(UiTags.EDITOR_TOOLBAR),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                INLINE.forEach { ToolButton(it, body) }
                VerticalDivider(
                    Modifier.height(24.dp).padding(horizontal = 4.dp).width(1.dp),
                    color = Diary.colors.border,
                )
                BLOCKS.forEach { ToolButton(it, body) }
                if (photo != null) {
                    VerticalDivider(
                        Modifier.height(24.dp).padding(horizontal = 4.dp).width(1.dp),
                        color = Diary.colors.border,
                    )
                    IconAction(
                        DiaryIcons.Image,
                        stringResource(R.string.editor_add_photo),
                        photo.onClick,
                        UiTags.TOOL_PHOTO,
                        enabled = photo.enabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolButton(tool: Tool, body: TextFieldState) {
    IconAction(tool.icon, stringResource(tool.label), { body.apply(tool.action) }, tool.tag)
}

private fun TextFieldState.apply(action: (String, TextRange) -> FormatEdit) {
    val result = action(text.toString(), selection)
    edit {
        replace(0, length, result.text)
        selection = result.selection
    }
}
