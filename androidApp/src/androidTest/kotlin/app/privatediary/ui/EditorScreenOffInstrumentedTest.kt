package app.privatediary.ui

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.paging.PagingSource
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.MainActivity
import app.privatediary.TestApp
import app.privatediary.data.DatabaseHolder
import app.privatediary.data.EntryStore
import app.privatediary.data.TimelineFilter
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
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
 * SPEC 4.4, 6.6: the screen goes off while the user is typing; nothing typed is lost (a data loss from phase 2b until
 * 2026-12-16). Like ScreenOffInstrumentedTest it really turns the screen off: run it alone, last.
 */
@RunWith(AndroidJUnit4::class)
class EditorScreenOffInstrumentedTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var scenario: ActivityScenario<MainActivity>? = null
    private val session get() = TestApp.get<SessionManager>()

    @Before
    fun setUp() {
        TestApp.wakeUp() // the run before may have left the screen off or the phone locked
        TestApp.reset()
        TestApp.context.deleteDatabase(DatabaseHolder.FILE_NAME)
    }

    @After
    fun tearDown() {
        TestApp.wakeUp()
        scenario?.close()
        TestApp.reset()
        session.awaitCleanup(5_000)
        TestApp.context.deleteDatabase(DatabaseHolder.FILE_NAME)
    }

    @Test
    fun textTypedRightBeforeTheScreenGoesOffIsSaved() {
        val installed = TestApp.installKeyfile()
        val dek = installed.dek.copyOf()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitForTag(UiTags.LOCK_PASSWORD)
        compose.onNodeWithTag(UiTags.LOCK_PASSWORD).performTextReplacement(installed.password)
        compose.onNodeWithTag(UiTags.LOCK_SUBMIT).performClick()
        compose.waitForTag(UiTags.TIMELINE_FAB, timeoutMs = 30_000)
        compose.onNodeWithTag(UiTags.TIMELINE_FAB).performClick()
        compose.waitForTag(UiTags.EDITOR_BODY)
        compose.onNodeWithTag(UiTags.EDITOR_BODY).performTextInput("Đang gõ thì tắt màn hình")
        TestApp.shell("input keyevent KEYCODE_SLEEP")
        assertTrue(TestApp.waitUntil(5_000) { session.state.value == SessionState.Locked }, "not locked on screen off")
        // "Locked" shows before lock() has queued its cleanup; lock() runs on the main thread, so wait for that first.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(session.awaitCleanup(10_000))

        // Read back without the screen: the phone may be on its own lock screen now.
        assertTrue(session.open(dek, session.lockGeneration()))
        val page = runBlocking {
            TestApp.get<EntryStore>().timeline(TimelineFilter()).load(PagingSource.LoadParams.Refresh(null, 10, false))
        } as PagingSource.LoadResult.Page
        assertEquals(listOf("Đang gõ thì tắt màn hình"), page.data.map { it.preview })
        session.lock()
    }
}
