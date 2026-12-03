package app.privatediary.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.ui.UiTags

private enum class Tab(val label: Int, val icon: String, val tag: String) {
    Timeline(R.string.tab_timeline, "☰", UiTags.TAB_TIMELINE),
    Calendar(R.string.tab_calendar, "▦", UiTags.TAB_CALENDAR),
    Search(R.string.tab_search, "⌕", UiTags.TAB_SEARCH),
    Stats(R.string.tab_stats, "▥", UiTags.TAB_STATS),
    Settings(R.string.tab_settings, "⚙", UiTags.TAB_SETTINGS),
}

/**
 * Bottom bar of SPEC 4.3: Timeline · Calendar · Search · Stats · Settings. Calendar, Search and Stats come in
 * phase 3 and say "coming soon". Only the selected tab index is saveable (no content).
 */
@Composable
fun MainScaffold(timeline: @Composable () -> Unit, settings: @Composable () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(t.icon) },
                        label = { Text(stringResource(t.label)) },
                        modifier = Modifier.testTag(t.tag),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (Tab.entries[tab]) {
                Tab.Timeline -> timeline()
                Tab.Settings -> settings()
                else -> Text(
                    stringResource(R.string.coming_soon),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.align(Alignment.Center).testTag(UiTags.COMING_SOON),
                )
            }
        }
    }
}

