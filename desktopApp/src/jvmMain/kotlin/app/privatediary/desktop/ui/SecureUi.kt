// The one place allowed to use the raw window and dialog APIs (config/detekt/detekt.yml).
@file:Suppress("ForbiddenImport")

package app.privatediary.desktop.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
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
