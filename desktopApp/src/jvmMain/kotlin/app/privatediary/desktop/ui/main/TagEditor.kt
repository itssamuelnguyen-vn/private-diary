package app.privatediary.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.dashedBorder
import app.privatediary.desktop.ui.focusOutline
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme

/**
 * Tags of the draft (docs/design/desktop-ui.md section 5): `accentSoft` pills with a × that shows on hover or on
 * keyboard focus, then a dashed "+ Thêm tag" field: Enter adds what was typed (commas split it into several tags).
 * Below them, why a tag was [refused], or that a draft from before the limit must lose some tags to be saved
 * (SPEC 5.4).
 */
@OptIn(ExperimentalLayoutApi::class) // FlowRow
@Composable
fun TagEditor(tags: List<String>, refused: Boolean, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            for (tag in tags) TagPill(tag) { onRemove(tag) }
            // What was typed stays in the field when there is no room for it.
            AddTagField(keepTyped = tags.size >= TAGS_PER_DRAFT, onAdd)
        }
        when {
            tags.size > TAGS_PER_DRAFT ->
                ErrorLine(S.TAG_OVER_LIMIT.format(tags.size, TAGS_PER_DRAFT), UiTags.TAG_LIMIT)
            refused -> ErrorLine(S.TAG_LIMIT.format(TAGS_PER_DRAFT), UiTags.TAG_LIMIT)
        }
    }
}

@Composable
private fun TagPill(name: String, onRemove: () -> Unit) {
    val c = AppTheme.colors
    val pill = remember { MutableInteractionSource() }
    val button = remember { MutableInteractionSource() }
    val hovered by pill.collectIsHoveredAsState()
    val focused by button.collectIsFocusedAsState()
    Row(
        Modifier
            .clip(RoundedCornerShape(PILL))
            .background(c.accentSoft)
            .hoverable(pill)
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
            .testTag(UiTags.tag(name)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.TAG_CHIP.format(name), style = AppTheme.type.small, color = c.accentInk)
        Spacer(Modifier.width(4.dp))
        val description = S.REMOVE_TAG.format(name)
        Box(
            Modifier
                .size(18.dp)
                .alpha(if (hovered || focused) 1f else 0f)
                .focusOutline(button, CircleShape)
                .clip(CircleShape)
                .clickable(interactionSource = button, indication = null, role = Role.Button, onClick = onRemove)
                .semantics { contentDescription = description }
                .testTag(UiTags.removeTag(name)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Close, contentDescription = null, tint = c.accentInk, modifier = Modifier.size(12.dp))
        }
    }
}

@Composable
private fun AddTagField(keepTyped: Boolean, onAdd: (String) -> Unit) {
    val c = AppTheme.colors
    var typed by remember { mutableStateOf("") }
    val add = {
        typed.split(',').forEach(onAdd)
        if (!keepTyped) typed = ""
    }
    BasicTextField(
        value = typed,
        onValueChange = { typed = it },
        singleLine = true,
        textStyle = AppTheme.type.small.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier
            .widthIn(min = 110.dp, max = 220.dp)
            .testTag(UiTags.TAG_INPUT)
            .onPreviewKeyEvent {
                val enter = it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)
                if (enter) add()
                enter
            },
        decorationBox = { inner ->
            Box(
                Modifier.dashedBorder(c.border, PILL_RADIUS).padding(horizontal = 12.dp, vertical = 5.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (typed.isEmpty()) Text(S.ADD_TAG.text, style = AppTheme.type.small, color = c.muted)
                inner()
            }
        },
    )
}

private val PILL = 999.dp
private val PILL_RADIUS = 14.dp
