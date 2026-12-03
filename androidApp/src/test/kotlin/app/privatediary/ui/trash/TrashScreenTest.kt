package app.privatediary.ui.trash

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.ui.FakeEntryStore
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import app.privatediary.ui.textOf
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.11: trashed entries with the days left; restore; delete for good after a confirmation. */
@RunWith(AndroidJUnit4::class)
class TrashScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val entries = FakeEntryStore()

    @Test
    fun restoreAndDeleteForever() {
        val (a, b) = runBlocking {
            val a = entries.create(title = "a")
            val b = entries.create(title = "b")
            entries.moveToTrash(a.id)
            entries.moveToTrash(b.id)
            a to b
        }
        entries.now += 3L * 24 * 60 * 60 * 1000
        val vm = TrashViewModel(entries, clock = { entries.now }, io = Dispatchers.Unconfined)
        compose.setContent { TrashScreen(vm, onBack = {}) }
        val rows = compose.onAllNodes(app.privatediary.ui.hasTagPrefix(UiTags.TRASH_ITEM_PREFIX))
        compose.awaitIdleUntil { rows.fetchSemanticsNodes().size == 2 }
        assertTrue(compose.textOf(UiTags.TRASH_DAYS_PREFIX + a.id).contains("27"))

        compose.onNodeWithTag(UiTags.TRASH_RESTORE_PREFIX + a.id).performClick()
        compose.awaitIdleUntil { entries.rows[a.id]?.isDeleted == false }

        compose.onNodeWithTag(UiTags.TRASH_DELETE_PREFIX + b.id).performClick()
        assertFalse(entries.rows[b.id] == null, "asks first")
        compose.onNodeWithTag(UiTags.DIALOG_CONFIRM).performClick()
        compose.awaitIdleUntil { entries.rows[b.id] == null }
        assertNull(entries.rows[b.id])
        assertEquals(false, entries.rows[a.id]?.isDeleted)
    }
}
