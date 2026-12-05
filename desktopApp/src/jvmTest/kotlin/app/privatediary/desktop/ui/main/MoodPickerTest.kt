package app.privatediary.desktop.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Rule

/** The five moon phases of docs/design/desktop-ui.md section 5: choose a level, click it again to clear it. */
class MoodPickerTest {
    @get:Rule
    val rule = createComposeRule()

    private var mood by mutableStateOf<Int?>(null)

    private fun show() = rule.setContent { AppTheme(dark = false) { MoodPicker(mood, { mood = it }) } }

    private fun assertOnlySelected(level: Int?) {
        for (l in MOOD_RANGE) {
            val node = rule.onNodeWithTag(UiTags.mood(l))
            if (l == level) node.assertIsSelected() else node.assertIsNotSelected()
        }
    }

    @Test
    fun `each of the five phases selects its level and only that one`() {
        show()
        assertOnlySelected(null)
        for (level in MOOD_RANGE) {
            rule.onNodeWithTag(UiTags.mood(level)).performClick()
            assertEquals(level, mood)
            assertOnlySelected(level)
        }
    }

    @Test
    fun `clicking the chosen phase again clears the mood`() {
        show()
        rule.onNodeWithTag(UiTags.mood(3)).performClick()
        assertEquals(3, mood)
        rule.onNodeWithTag(UiTags.mood(3)).performClick()
        assertNull(mood)
        assertOnlySelected(null)
    }

    @Test
    fun `every phase is named for screen readers`() {
        show()
        val names = listOf(S.MOOD_1, S.MOOD_2, S.MOOD_3, S.MOOD_4, S.MOOD_5).map { it.text }
        assertEquals(listOf("Rất tệ", "Không vui", "Bình thường", "Vui", "Rất vui"), names)
        for (level in MOOD_RANGE) {
            rule.onNodeWithTag(UiTags.mood(level)).assert(hasContentDescription(names[level - 1]))
        }
    }
}
