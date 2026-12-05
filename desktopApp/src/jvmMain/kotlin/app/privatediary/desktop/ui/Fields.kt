package app.privatediary.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.theme.AppTheme

/** Height of an input (docs/design/desktop-ui.md section 4: 46–48). */
val FIELD_HEIGHT: Dp = 48.dp

private val FIELD_PADDING = 14.dp
private val FIELD_PADDING_BEFORE_TRAILING = 4.dp
private val RING = 4.dp
private val BORDER = 1.dp
private val BORDER_FOCUSED = 1.5.dp

/** Label above an input (13, 500). */
@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, style = AppTheme.type.label, color = AppTheme.colors.text, modifier = modifier)

/**
 * The frame of a single-line input: `surface`, `border`, radius 12; while [focused] an `accent` border and a 4 dp
 * `ring` halo. [trailing] sits at the end (the eye of a password field).
 */
@Composable
fun FieldFrame(
    focused: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = AppTheme.colors
    val shape = RoundedCornerShape(CONTROL_RADIUS)
    Row(
        modifier
            .fillMaxWidth()
            .height(FIELD_HEIGHT)
            .focusHalo(focused, c.ring, CONTROL_RADIUS)
            .background(c.surface, shape)
            .border(if (focused) BORDER_FOCUSED else BORDER, if (focused) c.accent else c.border, shape)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .padding(
                start = FIELD_PADDING,
                end = if (trailing != null) FIELD_PADDING_BEFORE_TRAILING else FIELD_PADDING,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart, content = content)
        trailing?.invoke()
    }
}

/** A [RING]-wide halo of [color] around the element, drawn outside its bounds when [show]. */
fun Modifier.focusHalo(show: Boolean, color: Color, radius: Dp): Modifier = drawBehind {
    if (show) {
        val w = RING.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(-w, -w),
            size = Size(size.width + 2 * w, size.height + 2 * w),
            cornerRadius = CornerRadius(radius.toPx() + w),
        )
    }
}

/** A single-line text input on [value] (device name, the XOÁ confirmation). Enter runs [onSubmit] if given. */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String? = null,
    onSubmit: (() -> Unit)? = null,
) {
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = AppTheme.type.body.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth().testTag(tag).onPreviewKeyEvent {
            val enter = onSubmit != null && it.type == KeyEventType.KeyDown && it.key == Key.Enter
            if (enter) onSubmit?.invoke()
            enter
        },
        decorationBox = { inner ->
            FieldFrame(focused, enabled) {
                if (value.isEmpty() && placeholder != null) {
                    Text(placeholder, style = AppTheme.type.body, color = c.muted)
                }
                inner()
            }
        },
    )
}
