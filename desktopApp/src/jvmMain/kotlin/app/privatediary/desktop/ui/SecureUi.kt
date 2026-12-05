// The one place allowed to use the raw window and dialog APIs (config/detekt/detekt.yml).
@file:Suppress("ForbiddenImport")

package app.privatediary.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.theme.AppTheme
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import app.privatediary.desktop.security.windows.WindowsDisplayAffinity
import app.privatediary.desktop.security.windows.WindowsTheme

/**
 * Every top-level window of the app (SPEC 5.5, 9.2): the raw `Window` plus capture exclusion
 * (`WDA_EXCLUDEFROMCAPTURE`) applied as soon as the window exists. The global AWT listener installed in `main`
 * covers windows made elsewhere; this applies it again for this window directly. The title bar is dark when
 * [darkTitleBar] (docs/design/desktop-ui.md section 1), and follows it as it changes.
 */
@Composable
fun SecureWindow(
    title: String,
    state: WindowState,
    icon: Painter?,
    onCloseRequest: () -> Unit,
    darkTitleBar: Boolean = false,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    content: @Composable FrameWindowScope.() -> Unit,
) {
    Window(
        onCloseRequest = onCloseRequest,
        state = state,
        title = title,
        icon = icon,
        onPreviewKeyEvent = onPreviewKeyEvent,
    ) {
        DisposableEffect(window) {
            WindowsDisplayAffinity.protect(window)
            onDispose { }
        }
        LaunchedEffect(window, darkTitleBar) { WindowsTheme.setDarkTitleBar(window, darkTitleBar) }
        content()
    }
}

/** The app's alert dialog (CONVENTION 3.4): drawn inside the protected app window. */
@Composable
fun SecureAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
    )
}

/** The app's date picker dialog (CONVENTION 3.4). */
@OptIn(ExperimentalMaterial3Api::class) // DatePicker is still experimental in Material 3.
@Composable
fun SecureDatePickerDialog(
    state: DatePickerState,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    DatePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
    ) {
        DatePicker(state = state)
    }
}

/**
 * The app's drop-down menu (CONVENTION 3.4): Material's menu is a popup, drawn inside the protected app window
 * (covered anyway by the global capture listener if it ever becomes a window of its own). Colours from the theme.
 */
@Composable
fun SecureDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 4.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = AppTheme.colors
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        shape = RoundedCornerShape(12.dp),
        containerColor = c.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.border),
        content = content,
    )
}

/**
 * A tooltip shown while the pointer rests on [content] (CONVENTION 3.4): the desktop tooltip is a popup inside the
 * protected app window. [text] is the button's name, with its shortcut if it has one. The tooltip sits beside the
 * element ([TooltipSide]), never over it, so it can never catch the next click.
 */
@OptIn(ExperimentalFoundationApi::class) // TooltipArea is still experimental on the desktop.
@Composable
fun SecureTooltip(
    text: String,
    modifier: Modifier = Modifier,
    side: TooltipSide = TooltipSide.ABOVE,
    content: @Composable () -> Unit,
) {
    val c = AppTheme.colors
    TooltipArea(
        tooltip = {
            Text(
                text,
                style = AppTheme.type.caption,
                color = c.text,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        },
        modifier = modifier,
        delayMillis = TOOLTIP_DELAY_MS,
        tooltipPlacement = when (side) {
            TooltipSide.ABOVE -> TooltipPlacement.ComponentRect(
                anchor = Alignment.TopCenter,
                alignment = Alignment.TopCenter,
                offset = DpOffset(0.dp, -TOOLTIP_GAP),
            )
            TooltipSide.END -> TooltipPlacement.ComponentRect(
                anchor = Alignment.CenterEnd,
                alignment = Alignment.CenterEnd,
                offset = DpOffset(TOOLTIP_GAP, 0.dp),
            )
        },
        content = content,
    )
}

private const val TOOLTIP_DELAY_MS = 500
private val TOOLTIP_GAP = 6.dp

/** Where a tooltip goes: above the element (format bar), or after it (navigation rail). */
enum class TooltipSide { ABOVE, END }
