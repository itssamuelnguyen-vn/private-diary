package app.privatediary.domain

import app.privatediary.security.SessionManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

/**
 * SPEC 7.3 (fix/autolock-during-picker): the app can auto-lock while the user is still in a system picker it opened.
 * A "choose where to save" result that comes back after the lock must never leave the empty document it created:
 * it is deleted at once (no key needed), and a one-time notice, kept in RAM only, tells the user after the unlock.
 */
class PickerGateTest {
    private val session = SessionManager()
    private val documents = FakeDocuments()
    private val gate = PickerGate(session, documents)
    private val received = mutableListOf<String?>()

    private fun unlock() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }

    @Test
    fun `a document created after the lock is deleted and reported once`() {
        unlock()
        gate.expect(PickerGate.Kind.CREATE) { received += it }
        session.lock()
        documents.create("content://doc/1", "PrivateDiary-1.pdbak")
        gate.onCreated("content://doc/1")
        assertFalse(documents.exists("content://doc/1"), "the empty document stayed")
        assertTrue(received.isEmpty(), "the dropped screen got the result")
        val expected = PickerGate.Notice.CreatedDocumentDeleted("PrivateDiary-1.pdbak", deleted = true)
        assertEquals(expected, gate.takeNotice())
        assertNull(gate.takeNotice(), "reported only once")
    }

    @Test
    fun `a document created while unlocked goes to the backup as before`() {
        unlock()
        gate.expect(PickerGate.Kind.CREATE) { received += it }
        documents.create("content://doc/2", "b.pdbak")
        gate.onCreated("content://doc/2")
        assertEquals(listOf<String?>("content://doc/2"), received)
        assertTrue(documents.exists("content://doc/2"))
        assertNull(gate.takeNotice())
    }

    @Test
    fun `a lock and unlock while in the picker still counts as interrupted`() {
        unlock()
        gate.expect(PickerGate.Kind.CREATE) { received += it }
        session.lock()
        unlock()
        documents.create("content://doc/3", "c.pdbak")
        gate.onCreated("content://doc/3")
        assertFalse(documents.exists("content://doc/3"), "a result for the screen of an earlier session was used")
        assertTrue(received.isEmpty())
    }

    @Test
    fun `cancelling in the picker deletes nothing and reports nothing`() {
        unlock()
        gate.expect(PickerGate.Kind.CREATE) { received += it }
        gate.onCreated(null)
        assertEquals(listOf<String?>(null), received)
        assertNull(gate.takeNotice())
    }

    @Test
    fun `a document that cannot be deleted is reported by name`() {
        unlock()
        gate.expect(PickerGate.Kind.CREATE) { received += it }
        session.lock()
        documents.create("content://doc/4", "d.pdbak")
        documents.canDelete = false
        gate.onCreated("content://doc/4")
        assertEquals(PickerGate.Notice.CreatedDocumentDeleted("d.pdbak", deleted = false), gate.takeNotice())
    }

    @Test
    fun `a created document nobody waits for is deleted`() {
        documents.create("content://doc/5", "e.pdbak")
        gate.onCreated("content://doc/5")
        assertFalse(documents.exists("content://doc/5"))
    }

    @Test
    fun `an open picker interrupted by the lock is reported once, and one answered in time is not`() {
        unlock()
        gate.expect(PickerGate.Kind.OPEN) {}
        gate.delivered()
        assertNull(gate.takeNotice())
        gate.expect(PickerGate.Kind.OPEN) {}
        session.lock()
        assertEquals(PickerGate.Notice.PickerCancelled, gate.takeNotice())
        assertNull(gate.takeNotice())
    }
}
