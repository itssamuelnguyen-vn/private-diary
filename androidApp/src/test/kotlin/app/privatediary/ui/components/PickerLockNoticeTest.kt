package app.privatediary.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.FakeDocuments
import app.privatediary.domain.PickerGate
import app.privatediary.security.SessionManager
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 7.3: the notice of a picker left by an auto-lock shows once, on the first screen that asks after the unlock. */
@RunWith(AndroidJUnit4::class)
class PickerLockNoticeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theNoticeShowsOnceThenNeverAgain() {
        val documents = FakeDocuments().apply { create("content://doc/9", "z.pdbak") }
        val gate = PickerGate(SessionManager(), documents, CoroutineScope(Dispatchers.Unconfined))
        gate.onCreated("content://doc/9") // a result nobody waits for: deleted, noticed
        var screen by mutableIntStateOf(0)
        compose.setContent {
            CompositionLocalProvider(LocalAppPickers provides AppPickers(gate) { _, _ -> }) {
                Themed { if (screen == 0) PickerLockNotice() else PickerLockNotice() }
            }
        }
        assertEquals(1, compose.onAllNodesWithTag(UiTags.PICKER_LOCK_NOTICE).fetchSemanticsNodes().size)
        compose.runOnIdle { screen = 1 } // another screen asks: nothing left to say
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag(UiTags.PICKER_LOCK_NOTICE).fetchSemanticsNodes().size)
    }
}
