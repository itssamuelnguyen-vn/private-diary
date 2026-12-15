package app.privatediary.ui.onboarding

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.UiTags
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * SPEC 4.1 / 6.2, database without keyfile: the screen explains; the wipe, and the restore from a backup (which wipes
 * the same way first, decision F of the 4b plan), need the word XOÁ (or XÓA) typed first, in any case and in NFC or
 * NFD form.
 */
@RunWith(AndroidJUnit4::class)
class KeyMissingScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var wipes = 0
    private var restores = 0

    private fun show() {
        compose.setContent {
            KeyMissingScreen(busy = false, errorCode = null, onWipe = { wipes++ }, onRestore = { restores++ })
        }
    }

    private fun type(text: String) = compose.onNodeWithTag(UiTags.KEY_MISSING_CONFIRM).performTextReplacement(text)

    private fun wipe() = compose.onNodeWithTag(UiTags.KEY_MISSING_WIPE)

    private fun restore() = compose.onNodeWithTag(UiTags.KEY_MISSING_RESTORE)

    @Test
    @Config(qualifiers = "+vi") // the owner's Vietnamese wording; Robolectric's default locale is English
    fun explainsAndOffersTheRestoreAfterTheWord() {
        show()
        compose.onNodeWithTag(UiTags.KEY_MISSING).assertExists()
        compose.onNodeWithText("Không tìm thấy tệp khoá. Nhật ký cũ không thể mở được.", substring = true)
            .assertExists()
        restore().assertIsNotEnabled()
        type("XO\u00C1")
        restore().assertIsEnabled()
        restore().performClick()
        assertEquals(1, restores)
        assertEquals(0, wipes, "the screen's caller wipes, then sets up and restores")
    }

    @Test
    fun theWipeIsDisabledUntilTheWordIsTyped() {
        show()
        wipe().assertIsNotEnabled()
        for (wrong in listOf("XOA", "XO\u00C0", "X\u00D3", "XO\u00C1!")) {
            type(wrong)
            wipe().assertIsNotEnabled()
        }
        wipe().performClick()
        assertEquals(0, wipes, "a disabled button deletes nothing")
    }

    @Test
    fun eachSpellingAndFormEnablesTheWipe() {
        show()
        for (typed in listOf("XO\u00C1", "x\u00F3a", "XOA\u0301", "xo\u0301a")) {
            type("")
            wipe().assertIsNotEnabled()
            type(typed)
            wipe().assertIsEnabled()
        }
        wipe().performClick()
        assertEquals(1, wipes)
    }

    @Test
    fun busyDisablesTheWipe() {
        compose.setContent { KeyMissingScreen(busy = true, errorCode = null, onWipe = { wipes++ }, onRestore = {}) }
        type("XO\u00C1")
        wipe().assertIsNotEnabled()
        restore().assertIsNotEnabled()
    }

    @Test
    fun anErrorIsShownAsACode() {
        compose.setContent { KeyMissingScreen(busy = false, errorCode = "E-IO", onWipe = {}, onRestore = {}) }
        compose.onNodeWithTag(UiTags.KEY_MISSING_ERROR).assertExists()
    }
}
