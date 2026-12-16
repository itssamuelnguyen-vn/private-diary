package app.privatediary.ui.entry

import android.database.sqlite.SQLiteFullException
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.FakePhotoActions
import app.privatediary.ui.FakeTagStore
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.runner.RunWith

/** SPEC 6.6 (review phase-3e-1 #6, #12): a lock empties the entry view and never crashes it. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class EntryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val tags = FakeTagStore()
    private val entries = FakeEntryStore(tags = tags)
    private val photos = FakePhotoActions()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the entry leaves RAM with its screen`() = runTest(dispatcher) {
        val e = entries.create(title = "Họp", body = "nội dung")
        photos.fill(e.id, 2)
        tags.attach(e.id, tags.getOrCreate("nhà").id)
        val vm = EntryViewModel(e.id, entries, tags, photos, io = dispatcher)
        vm.reload()
        advanceUntilIdle()
        assertNotNull(vm.entry)
        ViewModelStore().apply { put("entry", vm) }.clear()
        assertNull(vm.entry)
        assertEquals(emptyList(), vm.tags)
        assertEquals(emptyList(), vm.photos)
    }

    @Test
    fun `a change that cannot be written is told and does not crash`() = runTest(dispatcher) {
        val e = entries.create(title = "Họp", body = "nội dung")
        val vm = EntryViewModel(e.id, entries, tags, photos, io = dispatcher)
        vm.reload()
        advanceUntilIdle()
        entries.beforeWrite = { throw SQLiteFullException("test") }
        vm.toggleFavorite()
        advanceUntilIdle()
        assertTrue(vm.failed)
        assertNotNull(vm.entry)
        entries.beforeWrite = {}
        vm.toggleFavorite()
        advanceUntilIdle()
        assertFalse(vm.failed)
        assertEquals(true, vm.entry?.isFavorite)
    }

    @Test
    fun `a lock while it reads does not crash`() = runTest(dispatcher) {
        val e = entries.create(title = "Họp", body = "nội dung")
        val vm = EntryViewModel(e.id, entries, tags, photos, io = dispatcher)
        tags.beforeQuery = { throw SessionLockedException() }
        vm.reload()
        advanceUntilIdle() // an exception nobody caught fails this test when it ends
    }
}
