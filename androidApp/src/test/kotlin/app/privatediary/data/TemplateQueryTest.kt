package app.privatediary.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.TemplateEntity
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 3.2, 4.15 on a real SQLite (Room on Robolectric): the order of the templates. */
@RunWith(AndroidJUnit4::class)
class TemplateQueryTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        DiaryDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After
    fun close() = db.close()

    private fun order() = runBlocking { db.templateDao().all().map { it.id } }

    @Test
    fun `a new template comes last, and moves one place at a time`() = runBlocking {
        for (id in listOf("c", "a", "b")) db.addTemplate(id, id, "")
        assertEquals(listOf("c", "a", "b"), order())
        db.moveTemplate("b", up = true)
        assertEquals(listOf("c", "b", "a"), order())
        db.moveTemplate("c", up = false)
        assertEquals(listOf("b", "c", "a"), order())
        db.moveTemplate("b", up = true) // already first
        db.moveTemplate("a", up = false) // already last
        db.moveTemplate("gone", up = true)
        assertEquals(listOf("b", "c", "a"), order())
        db.templateDao().delete("b")
        db.addTemplate("d", "", "")
        assertEquals(listOf("c", "a", "d"), order())
    }

    @Test
    fun `created again under the same id, it is the same template in the same place`() = runBlocking {
        db.addTemplate("a", "một", "")
        db.addTemplate("b", "", "")
        db.addTemplate("a", "một hai", "ba")
        val expected = listOf(TemplateEntity("a", "một hai", "ba", 0), TemplateEntity("b", "", "", 1))
        assertEquals(expected, db.templateDao().all())
    }

    @Test
    fun `templates from a backup that share a position can still be moved`() = runBlocking {
        for (id in listOf("a", "b", "c")) db.templateDao().insert(TemplateEntity(id, id, "", 0))
        db.moveTemplate("c", up = true)
        assertEquals(listOf("a", "c", "b"), order())
    }
}
