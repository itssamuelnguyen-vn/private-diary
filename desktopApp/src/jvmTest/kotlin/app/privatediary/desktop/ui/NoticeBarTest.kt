package app.privatediary.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/**
 * The notice strip of docs/design/desktop-ui.md section 8: a small error closes itself after 6 s (paused while the
 * pointer is on it), an unexpected error stays until closed, and the close button always closes it.
 */
@OptIn(ExperimentalTestApi::class)
class NoticeBarTest {
    @get:Rule
    val rule = createComposeRule()

    private var shown by mutableStateOf(true)
    private var closes = 0

    private fun show(autoHide: Boolean) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            AppTheme(dark = false) {
                if (shown) {
                    NoticeBar("Ảnh quá lớn", TEXT, CLOSE, onClose = {
                        closes++
                        shown = false
                    }, autoHide = autoHide)
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    private fun advance(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    @Test
    fun `a small notice closes itself after 6 seconds`() {
        show(autoHide = true)
        advance(AUTO_HIDE_MS - 500)
        rule.onNodeWithTag(TEXT).assertIsDisplayed()
        advance(1_000)
        assertEquals(1, closes)
        rule.onNodeWithTag(TEXT).assertDoesNotExist()
    }

    @Test
    fun `the count pauses while the pointer is on the strip`() {
        show(autoHide = true)
        advance(2_000)
        rule.onNodeWithTag(TEXT).performMouseInput { moveTo(center) }
        advance(10_000)
        assertEquals(0, closes)
        rule.onNodeWithTag(TEXT).assertIsDisplayed()
        rule.onNodeWithTag(TEXT).performMouseInput { moveTo(androidx.compose.ui.geometry.Offset(-500f, -500f)) }
        advance(AUTO_HIDE_MS)
        assertEquals(1, closes)
    }

    @Test
    fun `an unexpected error stays until closed`() {
        show(autoHide = false)
        advance(60_000)
        rule.onNodeWithTag(TEXT).assertIsDisplayed()
        rule.onNodeWithTag(CLOSE).performClick()
        rule.waitForIdle()
        assertEquals(1, closes)
    }

    private companion object {
        const val TEXT = "notice_text"
        const val CLOSE = "notice_close"
    }
}
