package app.privatediary.ui.editor

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.EntryDraft
import app.privatediary.data.EntryStore
import app.privatediary.data.KnownEntry
import app.privatediary.data.SaveResult
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.newEntry
import app.privatediary.data.saveDraft
import app.privatediary.ui.FakeEntryStore
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 4.4 (review phase-3d #4): half an emoji, as a careless app puts it on the clipboard, is not text SQLite can
 * keep. What comes back is another text, which must not look like someone else's change.
 */
@RunWith(AndroidJUnit4::class)
class BrokenEmojiTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).allowMainThreadQueries().build()

    /** The app's own saving over a real database. */
    private val store = object : EntryStore by FakeEntryStore() {
        override suspend fun save(draft: EntryDraft, known: KnownEntry?): SaveResult =
            db.saveDraft(draft, known, now = 1) { newEntry(it.id, it.entryDate, 1, it.title, it.body) }
    }

    @After
    fun close() = db.close()

    @Test
    fun `half an emoji does not make a new entry at every save`() = runBlocking {
        val half = 0xD83D.toChar()
        val saver = EntryAutosave(
            EntryTarget("e", exists = false), store, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined,
            Recovery({ "Bản khôi phục: $it" }) {}, onCreated = {},
        )
        for (more in listOf("", "một", "một hai")) {
            val text = "ab" + half + more
            saver.edit(EditorSnapshot("t" + half, text, LocalDate.of(2026, 12, 1), null, false))
            saver.flush()
        }
        assertEquals(1, db.backupDao().entryCount())
        assertEquals("ab" + 0xFFFD.toChar() + "một hai", db.entryDao().get("e")?.body)
    }
}
