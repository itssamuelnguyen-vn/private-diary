package app.privatediary.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.db.DiaryDatabase
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.4 on a real SQLite (Room on Robolectric): an editor's save never overwrites someone else's change. */
@RunWith(AndroidJUnit4::class)
class SaveDraftTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After
    fun close() = db.close()

    private fun draft(body: String, id: String = "a") = EntryDraft(id, "2026-12-01", "t", body, null, false)

    private fun save(draft: EntryDraft, known: KnownEntry?) = runBlocking {
        db.saveDraft(draft, known, now = 5) { newEntry(it.id, it.entryDate, 5, it.title, it.body) }
    }

    private fun row(id: String = "a") = runBlocking { db.entryDao().get(id) }

    @Test
    fun `a new entry is created once, whatever the first save heard`() {
        assertEquals(SaveResult.Saved, save(draft("một"), KnownEntry(null)))
        // That save was cut short: the next one only knows what it tried.
        val unsure = KnownEntry(null, listOf(draft("một")))
        assertEquals(SaveResult.Saved, save(draft("một hai"), unsure))
        assertEquals("một hai", row()?.body)
        assertEquals(2, row()?.version)
        assertEquals(2, row()?.wordCount?.minus(1), "the title counts too")
    }

    @Test
    fun `a change by anything else is reported and left alone`() {
        save(draft("cũ"), KnownEntry(null))
        runBlocking { db.entryDao().setFavorite("a", true, 6) }
        assertEquals("t", assertIs<SaveResult.Changed>(save(draft("mới"), KnownEntry(draft("cũ")))).title)
        assertEquals("cũ", row()?.body)
        assertIs<SaveResult.Changed>(save(draft("mới"), KnownEntry(draft("cũ"), listOf(draft("khác")))))
        assertEquals(SaveResult.Saved, save(draft("mới"), KnownEntry(draft("cũ").copy(isFavorite = true))))
    }

    @Test
    fun `a new version with the same text is nobody's change to lose`() {
        save(draft("cũ"), KnownEntry(null))
        // As adding a photo does.
        db.openHelper.writableDatabase.execSQL("UPDATE entries SET version = version + 1 WHERE id = 'a'")
        assertEquals(SaveResult.Saved, save(draft("mới"), KnownEntry(draft("cũ"))))
        assertEquals("mới", row()?.body)
    }

    @Test
    fun `an entry in the trash or gone counts as changed`() {
        save(draft("cũ"), KnownEntry(null))
        runBlocking { db.trashDao().moveToTrash("a", 7) }
        assertIs<SaveResult.Changed>(save(draft("mới"), KnownEntry(draft("cũ"))))
        assertEquals("cũ", row()?.body)
        assertIs<SaveResult.Changed>(save(draft("mới", id = "gone"), KnownEntry(draft("cũ", id = "gone"))))
        assertNull(row("gone"))
    }

    @Test
    fun `without knowing anything the entry must exist`() {
        assertFailsWith<IllegalStateException> { save(draft("x"), null) }
        save(draft("cũ"), KnownEntry(null))
        assertEquals(SaveResult.Saved, save(draft("mới"), null))
    }
}
