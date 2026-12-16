package app.privatediary.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import app.privatediary.R
import app.privatediary.ui.theme.DiaryIcons

/**
 * The five top-level screens (SPEC 4.3), in the order of the bar. [label] is short enough for one line; TalkBack says
 * [fullLabel].
 */
internal enum class MainTab(
    val route: Any,
    @StringRes val label: Int,
    @StringRes val fullLabel: Int,
    val tag: String,
) {
    DIARY(Home, R.string.timeline_title, R.string.timeline_title, UiTags.TAB_DIARY),
    CALENDAR(Calendar, R.string.calendar_title, R.string.calendar_title, UiTags.TAB_CALENDAR),
    SEARCH(Search, R.string.tab_search, R.string.search_title, UiTags.TAB_SEARCH),
    STATS(Stats, R.string.stats_title, R.string.stats_title, UiTags.TAB_STATS),
    SETTINGS(Settings, R.string.settings_title, R.string.settings_title, UiTags.TAB_SETTINGS),
    ;

    val icon: ImageVector
        get() = when (this) {
            DIARY -> DiaryIcons.Book
            CALENDAR -> DiaryIcons.Calendar
            SEARCH -> DiaryIcons.Search
            STATS -> DiaryIcons.Stats
            SETTINGS -> DiaryIcons.Settings
        }
}
