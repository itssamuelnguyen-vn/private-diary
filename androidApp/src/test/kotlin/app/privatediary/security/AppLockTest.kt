package app.privatediary.security

import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.FakeDocuments
import app.privatediary.domain.PickerGate
import java.time.Duration
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** SPEC 4.15, 6.6, 7.3: the chosen time, never extended, not even for a picker the app opened itself. */
@RunWith(AndroidJUnit4::class)
class AppLockTest {
    private val session = SessionManager()
    private val clock = FakeClock()
    private val timeout = MutableStateFlow(30)
    private val lock = AppLock(session, clock, AutosaveRegistry(), timeout).apply { followSetting() }
    private val picker = PickerGate(session, FakeDocuments(), CoroutineScope(Dispatchers.Unconfined))
    private val owner = OWNER

    private fun unlock() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }

    private fun pass(seconds: Long) {
        clock.elapsedMs += seconds * 1_000
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
    }

    @Test
    fun `at once locks as soon as a picker of the app is in front`() {
        timeout.value = 0
        shadowOf(Looper.getMainLooper()).idle()
        unlock()
        picker.expect(PickerGate.Kind.OPEN) {}
        lock.onStop(owner)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SessionState.Locked, session.state.value)
        assertEquals(PickerGate.Notice.PickerCancelled, picker.takeNotice())
    }

    @Test
    fun `every chosen time locks in the background, exactly then`() {
        for (seconds in listOf(30, 60, 300)) {
            timeout.value = seconds
            shadowOf(Looper.getMainLooper()).idle()
            unlock()
            lock.onStop(owner)
            pass(seconds - 1L)
            assertEquals(SessionState.Unlocked, session.state.value, "$seconds s: too early")
            pass(1)
            assertEquals(SessionState.Locked, session.state.value, "$seconds s: not locked")
            lock.onStart(owner)
        }
    }

    @Test
    fun `back in time, the diary stays open`() {
        unlock()
        lock.onStop(owner)
        pass(29)
        lock.onStart(owner)
        pass(60)
        assertEquals(SessionState.Unlocked, session.state.value)
    }

    private companion object {
        /** Not used by [AppLock]. */
        val OWNER = object : LifecycleOwner {
            override val lifecycle: Lifecycle get() = error("unused")
        }
    }
}
