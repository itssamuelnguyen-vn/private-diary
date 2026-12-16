package app.privatediary.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.data.DisplaySettings
import app.privatediary.data.DisplaySettingsStore
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ChoiceRow
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.theme.DiaryIcons
import java.time.DayOfWeek
import kotlin.math.roundToInt

private const val PERCENT = 100

/** The size of the app's texts, on top of the phone's own (SPEC 4.15). */
@Composable
internal fun FontSizeRow(store: DisplaySettingsStore) {
    val settings by store.current.collectAsState()
    Choice(
        DiaryIcons.Heading,
        stringResource(R.string.settings_font_size),
        UiTags.SETTINGS_FONT_SIZE,
        DisplaySettings.FONT_SCALES,
        settings.fontScale,
        { stringResource(R.string.settings_font_percent, (it * PERCENT).roundToInt()) },
    ) { store.setFontScale(it) }
}

/** The first day of the week, for the calendar and the weeks of the mood chart (SPEC 4.6, 4.9, 4.15). */
@Composable
internal fun WeekStartRow(store: DisplaySettingsStore) {
    val settings by store.current.collectAsState()
    Choice(
        DiaryIcons.Calendar,
        stringResource(R.string.settings_week_start),
        UiTags.SETTINGS_WEEK_START,
        DisplaySettings.WEEK_STARTS,
        settings.weekStart,
        { stringResource(weekday(it)) },
    ) { store.setWeekStart(it) }
}

private fun weekday(day: DayOfWeek): Int = when (day) {
    DayOfWeek.SATURDAY -> R.string.weekday_saturday
    DayOfWeek.SUNDAY -> R.string.weekday_sunday
    else -> R.string.weekday_monday
}

/** A row with the current choice, which opens a dialog with all of them. */
@Composable
private fun <T : Any> Choice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    tag: String,
    all: List<T>,
    chosen: T,
    label: @Composable (T) -> String,
    onChoose: suspend (T) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingsItem(icon, title, tag, { choosing = true }, supporting = label(chosen))
    if (choosing) {
        ChoiceDialog(title, onDismiss = { choosing = false }) {
            all.forEachIndexed { i, value ->
                ChoiceRow(label(value), value == chosen, tag + "_" + i) {
                    scope.launchSetting { onChoose(value) }
                    choosing = false
                }
            }
        }
    }
}
