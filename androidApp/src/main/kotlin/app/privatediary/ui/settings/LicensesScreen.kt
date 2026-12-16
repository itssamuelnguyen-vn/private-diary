package app.privatediary.ui.settings

import androidx.annotation.RawRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.Screen
import app.privatediary.ui.theme.Diary

/** SPEC 4.15 "About": what the app is made of; a tap shows the licence. */
@Composable
fun LicensesScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Screen(stringResource(R.string.licenses_title), onBack = onBack) {
        Text(stringResource(R.string.licenses_body))
        OPEN_SOURCE.forEach { item ->
            Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { open = item.name.takeUnless { it == open } }
                    .padding(vertical = 8.dp)
                    .testTag(UiTags.LICENSE_PREFIX + item.name),
            ) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                Text(item.license, style = MaterialTheme.typography.bodyMedium, color = Diary.colors.muted)
            }
            if (open == item.name) LicenseText(item.text)
        }
    }
}

@Composable
private fun LicenseText(@RawRes id: Int) {
    val resources = LocalResources.current
    val text = remember(id) { resources.openRawResource(id).use { it.readBytes().decodeToString() } }
    SelectionContainer {
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(UiTags.LICENSE_TEXT))
    }
}
