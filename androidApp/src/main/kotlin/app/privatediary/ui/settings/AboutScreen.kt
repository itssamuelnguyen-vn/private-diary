package app.privatediary.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.BuildConfig
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.theme.DiaryIcons

/** SPEC 4.15 "About": the version, in short how the diary is protected, and the open source licences. */
@Composable
fun AboutScreen(onLicenses: () -> Unit, onBack: () -> Unit) {
    Screen(stringResource(R.string.about_title), onBack = onBack) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.FLAVOR),
            modifier = Modifier.testTag(UiTags.ABOUT_VERSION),
        )
        for (text in listOf(R.string.about_encrypted, R.string.about_keys, R.string.about_offline)) {
            Text(stringResource(text))
        }
        SettingsItem(DiaryIcons.Book, stringResource(R.string.licenses_title), UiTags.ABOUT_LICENSES, onLicenses)
    }
}
