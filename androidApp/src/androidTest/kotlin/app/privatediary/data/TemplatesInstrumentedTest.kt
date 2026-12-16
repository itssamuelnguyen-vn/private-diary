package app.privatediary.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.Sodium
import java.time.DayOfWeek
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Phase 3d on the phone (SPEC 4.4, 4.15): templates and display settings in SQLCipher, out of reach when locked. */
@RunWith(AndroidJUnit4::class)
class TemplatesInstrumentedTest {
    private val fileName = "test-" + Uuid7.generate() + ".db"
    private val session = SessionManager()
    private val holder = DatabaseHolder(TestApp.context, session, fileName = fileName)
    private val templates = TemplateRepository(holder)
    private val dek = Sodium.primitives.randomBytes(32)

    @Before
    fun setUp() {
        installDataLayer(session, AutosaveRegistry(), holder)
        session.open(dek.copyOf(), session.lockGeneration())
        holder.createEmpty()
    }

    @After
    fun tearDown() {
        session.lock()
        assertTrue(session.awaitCleanup(5_000), "cleanup did not finish")
        TestApp.context.deleteDatabase(fileName)
    }

    private fun lockAndUnlock() {
        session.lock()
        assertTrue(session.awaitCleanup(5_000), "cleanup did not finish")
        assertTrue(session.open(dek.copyOf(), session.lockGeneration()))
    }

    @Test
    fun templatesAreKeptInOrderAndRefusedWhenLocked() = runBlocking<Unit> {
        val a = templates.create("Sáng", "một")
        val b = templates.create("Tối", "hai")
        templates.move(b.id, up = true)
        templates.save(a.id, "Sáng", "một nữa")
        lockAndUnlock()
        assertEquals(listOf("Tối" to "hai", "Sáng" to "một nữa"), templates.all().map { it.name to it.body })
        templates.delete(b.id)
        assertEquals(listOf(a.id), templates.all().map { it.id })
        session.lock()
        assertFailsWith<SessionLockedException> { templates.all() }
    }

    @Test
    fun displaySettingsAreReadAgainAfterAnUnlock() = runBlocking<Unit> {
        val store = DisplaySettingsStore(SecureSettings(holder))
        store.setFontScale(1.3f)
        store.setWeekStart(DayOfWeek.SATURDAY)
        store.setMoodEnabled(false)
        lockAndUnlock()
        val again = DisplaySettingsStore(SecureSettings(holder)).apply { load() }
        assertEquals(DisplaySettings(1.3f, DayOfWeek.SATURDAY, moodEnabled = false), again.current.value)
    }
}
