package app.privatediary.ui.photos

import android.database.sqlite.SQLiteException
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.FakePhotoActions
import app.privatediary.ui.NoPhotoLoader
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.textOf
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.5 (phase 3a): the viewer opens at the photo tapped; the lock notice is shown once after an unlock. */
@RunWith(AndroidJUnit4::class)
class PhotoViewerScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the viewer opens at the photo tapped`() {
        val photos = FakePhotoActions().apply { fill("e1", 3) }
        val vm = PhotoViewerViewModel("e1", photos)
        compose.setContent { Themed { PhotoViewerScreen(vm, startIndex = 1, NoPhotoLoader, onBack = {}) } }
        compose.awaitIdleUntil { vm.list != null }
        compose.onNodeWithTag(UiTags.VIEWER_PAGE_PREFIX + 1).assertExists()
        assertEquals("2/3", compose.textOf(UiTags.VIEWER_COUNTER))
    }

    @Test
    fun `a database error leaves the viewer empty instead of crashing`() {
        val photos = FakePhotoActions().apply { listError = SQLiteException("test") }
        val vm = PhotoViewerViewModel("e1", photos)
        compose.setContent { Themed { PhotoViewerScreen(vm, startIndex = 0, NoPhotoLoader, onBack = {}) } }
        compose.awaitIdleUntil { vm.list != null }
        assertEquals(emptyList(), vm.list)
    }

    @Test
    fun `the photos-stopped notice is shown once`() {
        var pending = true
        val take = { pending.also { pending = false } }
        compose.setContent { Themed { PhotosStoppedNotice(take) } }
        compose.onNodeWithTag(UiTags.PHOTOS_STOPPED).assertExists()
        assertFalse(pending, "the notice was not consumed")
    }
}
