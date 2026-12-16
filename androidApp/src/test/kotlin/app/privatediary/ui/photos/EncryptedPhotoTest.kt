package app.privatediary.ui.photos

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.photo.PhotoImage
import app.privatediary.ui.Themed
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

    private val loader = PhotoLoader { id, _ ->
        when (id) {
            "good" -> PhotoImage.Ready(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))
            "damaged" -> PhotoImage.Damaged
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
