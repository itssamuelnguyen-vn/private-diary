package app.privatediary.ui.settings

import android.database.SQLException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.data.DisplaySettingsStore
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.components.SettingsSwitch
import app.privatediary.ui.theme.DiaryIcons
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Writing (SPEC 4.15): templates; moods and "on this day" shown or not. Turning moods off deletes none. */
@Composable
internal fun WritingRows(store: DisplaySettingsStore, onTemplates: () -> Unit) {
    val settings by store.current.collectAsState()
    val scope = rememberCoroutineScope()
    SettingsItem(
        DiaryIcons.TaskList,
        stringResource(R.string.templates_title),
        UiTags.SETTINGS_TEMPLATES,
        onTemplates,
        supporting = stringResource(R.string.settings_templates_supporting),
    )
    SettingsSwitch(
        DiaryIcons.Theme,
        stringResource(R.string.settings_mood),
        UiTags.SETTINGS_MOOD,
        settings.moodEnabled,
        enabled = true,
    ) { scope.launchSetting { store.setMoodEnabled(!settings.moodEnabled) } }
    SettingsSwitch(
        DiaryIcons.Book,
        stringResource(R.string.on_this_day),
        UiTags.SETTINGS_ON_THIS_DAY,
        settings.onThisDayEnabled,
        enabled = true,
    ) { scope.launchSetting { store.setOnThisDayEnabled(!settings.onThisDayEnabled) } }
}

/** Stores a setting; one that could not be stored keeps its old value, which the row still shows. */
internal fun CoroutineScope.launchSetting(store: suspend () -> Unit) {
    launch {
        try {
            store()
        } catch (expected: SessionLockedException) {
            // Locked meanwhile: this screen is being removed.
        } catch (expected: SQLException) {
            // Not stored, so not applied either.
        } catch (expected: IOException) {
            // The same for a setting outside the database.
        }
    }
}
