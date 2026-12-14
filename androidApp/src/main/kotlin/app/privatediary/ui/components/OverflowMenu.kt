package app.privatediary.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.security.SecureDropdownMenu
import app.privatediary.ui.UiTags
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons

/** The ⋮ button of a top bar and its menu (docs/design/android-ui.md section 4). Open state survives rotation. */
@Composable
fun OverflowMenu(entries: List<MenuEntry>) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconAction(DiaryIcons.More, stringResource(R.string.action_more), { open = true }, UiTags.TOP_BAR_MORE)
        SecureDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            entries.forEach { e ->
                DropdownMenuItem(
                    text = { Text(e.label, color = if (e.danger) Diary.colors.danger else Diary.colors.text) },
                    onClick = {
                        open = false
                        e.onClick()
                    },
                    modifier = Modifier.testTag(e.tag),
                )
            }
        }
    }
}
