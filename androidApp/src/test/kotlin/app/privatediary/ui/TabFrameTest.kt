package app.privatediary.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * SPEC 4.3, docs/design/android-ui.md section 5.3: five tabs, at the bottom of a phone, on the left of a wide screen.
 */
@RunWith(AndroidJUnit4::class)
class TabFrameTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val opened = mutableListOf<MainTab>()

    private fun show(fontScale: Float = 1f) = compose.setContent {
        Themed(fontScale) { TabFrame(MainTab.SEARCH, { opened += it }) { Text("content") } }
    }

    @Test
    @Config(qualifiers = "+vi")
    fun everyTabOpensAndTheCurrentOneDoesNothing() {
        show()
        compose.onNodeWithTag(UiTags.TAB_SEARCH).assertIsSelected()
        compose.onNodeWithTag(UiTags.TAB_SEARCH).assertContentDescriptionEquals("Tìm kiếm")
        compose.onNodeWithTag(UiTags.TAB_STATS).assertIsNotSelected()
        MainTab.entries.forEach { compose.onNodeWithTag(it.tag).performClick() }
        compose.runOnIdle { assertEquals(MainTab.entries - MainTab.SEARCH, opened) }
    }

    @Test
    fun onAPhoneTheTabsAreAtTheBottomAlsoAtTheLargestFont() {
        show(fontScale = 2f)
        val bar = compose.onNodeWithTag(UiTags.TABS).getUnclippedBoundsInRoot()
        assertTrue(bar.width > bar.height)
        MainTab.entries.forEach { assertTrue(compose.isOnScreen(it.tag), "${it.name} off screen") }
        val tops = MainTab.entries.map { compose.onNodeWithTag(it.tag).getUnclippedBoundsInRoot().height }
        assertEquals(1, tops.toSet().size, "a label takes more than one line")
    }

    @Test
    @Config(qualifiers = "+w800dp-h600dp")
    fun onAWideScreenTheTabsAreOnTheLeft() {
        show()
        val rail = compose.onNodeWithTag(UiTags.TABS).getUnclippedBoundsInRoot()
        assertTrue(rail.height > rail.width && rail.left == 0.dp)
    }
}
