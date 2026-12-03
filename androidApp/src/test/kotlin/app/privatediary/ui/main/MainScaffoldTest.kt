package app.privatediary.ui.main

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.UiTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.3: bottom bar Timeline · Calendar · Search · Stats · Settings; the tabs of later phases say "coming soon". */
@RunWith(AndroidJUnit4::class)
class MainScaffoldTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun laterTabsSayComingSoon() {
        compose.setContent {
            MainScaffold(timeline = { Text("timeline") }, settings = { Text("settings") })
        }
        compose.onNodeWithTag(UiTags.TAB_TIMELINE).assertExists()
        for (tab in listOf(UiTags.TAB_CALENDAR, UiTags.TAB_SEARCH, UiTags.TAB_STATS)) {
            compose.onNodeWithTag(tab).performClick()
            compose.onNodeWithTag(UiTags.COMING_SOON).assertExists()
        }
        compose.onNodeWithTag(UiTags.TAB_SETTINGS).performClick()
        compose.onNodeWithTag(UiTags.COMING_SOON).assertDoesNotExist()
    }
}
