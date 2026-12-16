package app.privatediary.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.PickerGate
import app.privatediary.ui.UiTags

/**
 * The system pickers as the Activity provides them (SPEC 7.3, fix/autolock-during-picker): [save] is the
 * Activity-level "choose where to save" launcher, whose result reaches [gate] even after an auto-lock dropped the
 * screen that asked. Null outside MainActivity (JVM screen tests): screens then use their own launchers.
 */
class AppPickers(val gate: PickerGate, val save: (SaveKind, suggestedName: String) -> Unit)

/**
 * Opens a picker of Android for [input]. When there is none (the Files app is turned off) the user is told and
 * [onMissing] runs, as if they had cancelled; the app never ends for it (review phase-3e-2 #9).
 */
internal fun <I> ActivityResultLauncher<I>.openPicker(context: Context, input: I, onMissing: () -> Unit = {}) {
    try {
        launch(input)
    } catch (expected: ActivityNotFoundException) {
        Toast.makeText(context.applicationContext, R.string.picker_missing, Toast.LENGTH_LONG).show()
        onMissing()
    }
}

/** What "choose where to save" creates; Android ties the type of the document to the launcher. */
enum class SaveKind(val mime: String) {
    BACKUP("application/octet-stream"),
    ZIP("application/zip"),
    MARKDOWN("text/markdown"),
}

val LocalAppPickers = staticCompositionLocalOf<AppPickers?> { null }

/** The one-time notice of a picker left by an auto-lock, shown on the first screen that asks after the unlock. */
@Composable
fun PickerLockNotice() {
    val gate = LocalAppPickers.current?.gate ?: return
    val notice = remember(gate) { gate.takeNotice() } ?: return
    val text = when (notice) {
        is PickerGate.Notice.CreatedDocumentDeleted -> {
            val name = notice.name ?: stringResource(R.string.backup_unknown_name)
            if (notice.deleted) {
                stringResource(R.string.picker_lock_deleted, name)
            } else {
                stringResource(R.string.picker_lock_not_deleted, name)
            }
        }
        is PickerGate.Notice.ExistingDocumentKept ->
            stringResource(R.string.picker_lock_kept, notice.name ?: stringResource(R.string.backup_unknown_name))
        PickerGate.Notice.PickerCancelled -> stringResource(R.string.picker_lock_cancelled)
    }
    NoticeBox(text, NoticeKind.WARNING, tag = UiTags.PICKER_LOCK_NOTICE)
}
