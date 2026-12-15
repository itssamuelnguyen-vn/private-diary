package app.privatediary.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons

/** An upper-case group label of a settings list (docs/design/android-ui.md section 5.9). */
@Composable
fun SettingsGroup(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            label.uppercase(),
            style = Diary.styles.groupLabel,
            color = Diary.colors.muted,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
        )
        content()
    }
}

/** A settings row: icon, title, optional second line, chevron (it opens something). At least 56 dp tall. */
@Composable
fun SettingsItem(
    icon: ImageVector,
    title: String,
    tag: String,
    onClick: () -> Unit,
    supporting: String? = null,
    enabled: Boolean = true,
    supportingTag: String? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = supporting?.let {
            { Text(it, color = Diary.colors.muted, modifier = supportingTag?.let { Modifier.testTag(it) } ?: Modifier) }
        },
        leadingContent = { Icon(icon, contentDescription = null, tint = Diary.colors.muted) },
        trailingContent = { Icon(DiaryIcons.ChevronRight, contentDescription = null, tint = Diary.colors.muted) },
        colors = ListItemDefaults.colors(containerColor = Diary.colors.bg),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, onClick = onClick)
            .testTag(tag),
    )
}

/** A settings row with a switch; the whole row toggles and TalkBack reads it as one switch. */
@Composable
fun SettingsSwitch(
    icon: ImageVector,
    title: String,
    tag: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { Icon(icon, contentDescription = null, tint = Diary.colors.muted) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Diary.colors.bg),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { onChange() })
            .testTag(tag),
    )
}

/** One choice of a single-choice dialog (theme, language): the whole row is the radio button. */
@Composable
fun ChoiceRow(label: String, selected: Boolean, tag: String, onSelect: () -> Unit) {
    ListItem(
        headlineContent = { Text(label, style = MaterialTheme.typography.bodyLarge) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .testTag(tag),
    )
}
