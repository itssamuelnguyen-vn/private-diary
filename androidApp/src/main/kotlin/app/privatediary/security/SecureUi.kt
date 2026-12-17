@file:Suppress("ForbiddenImport") // The one place allowed to use the raw dialog APIs (config/detekt/detekt.yml).

package app.privatediary.security

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.SecureFlagPolicy
import app.privatediary.BuildConfig
import app.privatediary.ui.theme.AppFontScale
import app.privatediary.ui.theme.PickerFontScale
import java.io.File

/**
 * Window protection (SPEC 9.1, T2, your requirement 5). Call first in `onCreate`, BEFORE `super.onCreate` and
 * `setContent`: no frame is ever drawn without FLAG_SECURE, and the recents thumbnail is blank.
 *
 * The one exception is the debug build with the UI-audit marker file (SPEC 9.1, [debugScreenCaptureAllowed]): then
 * FLAG_SECURE is left off so `adb exec-out screencap` works, and [MainActivity][app.privatediary.MainActivity] shows a
 * red banner on every screen. The recents thumbnail stays blank either way.
 *
 * @param recentsScreenshot turns the recents thumbnail on or off; a test gives its own.
 * @return true when FLAG_SECURE was left off (debug build with the marker only); pass it to
 *   [LocalScreenCaptureAllowed] and show the debug banner.
 */
fun Activity.secureWindow(
    recentsScreenshot: (Boolean) -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(it)
    },
): Boolean {
    val captureAllowed = debugScreenCaptureAllowed()
    if (!captureAllowed) {
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) recentsScreenshot(false)
    return captureAllowed
}

/**
 * True only in the debug build (`BuildConfig.DEBUG`) when the marker file named by [DebugCapture.markerName] exists in
 * `no_backup/` (written with `adb shell run-as`). Release and benchmark have an empty marker name: always false.
 */
internal fun Context.debugScreenCaptureAllowed(): Boolean {
    val marker = DebugCapture.markerName
    return BuildConfig.DEBUG && marker.isNotEmpty() && File(noBackupFilesDir, marker).exists()
}

/**
 * Whether the window was created without FLAG_SECURE ([secureWindow] returned true). Default false: dialogs are secure
 * unless the Activity says otherwise, which only the debug build with the marker file does.
 */
val LocalScreenCaptureAllowed: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/** FLAG_SECURE policy of every dialog window: on, except in the debug build with the UI-audit marker. */
internal fun dialogSecurePolicy(captureAllowed: Boolean): SecureFlagPolicy =
    if (captureAllowed && BuildConfig.DEBUG) SecureFlagPolicy.SecureOff else SecureFlagPolicy.SecureOn

/** SPEC 9.1 (T3): no autofill anywhere in the window, password fields included. Call before `setContent`. */
fun Activity.excludeFromAutofill() {
    window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
}

/** Every dialog window is its own window: FLAG_SECURE and no autofill must be set on it too. */
@Composable
private fun secureDialogProperties() =
    DialogProperties(securePolicy = dialogSecurePolicy(LocalScreenCaptureAllowed.current))

/** The only AlertDialog of the app: always FLAG_SECURE, never autofilled. */
@Composable
fun SecureAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            NoAutofillWindow()
            KeepSensitiveClipboard { AppFontScale(confirmButton) }
        },
        modifier = modifier,
        dismissButton = dismissButton?.let { { KeepSensitiveClipboard { AppFontScale(it) } } },
        icon = icon,
        title = title?.let { { KeepSensitiveClipboard { AppFontScale(it) } } },
        text = text?.let { { KeepSensitiveClipboard { AppFontScale(it) } } },
        properties = secureDialogProperties(),
    )
}

/** The date picker dialog of the editor (SPEC 4.4): its own window, so FLAG_SECURE and no autofill too. */
@Composable
fun SecureDatePickerDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    DatePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            NoAutofillWindow()
            KeepSensitiveClipboard { AppFontScale(confirmButton) }
        },
        dismissButton = dismissButton?.let { { KeepSensitiveClipboard { AppFontScale(it) } } },
        properties = secureDialogProperties(),
        content = { KeepSensitiveClipboard { AppFontScale { content() } } },
    )
}

/** The dialog that asks for the time of the reminder (SPEC 4.12): a window like the others. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecureTimePickerDialog(
    title: @Composable () -> Unit,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    TimePickerDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            NoAutofillWindow()
            KeepSensitiveClipboard { AppFontScale(confirmButton) }
        },
        title = { KeepSensitiveClipboard { AppFontScale(title) } },
        dismissButton = { KeepSensitiveClipboard { AppFontScale(dismissButton) } },
        properties = secureDialogProperties(),
        content = { KeepSensitiveClipboard { PickerFontScale { content() } } },
    )
}

/**
 * The only dropdown menu of the app (the ⋮ menus): a popup is its own window, so it gets FLAG_SECURE like the
 * dialogs (SPEC 9.1).
 */
@Composable
fun SecureDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        properties = PopupProperties(
            focusable = true,
            securePolicy = dialogSecurePolicy(LocalScreenCaptureAllowed.current),
        ),
        content = { KeepSensitiveClipboard { AppFontScale { content() } } },
    )
}

/**
 * The only bottom sheet of the app (the day of the calendar): a sheet is a window too, so FLAG_SECURE and no autofill
 * like the dialogs (SPEC 9.1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecureBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        properties = ModalBottomSheetProperties(
            securePolicy = dialogSecurePolicy(LocalScreenCaptureAllowed.current),
        ),
    ) {
        NoAutofillWindow()
        KeepSensitiveClipboard { AppFontScale { content() } }
    }
}

/** Turns autofill off for the window that hosts the calling composable. */
@Composable
private fun NoAutofillWindow() {
    val root = LocalView.current.rootView
    DisposableEffect(root) {
        root.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        onDispose { }
    }
}
