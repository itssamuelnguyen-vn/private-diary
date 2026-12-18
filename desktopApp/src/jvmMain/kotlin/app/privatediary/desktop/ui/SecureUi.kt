// The one place allowed to use the raw window and dialog APIs (config/detekt/detekt.yml).
@file:Suppress("ForbiddenImport")

package app.privatediary.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

/**
 * The app's dialog frame (CONVENTION 3.4; docs/design/desktop-ui.md section 7), drawn inside the protected app
 * window: a `scrim` over the whole window, a `surface` card of at most 520 dp with a border, radius 18, padding 28 and
 * 18 between parts; a header with a 44 dp icon box, the [title] (20, 600) and the [description] (14, muted); then
 * [content]; then [footer] aligned to the end. Esc or a click on the scrim runs [onCancel] (when [cancelEnabled]).
 *
 * Enter or the keypad's Enter runs [onConfirm] when [confirmEnabled], on the key's **release**, and only for a press
 * that began inside this dialog ([EnterGate]): key repeats and a key still held from the screen before never confirm.
 * A focused button or field that uses the key itself (Tab to "Huỷ", then Enter) keeps it. An [irreversible] dialog
 * (its main button destroys something for good) never confirms from Enter, and opens with the focus on its cancel
 * button ([cancelFocus], attached by the caller to that button).
 */
@Composable
fun SecureDialog(
    tag: String,
    icon: ImageVector,
    title: String,
    onCancel: () -> Unit,
    footer: @Composable RowScope.() -> Unit,
    description: String? = null,
    cancelEnabled: Boolean = true,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = false,
    irreversible: Boolean = false,
    cancelFocus: FocusRequester? = null,
    focusKey: Any? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val c = AppTheme.colors
    val shape = RoundedCornerShape(DIALOG_RADIUS)
    val focus = remember { FocusRequester() }
    val tracker = LocalKeyTracker.current
    val gate = remember { EnterGate(heldAtStart = tracker.confirmKeyDown) }
    val release = remember { ReleaseHolder() }
    val confirm by rememberUpdatedState(onConfirm.takeIf { confirmEnabled && !irreversible })
    val cancel by rememberUpdatedState(onCancel.takeIf { cancelEnabled })
    Dialog(
        onDismissRequest = { cancel?.invoke() },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = cancelEnabled,
            usePlatformDefaultWidth = false,
            scrimColor = c.scrim,
        ),
    ) {
        CompositionLocalProvider(LocalInDialog provides true) {
            Column(
                Modifier
                    .widthIn(max = DIALOG_WIDTH)
                    .padding(24.dp)
                    .dropShadow(shape, Shadow(radius = 60.dp, color = c.dialogShadow, offset = DpOffset(0.dp, 24.dp)))
                    .clip(shape)
                    .background(c.surface)
                    .border(1.dp, c.border, shape)
                    .onPreviewKeyEvent { previewDialogKey(it, tracker, gate, release) { cancel?.invoke() } }
                    .onKeyEvent { dialogConfirmKey(it, release, confirm) }
                    .focusRequester(focus)
                    .focusable()
                    .verticalScroll(rememberScrollState())
                    .padding(DIALOG_PADDING)
                    .testTag(tag),
                verticalArrangement = Arrangement.spacedBy(DIALOG_GAP),
            ) {
                DialogHeader(icon, title, description)
                content()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    content = footer,
                )
            }
        }
        // Keys go to the dialog at once (Esc, Enter), not to the screen behind it; an irreversible one starts on "Huỷ".
        // Again whenever [focusKey] changes: the dialog's content changed after a native dialog, which left the focus
        // nowhere and Esc unanswered (7d-D K15).
        LaunchedEffect(focusKey) { (cancelFocus?.takeIf { irreversible } ?: focus).requestFocus() }
    }
}

/** Whether this content is inside a [SecureDialog]: fields then leave Enter to the dialog ([EnterGate]). */
val LocalInDialog = staticCompositionLocalOf { false }

/** The gate's answer for the confirm-key release in flight, from the preview pass to the bubbling pass. */
private class ReleaseHolder {
    var fire = false
}

@Composable
private fun DialogHeader(icon: ImageVector, title: String, description: String?) {
    val c = AppTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.size(ICON_BOX).clip(RoundedCornerShape(12.dp)).background(c.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = c.accentInk, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = AppTheme.type.heading, color = c.text)
            if (description != null) Text(description, style = AppTheme.type.body, color = c.muted)
        }
    }
}

/**
 * First pass, before the focused element: Esc cancels (key down); a confirm key is recorded in [tracker] and in
 * [gate], which says in [release] whether this event is the release of a press begun in the dialog. Ctrl+Enter is
 * a window shortcut, never a press of the dialog. Only Esc is consumed here.
 */
private fun previewDialogKey(
    event: KeyEvent,
    tracker: KeyTracker,
    gate: EnterGate,
    release: ReleaseHolder,
    onCancel: () -> Unit,
): Boolean {
    when {
        event.key == Key.Escape -> if (event.type == KeyEventType.KeyDown) onCancel()
        isConfirmKey(event.key) -> {
            tracker.onEvent(event)
            val ctrlPress = event.type == KeyEventType.KeyDown && event.isCtrlPressed
            release.fire = !ctrlPress && gate.onConfirmKey(event.type)
        }
    }
    return event.key == Key.Escape
}

/** Second pass, when nothing focused inside used the key: the release the gate allowed runs [onConfirm]. */
private fun dialogConfirmKey(event: KeyEvent, release: ReleaseHolder, onConfirm: (() -> Unit)?): Boolean {
    if (!isConfirmKey(event.key)) return false
    val fire = release.fire
    release.fire = false
    if (fire && event.type == KeyEventType.KeyUp) onConfirm?.invoke()
    return true
}

private val DIALOG_WIDTH = 520.dp + 48.dp
private val DIALOG_RADIUS = 18.dp
private val DIALOG_PADDING = 28.dp
private val DIALOG_GAP = 18.dp
private val ICON_BOX = 44.dp

/** The app's date picker dialog (CONVENTION 3.4), on the theme's surface with the dialog radius. */
@OptIn(ExperimentalMaterial3Api::class) // DatePicker is still experimental in Material 3.
@Composable
fun SecureDatePickerDialog(
    state: DatePickerState,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    val colors = DatePickerDefaults.colors(containerColor = AppTheme.colors.surface)
    DatePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        shape = RoundedCornerShape(DIALOG_RADIUS),
        colors = colors,
    ) {
        // 7d-D K6: the title in the app's language (Material's own text is English on the desktop); no switch to the
        // text input mode, whose labels are English too.
        DatePicker(
            state = state,
            colors = colors,
            title = {
                Text(
                    S.PICK_DATE.text,
                    modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                    color = AppTheme.colors.muted,
                )
            },
            showModeToggle = false,
        )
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
