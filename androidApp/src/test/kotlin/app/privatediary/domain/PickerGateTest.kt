package app.privatediary.domain

import app.privatediary.security.SessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    private val gate = PickerGate(session, documents, CoroutineScope(Dispatchers.Unconfined))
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
    fun `an existing backup chosen to overwrite is never deleted after a lock`() {
        // Review fix-trash-purge-and-picker #1: the save picker returns an existing file when the user confirms
        // "overwrite"; it is still the earlier backup, untouched.
        unlock()
        gate.expect(PickerGate.Kind.CREATE) { received += it }
        session.lock()
        documents.create("content://doc/6", "old.pdbak", byteArrayOf(1, 2, 3))
        gate.onCreated("content://doc/6")
        assertTrue(documents.exists("content://doc/6"), "the user's earlier backup was deleted")
        assertEquals(PickerGate.Notice.ExistingDocumentKept("old.pdbak"), gate.takeNotice())
    }

    @Test
    fun `a document of unknown size is kept`() {
        documents.create("content://doc/7", "f.pdbak")
        documents.sizeUnknown = true
        gate.onCreated("content://doc/7")
        assertTrue(documents.exists("content://doc/7"))
        assertEquals(PickerGate.Notice.ExistingDocumentKept("f.pdbak"), gate.takeNotice())
    }

    @Test
    fun `a second save picker is not opened while one is pending`() {
        // Review #2: one result for two launches would be routed to the wrong one, or a good one deleted.
        unlock()
        assertTrue(gate.expect(PickerGate.Kind.CREATE) { received += it })
        assertFalse(gate.expect(PickerGate.Kind.CREATE) { received += "second:$it" })
        documents.create("content://doc/8", "g.pdbak")
        gate.onCreated("content://doc/8")
        assertEquals(listOf<String?>("content://doc/8"), received)
    }

    @Test
    fun `an open picker launched after the save picker does not take its place`() {
        unlock()
        gate.expect(PickerGate.Kind.CREATE) { received += it }
        gate.expect(PickerGate.Kind.OPEN) {}
        documents.create("content://doc/9", "h.pdbak")
        gate.onCreated("content://doc/9")
        assertEquals(listOf<String?>("content://doc/9"), received, "the save result was dropped")
        assertTrue(documents.exists("content://doc/9"))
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

    @Test
    fun `an open picker answered in the same session may be used`() {
        unlock()
        gate.expect(PickerGate.Kind.OPEN) {}
        assertTrue(gate.delivered())
    }

    @Test
    fun `a photo picked across a lock and an unlock is dropped`() {
        // Phase 3a: the picked photos belong to the screen of the earlier session; never added to the new one.
        unlock()
        gate.expect(PickerGate.Kind.OPEN) {}
        session.lock()
        unlock()
        assertFalse(gate.delivered())
    }

    @Test
    fun `a result nobody asked for is not used`() {
        unlock()
        assertFalse(gate.delivered())
    }
}
