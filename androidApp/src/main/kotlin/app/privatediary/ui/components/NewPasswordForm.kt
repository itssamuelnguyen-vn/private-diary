package app.privatediary.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import app.privatediary.ui.theme.Diary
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
        StrengthBar(if (evaluation.longEnough) evaluation.score else 0)
        Text(
            stringResource(strengthLabel(evaluation)),
            style = MaterialTheme.typography.bodyMedium,
            color = if (evaluation.acceptable) Diary.colors.text else Diary.colors.muted,
        )
        PasswordField(repeat, stringResource(R.string.password_repeat), UiTags.PASSWORD_CONFIRM, enabled = enabled)
        if (repeat.text.isNotEmpty() && !matches) {
            Text(stringResource(R.string.password_mismatch), color = Diary.colors.danger)
        }
        NoticeBox(stringResource(R.string.password_tip), NoticeKind.NOTE)
    }
    return evaluation.acceptable && matches
}

/** Four bars (docs/design/android-ui.md section 5.2): zxcvbn score 1–4 lights that many in `good`. */
@Composable
private fun StrengthBar(score: Int) {
    Row(
        Modifier.fillMaxWidth().testTag(UiTags.STRENGTH).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(score.toFloat(), 0f..PasswordPolicy.MAX_SCORE.toFloat())
        },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(PasswordPolicy.MAX_SCORE) { i ->
            Box(
                Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (i < score) Diary.colors.good else Diary.colors.track),
            )
        }
    }
}

private fun strengthLabel(e: PasswordPolicy.Evaluation): Int = when {
    e.length == 0 -> R.string.strength_empty
    !e.longEnough -> R.string.strength_too_short
    !e.strongEnough -> R.string.strength_weak
    e.score < PasswordPolicy.MAX_SCORE -> R.string.strength_ok
    else -> R.string.strength_strong
}
