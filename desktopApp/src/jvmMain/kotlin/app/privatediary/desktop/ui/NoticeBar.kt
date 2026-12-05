package app.privatediary.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme
import kotlinx.coroutines.delay

/**
 * A notice strip at the bottom of the writing area, or of the window on other screens (docs/design/desktop-ui.md
 * section 8), never Java's error dialog. With [autoHide] it closes itself after [AUTO_HIDE_MS] (small errors: an
 * image, the file dialog); the count pauses while the pointer is on the strip. Without it (an unexpected error,
 * SPEC 5.5) it stays until closed. [textTag] marks the message, [closeTag] the close button.
 */
@Composable
fun NoticeBar(
    text: String,
    textTag: String,
    closeTag: String,
    onClose: () -> Unit,
    autoHide: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val close by rememberUpdatedState(onClose)
    if (autoHide) {
        var remaining by remember(text) { mutableLongStateOf(AUTO_HIDE_MS) }
        LaunchedEffect(text, hovered) {
            if (hovered) return@LaunchedEffect
            while (remaining > 0) {
                val step = minOf(TICK_MS, remaining)
                delay(step)
                remaining -= step
            }
            close()
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .widthIn(max = MAX_WIDTH)
            .dropShadow(shape, Shadow(radius = 30.dp, color = c.toolbarShadowFar, offset = DpOffset(0.dp, 10.dp)))
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.border, shape)
            .hoverable(interaction)
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AppIcons.Alert, contentDescription = null, tint = c.danger, modifier = Modifier.size(18.dp))
        Text(text, style = AppTheme.type.small, color = c.text, modifier = Modifier.weight(1f).testTag(textTag))
        AppIconButton(AppIcons.Close, S.NOTICE_CLOSE.text, onClose, closeTag)
    }
}

/** How long a small notice stays (docs/design/desktop-ui.md section 8). */
const val AUTO_HIDE_MS: Long = 6_000L
private const val TICK_MS = 100L
private val MAX_WIDTH = 560.dp
