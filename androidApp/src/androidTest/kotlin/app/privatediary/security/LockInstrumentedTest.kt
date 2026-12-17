package app.privatediary.security

import android.os.SystemClock
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.MainActivity
import app.privatediary.R
import app.privatediary.TestApp
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.2, 6.6 on a real phone: auto-lock, the persisted failure counter, the BiometricPrompt configuration. */
@RunWith(AndroidJUnit4::class)
class LockInstrumentedTest {
    private val session get() = TestApp.get<SessionManager>()

    private fun shell(command: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).close()
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return true
            Thread.sleep(100)
        }
        return condition()
    }

    private fun openSession(): ByteArray {
        val dek = TestApp.installKeyfile().dek
        session.open(dek, session.lockGeneration())
        return dek
    }

    @Test
    fun backgroundLongerThanTheTimeoutLocks() {
        TestApp.reset()
        val appLock = TestApp.get<AppLock>()
        ActivityScenario.launch(MainActivity::class.java).use {
            openSession()
            appLock.setTimeoutMs(1_000)
            try {
                shell("input keyevent KEYCODE_HOME")
                // ProcessLifecycleOwner reports ON_STOP ~700 ms after the last Activity stops, then 1 s timeout.
                assertTrue(waitUntil(10_000) { session.state.value == SessionState.Locked }, "not locked in background")
            } finally {
                appLock.setTimeoutMs(AutoLockTimer.DEFAULT_TIMEOUT_MS)
            }
        }
        TestApp.reset()
    }

    private fun store(scope: CoroutineScope, file: File) =
        DataStoreAttemptStore(PreferenceDataStoreFactory.create(scope = scope) { file })

    @Test
    fun failureCounterIsOnDiskWhenBeforeAttemptReturns() {
        val dir = File(TestApp.context.cacheDir, "attempts-test").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "attempts.preferences_pb")
        val clock = AndroidMonotonicClock(TestApp.context)
        runBlocking {
            val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val first = FailedAttempts(store(scope1, file), clock)
            assertIs<FailedAttempts.Gate.Proceed>(first.beforeAttempt())
            // As if the process died during Argon2id: drop this DataStore and read the file again.
            checkNotNull(scope1.coroutineContext[Job]).cancelAndJoin() // DataStore lets go of the file only then
            assertTrue(file.length() > 0)
            val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val second = FailedAttempts(store(scope2, file), clock)
            assertEquals(1, second.failures())
            scope2.cancel()
        }
        dir.deleteRecursively()
    }

    @Test
    fun deviceReportsBootCountAndAMonotonicClock() {
        val clock = AndroidMonotonicClock(TestApp.context)
        assertNotNull(clock.bootCount(), "Settings.Global.BOOT_COUNT missing: reboot detection falls back")
        val a = clock.elapsedRealtimeMs()
        Thread.sleep(20)
        assertTrue(clock.elapsedRealtimeMs() > a)
    }

    @Test
    fun biometricPromptAllowsOnlyStrongBiometricsWithAUsePasswordButton() {
        // Your requirement 1: no DEVICE_CREDENTIAL, or anyone who knows the phone PIN could open the diary.
        val info = BiometricUnlock.promptInfo(TestApp.context)
        assertEquals(BIOMETRIC_STRONG, info.allowedAuthenticators)
        assertEquals(TestApp.context.getString(R.string.bio_use_password), info.negativeButtonText.toString())
        assertTrue(!info.isDeviceCredentialAllowed)
    }
}
