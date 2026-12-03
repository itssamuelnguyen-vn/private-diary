package app.privatediary.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.data.EntryStore
import app.privatediary.data.TimelineFilter
import app.privatediary.hasTestTagPrefix
import app.privatediary.openSettings
import app.privatediary.security.SessionManager
import app.privatediary.waitForTag
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 2b on the phone with the real SQLCipher database (SPEC 4.3, 4.4, 6.6, 11.1 phase 2): write, lock, unlock,
 * the entry is still there; the autosave runs when the app goes to the background.
 */
@RunWith(AndroidJUnit4::class)
class DiaryFlowInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        TestApp.reset()
        TestApp.context.deleteDatabase(app.privatediary.data.DatabaseHolder.FILE_NAME)
    }

    @After
    fun tearDown() {
        scenario?.close()
        TestApp.reset()
        TestApp.get<SessionManager>().awaitCleanup(5_000)
        TestApp.context.deleteDatabase(app.privatediary.data.DatabaseHolder.FILE_NAME)
    }

    private fun unlock(password: String) {
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).performTextReplacement(password)
        compose.onNodeWithTag(UiTags.LOCK_SUBMIT).performClick()
        compose.waitForTag(UiTags.TIMELINE_FAB, timeoutMs = 30_000)
    }

    private fun cards() = compose.onAllNodes(hasTestTagPrefix(UiTags.ENTRY_CARD_PREFIX)).fetchSemanticsNodes().size

    @Test
    fun writeLockUnlockAndTheEntryIsStillThere() {
        val installed = TestApp.installKeyfile()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        unlock(installed.password)
        compose.onNodeWithTag(UiTags.TIMELINE_FAB).performClick()
        compose.waitForTag(UiTags.EDITOR_BODY)
        compose.onNodeWithTag(UiTags.EDITOR_TITLE).performTextInput("Ngày thử")
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInput("Viết xong rồi khoá app")
        compose.onNodeWithTag(UiTags.EDITOR_BACK).performClick()
        compose.waitUntil(10_000) { cards() == 1 }

        compose.openSettings()
        compose.onNodeWithTag(UiTags.HOME_LOCK).performClick()
        assertTrue(TestApp.get<SessionManager>().awaitCleanup(5_000))
        unlock(installed.password)
        compose.waitUntil(10_000) { cards() == 1 }
        compose.onAllNodes(hasTestTagPrefix(UiTags.ENTRY_CARD_PREFIX))[0].performClick()
        compose.waitForTag(UiTags.VIEW_SCREEN)
        assertEquals(1, compose.onAllNodesWithTag(UiTags.VIEW_EDIT).fetchSemanticsNodes().size)
    }

    @Test
    fun goingToTheBackgroundSavesTheTextWithoutLeavingTheEditor() {
        val installed = TestApp.installKeyfile()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        unlock(installed.password)
        compose.onNodeWithTag(UiTags.TIMELINE_FAB).performClick()
        compose.waitForTag(UiTags.EDITOR_BODY)
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInput("Chưa bấm Xong")
        TestApp.shell("input keyevent KEYCODE_HOME") // ON_STOP flushes the autosave (SPEC 4.4)
        val store = TestApp.get<EntryStore>()
        assertTrue(
            TestApp.waitUntil(5_000) {
                runBlocking {
                    val page = store.timeline(TimelineFilter())
                    val loaded = page.load(
                        androidx.paging.PagingSource.LoadParams.Refresh(null, 10, false),
                    ) as? androidx.paging.PagingSource.LoadResult.Page
                    loaded?.data?.any { it.preview == "Chưa bấm Xong" } == true
                }
            },
            "the text typed before going to the background was not saved",
        )
    }
}
