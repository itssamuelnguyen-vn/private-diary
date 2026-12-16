package app.privatediary.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.Reauthenticated
import app.privatediary.domain.WipeDiary
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.Screen
import app.privatediary.ui.theme.Diary

/** "Delete all data" (SPEC 4.15): what goes and what stays, the password, then one last question. */
@Composable
fun DeleteAllScreen(vm: ReauthViewModel, onDelete: (Reauthenticated) -> Unit, onBack: () -> Unit) {
    // Not across a recreation: the password is then asked again.
    var proof by remember { mutableStateOf<Reauthenticated?>(null) }
    Screen(stringResource(R.string.delete_all_title), onBack = onBack) {
        NoticeBox(stringResource(R.string.delete_all_warning), NoticeKind.WARNING)
        Text(stringResource(R.string.delete_all_what))
        Text(stringResource(R.string.delete_all_backups_stay))
        PasswordCheck(vm, stringResource(R.string.delete_all_continue), danger = true) { proof = it }
    }
    proof?.let { checked ->
        SecureAlertDialog(
            onDismissRequest = { proof = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        proof = null
                        onDelete(checked)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Diary.colors.danger),
                    modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
                ) { Text(stringResource(R.string.delete_all_confirm)) }
            },
            dismissButton = { TextButton({ proof = null }) { Text(stringResource(R.string.action_cancel)) } },
            title = { Text(stringResource(R.string.delete_all_ask_title)) },
            text = { Text(stringResource(R.string.delete_all_ask)) },
        )
    }
}

/** While everything is being deleted, also when the app goes on with it at its next start (SPEC 4.1). */
@Composable
fun WipingScreen(state: WipeDiary.State, onRetry: () -> Unit) {
    BackHandler { /* There is nothing left to go back to. */ }
    Screen(stringResource(R.string.wiping_title), tag = UiTags.WIPING) {
        Text(stringResource(R.string.wiping_body))
        if (state is WipeDiary.State.Unfinished) {
            ErrorText(stringResource(R.string.wiping_failed, state.code), UiTags.WIPING_ERROR)
            Button(onRetry, Modifier.fillMaxWidth().testTag(UiTags.WIPING_RETRY)) {
                Text(stringResource(R.string.wiping_retry))
            }
        } else {
            CircularProgressIndicator()
        }
    }
}
