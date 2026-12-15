package app.privatediary.ui.onboarding

import app.privatediary.ui.theme.Diary
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.NoticeBox
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.R
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.errorCodeOf
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.Screen
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * SPEC 4.1 / 6.2, database without keyfile. Explains that the old diary cannot be opened. Deleting it needs the word
 * XOÁ (or XÓA) typed first; nothing is deleted otherwise, and nothing ever by itself. "Khôi phục từ backup" (decision
 * F of the 4b plan) deletes it the same way, after the same word, then goes on to a new setup and the restore.
 */
@Composable
fun KeyMissingScreen(busy: Boolean, errorCode: String?, onWipe: () -> Unit, onRestore: () -> Unit) {
    val typed = remember { TextFieldState() }
    Screen(stringResource(R.string.key_missing_title), tag = UiTags.KEY_MISSING) {
        Text(stringResource(R.string.key_missing_body), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.key_missing_detail))
        NoticeBox(stringResource(R.string.key_missing_wipe_warning), NoticeKind.WARNING)
        OutlinedTextField(
            state = typed,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.KEY_MISSING_CONFIRM),
            label = { Text(stringResource(R.string.key_missing_confirm_label)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
            ),
        )
        errorCode?.let { ErrorText(stringResource(R.string.key_missing_failed, it), UiTags.KEY_MISSING_ERROR) }
        val confirmed = !busy && StartupCheck.isWipeConfirmation(typed.text.toString())
        Button(
            onClick = onWipe,
            enabled = confirmed,
            colors = ButtonDefaults.buttonColors(
                containerColor = Diary.colors.danger,
                contentColor = Diary.colors.onDanger,
            ),
            modifier = Modifier.fillMaxWidth().testTag(UiTags.KEY_MISSING_WIPE),
        ) { Text(stringResource(R.string.key_missing_wipe)) }
        Text(stringResource(R.string.key_missing_restore_hint), color = Diary.colors.muted)
        OutlinedButton(
            onClick = onRestore,
            enabled = confirmed,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.KEY_MISSING_RESTORE),
        ) { Text(stringResource(R.string.key_missing_restore)) }
    }
}

/** Runs the wipe off the main thread; a failure becomes an error code on screen, never a crash. */
class KeyMissingViewModel(
    private val startup: StartupCheck,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var errorCode by mutableStateOf<String?>(null)
        private set

    fun wipe(onDone: () -> Unit) {
        if (busy) return
        busy = true
        errorCode = null
        viewModelScope.launch {
            val ok = try {
                withContext(io) { startup.wipeOrphanedData() }
                true
            } catch (expected: IOException) {
                errorCode = errorCodeOf(expected)
                false
            } catch (expected: IllegalStateException) {
                errorCode = errorCodeOf(expected)
                false
            } finally {
                busy = false
            }
            if (ok) onDone()
        }
    }
}
