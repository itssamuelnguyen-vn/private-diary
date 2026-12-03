@file:Suppress("ForbiddenImport") // The one place allowed to use the raw dialog APIs (config/detekt/detekt.yml).

package app.privatediary.security

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

/**
 * Window protection (SPEC 9.1, T2, your requirement 5). Call first in `onCreate`, BEFORE `super.onCreate` and
 * `setContent`: no frame is ever drawn without FLAG_SECURE, and the recents thumbnail is blank.
 */
fun Activity.secureWindow() {
    window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
}

/** SPEC 9.1 (T3): no autofill anywhere in the window, password fields included. Call before `setContent`. */
fun Activity.excludeFromAutofill() {
    window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
}

/** Every dialog window is its own window: FLAG_SECURE and no autofill must be set on it too. */
private val secureDialogProperties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)

/** The only AlertDialog of the app: always FLAG_SECURE, never autofilled. */
@Composable
fun SecureAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            NoAutofillWindow()
            confirmButton()
        },
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
        properties = secureDialogProperties,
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
            confirmButton()
        },
        dismissButton = dismissButton,
        properties = secureDialogProperties,
        content = content,
    )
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
