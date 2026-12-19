package app.privatediary.security

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.data.DatabaseHolder
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.KeyfileGateway
import app.privatediary.domain.SodiumKeyCrypto
import app.privatediary.domain.UnlockInteractor
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC 10.4: unlocking with the password takes at most 1.5 s with the parameters of SPEC 6.1 (owner, 2026-12-19: a
 * fast phone may unlock sooner; there is no lower bound). The keyfile uses the parameters this phone's calibration
 * picks at setup (SPEC 6.1), and the time covers what the lock screen waits for: reading the keyfile,
 * counting the attempt, Argon2id, opening the session and the first query on the database. Meaningful on the
 * `benchmark` build; prints a `PERF unlock` line.
 */
@RunWith(AndroidJUnit4::class)
class UnlockTimingInstrumentedTest {
    private val session get() = TestApp.get<SessionManager>()

    @Before
    fun setUp() = TestApp.reset()

    @After
    fun tearDown() = TestApp.reset()

    @Test
    fun passwordUnlockTakesAtMostOneAndAHalfSeconds() = runBlocking<Unit> {
        val params = SodiumKeyCrypto().calibrate()
        val installed = TestApp.installKeyfile(kdf = params)
        val unlock = UnlockInteractor(
            TestApp.get<KeyfileGateway>(), SodiumKeyCrypto(), TestApp.get<FailedAttempts>(), session,
            TestApp.get<KekCopyKeeper>(),
        )
        val holder = TestApp.get<DatabaseHolder>()
        val times = (1..RUNS).map {
            val start = SystemClock.elapsedRealtime()
            val result = Password.fromChars(installed.password).use { unlock.unlockWithPassword(it) }
            assertEquals(UnlockInteractor.PasswordResult.Success, result)
            holder.withDb { db -> db.query("SELECT count(*) FROM entries", null).use { it.moveToFirst() } }
            val ms = SystemClock.elapsedRealtime() - start
            session.lock()
            assertTrue(session.awaitCleanup(CLEANUP_MS), "lock cleanup did not finish")
            ms
        }.sorted()
        val median = times[RUNS / 2]
        println(
            "PERF unlock with password, opsLimit ${params.opsLimit}, memory ${params.memLimitBytes / MB} MB: " +
                "median $median ms, all $times",
        )
        assertTrue(median <= MAX_MS, "median $median ms is over 1.5 s (SPEC 10.4)")
    }

    private companion object {
        const val RUNS = 5
        const val MAX_MS = 1500L
        const val CLEANUP_MS = 10_000L
        const val MB = 1024 * 1024
    }
}
