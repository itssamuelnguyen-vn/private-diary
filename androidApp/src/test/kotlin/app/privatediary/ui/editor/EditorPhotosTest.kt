package app.privatediary.ui.editor

import app.privatediary.domain.AddPhotos
import app.privatediary.ui.FakePhotoActions
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Review phase-3a #7, #10: no database error crashes the editor, each is reported; only one picker opens at a time. */
@OptIn(ExperimentalCoroutinesApi::class)
class EditorPhotosTest {
    private val actions = FakePhotoActions()

    private fun TestScope.photos(ensureEntry: suspend () -> String? = { "e1" }) =
        EditorPhotos(this, actions, StandardTestDispatcher(testScheduler), ensureEntry)

    @Test
    fun `an entry that cannot be created is reported`() = runTest {
        val photos = photos { throw IOException("disk full") }
        photos.add(listOf("content://1"))
        advanceUntilIdle()
        assertIs<AddPhotos.Result.Failed>(photos.report)
        assertFalse(photos.adding)
    }

    @Test
    fun `photos that cannot be listed leave the list as it was`() = runTest {
        actions.fill("e1", 2)
        val photos = photos()
        photos.load("e1")
        actions.listError = IOException("test")
        photos.add(listOf("content://1"))
        advanceUntilIdle()
        assertEquals(2, photos.list.size)
        assertFalse(photos.adding)
        photos.load("e1")
        assertEquals(2, photos.list.size)
    }

    @Test
    fun `a list that cannot be read is said to be, until it can`() = runTest {
        actions.fill("e1", 2)
        val photos = photos()
        assertFalse(photos.listFailed)
        actions.listError = IOException("test")
        photos.load("e1")
        assertTrue(photos.listFailed)
        photos.retryList()
        advanceUntilIdle()
        assertTrue(photos.listFailed)
        actions.listError = null
        photos.retryList()
        advanceUntilIdle()
        assertFalse(photos.listFailed)
        assertEquals(2, photos.list.size)
    }

    @Test
    fun `a photo that cannot be removed stays and the user is told`() = runTest {
        actions.fill("e1", 2)
        val photos = photos()
        photos.load("e1")
        actions.removeError = IOException("test")
        photos.remove(photos.list.first().id)
        advanceUntilIdle()
        assertTrue(photos.removeFailed)
        assertEquals(2, photos.list.size)
        photos.dismissReport()
        assertFalse(photos.removeFailed)
        actions.removeError = null
        photos.remove(photos.list.first().id)
        advanceUntilIdle()
        assertFalse(photos.removeFailed)
        assertEquals(1, photos.list.size)
    }

    @Test
    fun `a double tap opens one picker`() = runTest {
        val photos = photos()
        assertTrue(photos.startPicking())
        assertTrue(photos.picking)
        assertFalse(photos.startPicking(), "a second picker was opened")
        photos.pickerClosed()
        assertTrue(photos.startPicking())
    }
}
