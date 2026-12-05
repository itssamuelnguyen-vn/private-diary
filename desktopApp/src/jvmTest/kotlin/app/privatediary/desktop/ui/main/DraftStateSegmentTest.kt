package app.privatediary.desktop.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** The "Nháp | Sẵn sàng gửi" buttons of docs/design/desktop-ui.md section 5 (they replace the old toggle chip). */
class DraftStateSegmentTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(DraftState.DRAFT)
    private val requests = mutableListOf<Boolean>()

    private fun show() = rule.setContent {
        AppTheme(dark = false) {
            StateSegments(state) { ready ->
                requests += ready
                state = if (ready) DraftState.READY else DraftState.DRAFT
            }
        }
    }

    @Test
    fun `the button of the current state is the selected one`() {
        show()
        rule.onNodeWithTag(UiTags.SEGMENT_DRAFT).assertIsSelected()
        rule.onNodeWithTag(UiTags.SEGMENT_READY).assertIsNotSelected()
        state = DraftState.READY
        rule.onNodeWithTag(UiTags.SEGMENT_READY).assertIsSelected()
        rule.onNodeWithTag(UiTags.SEGMENT_DRAFT).assertIsNotSelected()
    }

    @Test
    fun `clicking the other button asks for that state, clicking the current one does nothing`() {
        show()
        rule.onNodeWithTag(UiTags.SEGMENT_DRAFT).performClick()
        assertEquals(emptyList(), requests)
        rule.onNodeWithTag(UiTags.SEGMENT_READY).performClick()
        rule.onNodeWithTag(UiTags.SEGMENT_READY).performClick()
        assertEquals(listOf(true), requests)
        rule.onNodeWithTag(UiTags.SEGMENT_DRAFT).performClick()
        assertEquals(listOf(true, false), requests)
        rule.onNodeWithTag(UiTags.SEGMENT_DRAFT).assertIsSelected()
    }
}
