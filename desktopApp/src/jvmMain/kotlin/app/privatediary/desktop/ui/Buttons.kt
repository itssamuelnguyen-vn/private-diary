package app.privatediary.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.theme.AppTheme

/** Height of primary and secondary buttons (docs/design/desktop-ui.md section 4: 42–48). */
val BUTTON_HEIGHT: Dp = 46.dp

/** Corner radius of buttons and inputs (10–12). */
val CONTROL_RADIUS: Dp = 12.dp

private val ICON_GAP = 8.dp
private val BUTTON_ICON = 18.dp
private val BUTTON_PADDING = PaddingValues(horizontal = 18.dp)

/** Opacity of a disabled control. */
const val DISABLED_ALPHA: Float = 0.45f

/**
 * Filled accent button: the main action of a screen or dialog. A [danger] one (`danger` / `onDanger`) confirms what
 * cannot be undone (docs/design/desktop-ui.md section 7).
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    danger: Boolean = false,
) {
    val c = AppTheme.colors
    val container = if (danger) c.danger else c.accent
    val content = if (danger) c.onDanger else c.onAccent
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(CONTROL_RADIUS),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container.copy(alpha = DISABLED_ALPHA),
            disabledContentColor = content,
        ),
        contentPadding = BUTTON_PADDING,
        modifier = modifier.height(BUTTON_HEIGHT).testTag(tag),
    ) { ButtonContent(text, icon) }
}

/** Outlined button on `surface`: secondary actions ("Huỷ", "Mở bằng tài khoản Windows"). */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    content: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = AppTheme.colors
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(CONTROL_RADIUS),
        border = BorderStroke(1.dp, c.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = c.surface,
            contentColor = c.text,
            disabledContainerColor = c.surface,
            disabledContentColor = c.text.copy(alpha = DISABLED_ALPHA),
        ),
        contentPadding = BUTTON_PADDING,
        modifier = modifier.height(BUTTON_HEIGHT).testTag(tag),
    ) {
        if (content != null) content() else ButtonContent(text, icon)
    }
}

/** A text-only action in the accent colour ("Tắt mở bằng tài khoản Windows", "Quay lại"). */
@Composable
fun LinkButton(text: String, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(CONTROL_RADIUS),
        colors = ButtonDefaults.textButtonColors(contentColor = AppTheme.colors.accent),
        modifier = modifier.testTag(tag),
    ) { Text(text, style = AppTheme.type.button) }
}

@Composable
private fun ButtonContent(text: String, icon: ImageVector?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(BUTTON_ICON))
            Spacer(Modifier.width(ICON_GAP))
        }
        Text(text, style = AppTheme.type.button)
    }
}

/**
 * A 36×36 icon-only button (docs/design/desktop-ui.md section 4) with its [description] for screen readers; hover
 * shows `selected`, keyboard focus shows a 2 dp accent outline.
 */
@Composable
fun AppIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = AppTheme.colors.muted,
    size: Dp = ICON_BUTTON,
    iconSize: Dp = ICON_IN_BUTTON,
    selected: Boolean? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(ICON_BUTTON_RADIUS)
    Box(
        modifier
            .size(size)
            .focusOutline(interaction, shape)
            .clip(shape)
            .background(if (hovered && enabled) AppTheme.colors.selected else Color.Transparent)
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .then(if (selected != null) Modifier.semantics { this.selected = selected } else Modifier)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** A 2 dp accent outline while [interaction] holds keyboard focus (docs/design/desktop-ui.md section 4). */
@Composable
fun Modifier.focusOutline(interaction: MutableInteractionSource, shape: Shape): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    return if (focused) border(FOCUS_OUTLINE, AppTheme.colors.accent, shape) else this
}

/** A row of buttons aligned to the end, 12 apart (dialog footers, startup screens). */
@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

private val ICON_BUTTON = 36.dp
private val ICON_IN_BUTTON = 20.dp
private val ICON_BUTTON_RADIUS = 10.dp
private val FOCUS_OUTLINE = 2.dp
