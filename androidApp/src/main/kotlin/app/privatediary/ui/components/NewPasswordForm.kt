package app.privatediary.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.domain.PasswordPolicy
import app.privatediary.ui.UiTags

/**
 * New password + repeat, with the zxcvbn strength bar (SPEC 4.1 step 2). Returns whether the pair is acceptable:
 * at least 10 characters, score ≥ 3, both fields equal. Comparing the two fields is not a secret comparison
 * (both are what the user just typed), so plain equality is fine.
 */
@Composable
fun newPasswordForm(
    password: TextFieldState,
    repeat: TextFieldState,
    policy: PasswordPolicy,
    enabled: Boolean,
    modifier: Modifier = Modifier,
): Boolean {
    val text = password.text
    val evaluation = remember(text) { policy.evaluate(text) }
    val matches = text.isNotEmpty() && text.toString() == repeat.text.toString()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PasswordField(
            password,
            stringResource(R.string.password_new),
            UiTags.PASSWORD,
            enabled = enabled,
            imeAction = ImeAction.Next,
        )
        LinearProgressIndicator(
            progress = { evaluation.score.toFloat() / PasswordPolicy.MAX_SCORE },
            modifier = Modifier.fillMaxWidth().testTag(UiTags.STRENGTH),
        )
        Text(
            stringResource(strengthLabel(evaluation)),
            style = MaterialTheme.typography.bodySmall,
        )
        PasswordField(repeat, stringResource(R.string.password_repeat), UiTags.PASSWORD_CONFIRM, enabled = enabled)
        if (repeat.text.isNotEmpty() && !matches) {
            Text(stringResource(R.string.password_mismatch), color = MaterialTheme.colorScheme.error)
        }
        Text(stringResource(R.string.password_tip), style = MaterialTheme.typography.bodySmall)
    }
    return evaluation.acceptable && matches
}

private fun strengthLabel(e: PasswordPolicy.Evaluation): Int = when {
    e.length == 0 -> R.string.strength_empty
    !e.longEnough -> R.string.strength_too_short
    !e.strongEnough -> R.string.strength_weak
    e.score < PasswordPolicy.MAX_SCORE -> R.string.strength_ok
    else -> R.string.strength_strong
}
