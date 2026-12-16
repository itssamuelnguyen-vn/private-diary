package app.privatediary.ui.photos

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.photo.PhotoImage
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import kotlin.test.assertEquals
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Review phase-3a #1, #8: a damaged photo says so, unlike one still loading; a tile never shows another photo. */
@RunWith(AndroidJUnit4::class)
class EncryptedPhotoTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var tries = 0

    private fun bitmap() = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)

    /** How many times TalkBack would say [words]: as a text or a description, unless hidden from it. */
    private fun spoken(words: String) = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        .sumOf { count(it, words) }

    private fun count(node: SemanticsNode, words: String): Int {
        val config = node.config
        val said = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val own = if (SemanticsProperties.HideFromAccessibility in config) 0 else said.count { words in it }
        return own + node.children.sumOf { count(it, words) }
    }

    private val loader = PhotoLoader { id, _ ->
        when (id) {
            "good" -> PhotoImage.Ready(bitmap())
            "damaged" -> PhotoImage.Damaged
            "busy" -> if (++tries < 2) PhotoImage.NotLoaded else PhotoImage.Ready(bitmap())
            else -> awaitCancellation()
        }
    }

    private var id by mutableStateOf("good")

    private fun show(size: Int) = compose.setContent {
        Themed { EncryptedPhoto(id, 256, loader, "Ảnh 1", Modifier.size(size.dp).testTag("tile")) }
    }

    @Test
    fun `a tile that moves on to another photo never shows the one before`() {
        show(size = 200)
        compose.onNodeWithContentDescription("Ảnh 1").assertIsDisplayed()
        compose.runOnIdle { id = "still loading" }
        compose.onNodeWithContentDescription("Ảnh 1").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `a damaged photo says so in words and to TalkBack`() {
        id = "damaged"
        show(size = 200)
        compose.onNodeWithText("Không mở được ảnh này", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("tile").assertContentDescriptionContains("Ảnh 1", substring = true)
        compose.onNodeWithTag("tile").assertContentDescriptionContains("Không mở được ảnh này", substring = true)
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `TalkBack hears once that a photo is damaged or not loaded`() {
        id = "damaged"
        show(size = 300)
        assertEquals(1, spoken("Không mở được ảnh này"))
        compose.runOnIdle { id = "busy" }
        assertEquals(1, spoken("Chưa tải được ảnh"))
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `a photo that failed to load offers to try again and is not called damaged`() {
        id = "busy"
        show(size = 200)
        compose.onNodeWithText("Chưa tải được ảnh", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Không mở được ảnh này", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Thử lại").performClick()
        compose.onNodeWithText("Chưa tải được ảnh", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Ảnh 1").assertIsDisplayed()
        assertEquals(2, tries)
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `a damaged photo offers no retry`() {
        id = "damaged"
        show(size = 200)
        compose.onNodeWithTag(UiTags.PHOTO_RETRY, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `a small tile that failed to load has a retry button with its words for TalkBack`() {
        id = "busy"
        show(size = 56)
        compose.onNodeWithTag("tile").assertContentDescriptionContains("Chưa tải được ảnh", substring = true)
        compose.onNodeWithContentDescription("Thử lại").performClick()
        compose.onNodeWithContentDescription("Ảnh 1").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `a small damaged tile shows the icon and keeps the words for TalkBack`() {
        id = "damaged"
        show(size = 56)
        compose.onNodeWithText("Không mở được ảnh này", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("tile").assertContentDescriptionContains("Không mở được ảnh này", substring = true)
    }

    @Test
    @Config(qualifiers = "+vi")
    fun `a photo still loading is not called damaged`() {
        id = "still loading"
        show(size = 200)
        compose.onNodeWithText("Không mở được ảnh này", useUnmergedTree = true).assertDoesNotExist()
    }
}
