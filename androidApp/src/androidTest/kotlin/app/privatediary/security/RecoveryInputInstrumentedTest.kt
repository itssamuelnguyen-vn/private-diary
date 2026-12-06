package app.privatediary.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.TestApp
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.KeyCrypto
import app.privatediary.domain.KeyfileGateway
import app.privatediary.domain.SodiumKeyCrypto
import app.privatediary.domain.UnlockInteractor
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.Keyfile
import app.privatediary.shared.crypto.keyfile.KeyfileService
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Recovery key input rules (SPEC 6.2, 6.3, 4.2) through the app's unlock path with the real libsodium: spaces and
 * '-' are ignored, any case, 0→O / 1→I / 8→B; a wrong check group is a typo caught before any key derivation; a
 * well-formed key of another diary is "wrong key". Also review finding 3 for the recovery path.
 */
@RunWith(AndroidJUnit4::class)
class RecoveryInputInstrumentedTest {
    private val session get() = TestApp.get<SessionManager>()

    /** Counts key derivations, and can lock the session in the middle of one (finding 3). */
    private class CountingCrypto(private val onRecovery: () -> Unit = {}) : KeyCrypto by SodiumKeyCrypto() {
        var recoveryKdfs = 0

        override fun unlockWithRecoveryKey(keyfile: Keyfile, recoveryKey: RecoveryKey): ByteArray {
            recoveryKdfs++
            return SodiumKeyCrypto().unlockWithRecoveryKey(keyfile, recoveryKey).also { onRecovery() }
        }
    }

    private fun interactor(crypto: KeyCrypto) =
        UnlockInteractor(
            TestApp.get<KeyfileGateway>(), crypto, TestApp.get<FailedAttempts>(), session, TestApp.get<KekCopyKeeper>(),
        )

    @Before
    fun setUp() = TestApp.reset()

    @After
    fun tearDown() = TestApp.reset()

    /** The same key typed the ways SPEC 6.2 allows. */
    private fun variants(display: String): List<String> {
        val compact = display.replace(" ", "")
        val lookalikes = compact.map { c ->
            when (c) {
                'O' -> '0'
                'I' -> '1'
                'B' -> '8'
                else -> c
            }
        }.joinToString("")
        return listOf(
            display,
            compact,
            display.lowercase(),
            display.replace(' ', '-'),
            compact.chunked(2).joinToString("  "),
            lookalikes,
            "  " + lookalikes.lowercase() + "\n",
        )
    }

    @Test
    fun everyAllowedSpellingOfTheKeyUnlocks() = runBlocking<Unit> {
        val installed = TestApp.installKeyfile()
        val unlock = interactor(CountingCrypto())
        for (typed in variants(installed.recoveryKey)) {
            session.lock()
            val newPassword = TestApp.randomPassword()
            val result = RecoveryKey.parse(typed).use { key ->
                Password.fromChars(newPassword).use { unlock.unlockWithRecoveryKey(key, it) }
            }
            assertEquals(UnlockInteractor.RecoveryResult.Success, result, typed)
            session.withDek { assertContentEquals(installed.dek, it) }
        }
    }

    @Test
    fun wrongCheckGroupOrMissingCharacterIsATypoCaughtBeforeAnyKdf() {
        val installed = TestApp.installKeyfile()
        val compact = installed.recoveryKey.replace(" ", "")
        val wrongCheck = compact.dropLast(1) + if (compact.last() == 'A') 'B' else 'A'
        val wrongData = (if (compact.first() == 'A') "B" else "A") + compact.drop(1)
        val badCharacter = compact.replaceFirst(compact[3], '!')
        val typos = listOf(wrongCheck, wrongData, compact.dropLast(1), compact + "A", badCharacter)
        for (typed in typos) {
            assertFailsWith<CryptoException.RecoveryKeyTypo>(typed) { RecoveryKey.parse(typed) }
        }
    }

    @Test
    fun wellFormedKeyOfAnotherDiaryIsWrongKeyAndNotCounted() = runBlocking<Unit> {
        TestApp.installKeyfile()
        val other = KeyfileService().create(Password.fromChars(TestApp.randomPassword()), TestApp.FAST_KDF)
        val otherKey = other.recoveryKey.toDisplayString()
        other.recoveryKey.close()
        val crypto = CountingCrypto()
        val result = RecoveryKey.parse(otherKey).use { key ->
            Password.fromChars(TestApp.randomPassword()).use { interactor(crypto).unlockWithRecoveryKey(key, it) }
        }
        assertEquals(UnlockInteractor.RecoveryResult.WrongKey, result)
        assertEquals(1, crypto.recoveryKdfs)
        assertEquals(0, TestApp.get<FailedAttempts>().failures(), "a wrong recovery key is not counted")
        assertEquals(SessionState.Locked, session.state.value)
    }

    @Test
    fun lockDuringTheRecoveryUnlockKeepsTheAppLocked() = runBlocking<Unit> {
        // Finding 3: screen off while the recovery key is being checked.
        val installed = TestApp.installKeyfile()
        val newPassword = TestApp.randomPassword()
        val crypto = CountingCrypto(onRecovery = { session.lock() })
        val result = RecoveryKey.parse(installed.recoveryKey).use { key ->
            Password.fromChars(newPassword).use { interactor(crypto).unlockWithRecoveryKey(key, it) }
        }
        assertEquals(UnlockInteractor.RecoveryResult.Interrupted, result)
        assertEquals(SessionState.Locked, session.state.value)
        // The new password was set (SPEC 6.3) and opens the diary.
        val keyfile = TestApp.keyfileStore().read().keyfile
        val dek = Password.fromChars(newPassword).use { KeyfileService().unlockWithPassword(keyfile, it) }
        assertTrue(dek.contentEquals(installed.dek))
    }
}
