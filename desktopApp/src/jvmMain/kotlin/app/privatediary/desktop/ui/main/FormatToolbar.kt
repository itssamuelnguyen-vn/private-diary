package app.privatediary.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureTooltip
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme

/**
 * The floating format bar (docs/design/desktop-ui.md section 5): Bold, Italic, Heading | bullet list, task list,
 * quote | add images. Each button names itself in a tooltip (with Ctrl+B / Ctrl+I where there is one). The buttons
 * never take the keyboard focus, so the text keeps it and its selection while the mouse formats.
 */
@Composable
fun FormatToolbar(onChange: (EditorChange) -> Unit, onAddImages: () -> Unit, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .dropShadow(shape, Shadow(radius = 2.dp, color = c.toolbarShadowNear, offset = DpOffset(0.dp, 1.dp)))
            .dropShadow(shape, Shadow(radius = 30.dp, color = c.toolbarShadowFar, offset = DpOffset(0.dp, 10.dp)))
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.border, shape)
            .padding(4.dp)
            .testTag(UiTags.FORMAT_TOOLBAR),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        LetterButton("B", S.FORMAT_BOLD.text, UiTags.FORMAT_BOLD, FontWeight.Bold) { onChange(EditorChange.Bold) }
        LetterButton("I", S.FORMAT_ITALIC.text, UiTags.FORMAT_ITALIC, italic = true) { onChange(EditorChange.Italic) }
        LetterButton("H", S.FORMAT_HEADING.text, UiTags.FORMAT_HEADING, FontWeight.SemiBold) {
            onChange(EditorChange.Line.HEADING)
        }
        Separator()
        IconToolButton(AppIcons.BulletList, S.FORMAT_BULLETS.text, UiTags.FORMAT_BULLETS) {
            onChange(EditorChange.Line.BULLETS)
        }
        IconToolButton(AppIcons.TaskList, S.FORMAT_TASKS.text, UiTags.FORMAT_TASKS) {
            onChange(EditorChange.Line.TASKS)
        }
        IconToolButton(AppIcons.Quote, S.FORMAT_QUOTE.text, UiTags.FORMAT_QUOTE) { onChange(EditorChange.Line.QUOTE) }
        Separator()
        IconToolButton(AppIcons.Image, S.ADD_IMAGES.text, UiTags.FORMAT_IMAGE, onAddImages)
    }
}

@Composable
private fun Separator() {
    Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(20.dp).background(AppTheme.colors.border))
}

@Composable
private fun ToolButton(name: String, tag: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    SecureTooltip(name) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (hovered) AppTheme.colors.selected else Color.Transparent)
                .hoverable(interaction)
                .focusProperties { canFocus = false }
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = name }
                .testTag(tag),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

@Composable
private fun LetterButton(
    letter: String,
    name: String,
    tag: String,
    weight: FontWeight = FontWeight.Normal,
    italic: Boolean = false,
    onClick: () -> Unit,
) = ToolButton(name, tag, onClick) {
    Text(
        letter,
        style = AppTheme.type.entryBody.copy(
            fontWeight = weight,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        ),
        color = AppTheme.colors.text,
    )
}

@Composable
private fun IconToolButton(icon: ImageVector, name: String, tag: String, onClick: () -> Unit) =
    ToolButton(name, tag, onClick) {
        Icon(icon, contentDescription = null, tint = AppTheme.colors.text, modifier = Modifier.size(20.dp))
    }
