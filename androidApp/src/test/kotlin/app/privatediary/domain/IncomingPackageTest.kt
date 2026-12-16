package app.privatediary.domain

import app.privatediary.security.SessionManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

/** SPEC 5.4 (phase 3f-2): the address of a package another app handed over waits in RAM, for the next unlock only. */
@OptIn(ExperimentalCoroutinesApi::class)
class IncomingPackageTest {
    private val session = SessionManager()
    private val incoming = IncomingPackage(session)
    private val uri = "content://other.app/1"

    @Test
    fun `it is handed out once`() = runTest {
        assertEquals(false, incoming.waiting.first())
        incoming.offer(uri)
        assertEquals(true, incoming.waiting.first())
        assertEquals(uri, incoming.take())
        assertNull(incoming.take())
        assertEquals(false, incoming.waiting.first())
    }

    @Test
    fun `a newer one takes the place of the one that waits`() {
        incoming.offer(uri)
        incoming.offer("content://other.app/2")
        assertEquals("content://other.app/2", incoming.take())
    }

    @Test
    fun `the lock of an app that comes back too late does not lose it`() {
        incoming.offer(uri)
        session.lock() // AppLock, as the app comes to the front
        incoming.arrived()
        assertEquals(uri, incoming.take())
    }

    @Test
    fun `a lock while it waits for the password drops it`() {
        incoming.offer(uri)
        incoming.arrived()
        session.lock() // the screen went off
        assertNull(incoming.take())
    }

    @Test
    fun `arriving is told once, not without end`() = runTest {
        var told = 0
        val watching = launch(UnconfinedTestDispatcher(testScheduler)) {
            incoming.waiting.collect { waiting ->
                check(++told < 10) { "told again and again" }
                if (waiting) incoming.arrived()
            }
        }
        incoming.offer(uri)
        assertEquals(3, told) // nothing yet, offered, arrived
        watching.cancel()
    }

    @Test
    fun `it is forgotten with the diary`() {
        incoming.offer(uri)
        incoming.forget()
        assertNull(incoming.take())
    }
}
