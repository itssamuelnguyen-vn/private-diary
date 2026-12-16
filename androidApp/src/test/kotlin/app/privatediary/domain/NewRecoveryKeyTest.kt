package app.privatediary.domain

import app.privatediary.security.FailedAttempts
import app.privatediary.security.FakeBiometricKeys
import app.privatediary.security.FakeClock
import app.privatediary.security.InMemoryAttemptStore
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.keyfile.Keyfile
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.PassSlot
import app.privatediary.shared.crypto.keyfile.RecoverySlot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** SPEC 4.15, 6.3 "new recovery key": the old one works until the new one is written down and typed back. */
class NewRecoveryKeyTest {
    private val store = InMemoryAttemptStore()
    private val session = SessionManager()
    private val old = dummyKeyfile().withBio(FakeBiometricKeys.slot())
    private val keyfiles = FakeKeyfiles().apply { keyfile = old }
    private val settings = FakeSecureSettings(session)
    private val newSlot = RecoverySlot(Sealed(ByteArray(24) { 8 }, ByteArray(48) { 9 }))
    private var made: KeyfileService.RotatedRecovery? = null
    private val crypto = FakeCrypto(store).apply {
        rotated = {
            // TEST FIXTURE ONLY — not a real secret
            val keyfile = Keyfile(KdfParams.ANDROID_LOW, old.pass, newSlot, old.bio)
            KeyfileService.RotatedRecovery(keyfile, RecoveryKey.generate(FixtureSodium), ByteArray(32) { 4 })
                .also { made = it }
        }
    }

    private fun TestScope.newKey(): NewRecoveryKey {
        val dispatcher = StandardTestDispatcher(testScheduler)
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
        return NewRecoveryKey(
            keyfiles, crypto, session, PasswordGate(FailedAttempts(store, FakeClock()), dispatcher),
            testKeeper(settings, session, keyfiles, dispatcher), dispatcher,
            randomBytes = FixtureSodium::randomBytes,
            constantTimeEquals = { a, b -> a.contentEquals(b) },
        )
    }

    private fun password() = Password.fromChars("z".repeat(12)) // content irrelevant: the fake KDF ignores it

    private suspend fun NewRecoveryKey.confirmRight(): NewRecoveryKey.Confirmed {
        val (i, j) = checkNotNull(confirmationIndices())
        return groups().let { confirm(it[i], it[j]) }
    }

    private fun assertWiped() {
        val rotated = checkNotNull(made)
        assertTrue(rotated.recoveryKek.all { it == 0.toByte() }, "KEK_rec is still in memory")
        assertTrue(rotated.recoveryKey.groups().take(13).all { it == "AAAA" }, "the key is still in memory") // zeros
    }

    @Test
    fun `nothing is written before two groups are typed back`() = runTest {
        val newKey = newKey()
        assertIs<UnlockInteractor.PasswordResult.Success>(password().use { newKey.prepare(it) })
        assertEquals(14, newKey.groups().size)
        assertEquals(NewRecoveryKey.Confirmed.MISMATCH, newKey.confirm("AAAA", "BBBB"))
        assertEquals(0, keyfiles.writes)
        assertEquals(NewRecoveryKey.Confirmed.DONE, newKey.confirmRight())
        assertEquals(1, keyfiles.writes)
        assertWiped()
    }

    @Test
    fun `only the recovery slot changes, and the copy for backups is the new one`() = runTest {
        val newKey = newKey()
        password().use { newKey.prepare(it) }
        // Changed on disk since: what is there now is kept.
        val pass = PassSlot(ByteArray(16) { 5 }, Sealed(ByteArray(24) { 5 }, ByteArray(48) { 5 }))
        keyfiles.keyfile = Keyfile(old.kdf, pass, old.recovery, null)
        newKey.confirmRight()
        val written = checkNotNull(keyfiles.keyfile)
        assertContentEquals(newSlot.wrapped.ciphertext, written.recovery.wrapped.ciphertext)
        assertContentEquals(pass.salt, written.pass.salt)
        assertNull(written.bio)
        assertTrue(settings.values.getValue(KekCopyKeeper.RECOVERY_KEY).endsWith("04".repeat(32)))
    }

    @Test
    fun `a wrong password makes no key and counts`() = runTest {
        val newKey = newKey()
        crypto.passwordCorrect = false
        assertIs<UnlockInteractor.PasswordResult.Wrong>(password().use { newKey.prepare(it) })
        assertEquals(1, store.stored.failures)
        assertEquals(NewRecoveryKey.Stage.NONE, newKey.stage.value)
        assertNull(made)
    }

    @Test
    fun `a lock drops the new key and the old one stays`() = runTest {
        val newKey = newKey()
        password().use { newKey.prepare(it) }
        session.lock()
        assertEquals(NewRecoveryKey.Stage.NONE, newKey.stage.value)
        assertEquals(emptyList(), newKey.groups())
        assertEquals(NewRecoveryKey.Confirmed.GONE, newKey.confirm("AAAA", "BBBB"))
        assertEquals(0, keyfiles.writes)
        assertWiped()
    }

    @Test
    fun `a lock while the key is being made leaves none`() = runTest {
        val newKey = newKey()
        crypto.duringKdf = { session.lock() }
        assertIs<UnlockInteractor.PasswordResult.Interrupted>(password().use { newKey.prepare(it) })
        assertEquals(NewRecoveryKey.Stage.NONE, newKey.stage.value)
        assertWiped()
    }

    @Test
    fun `in the background the key is hidden until the password, then it is the same one`() = runTest {
        val newKey = newKey()
        password().use { newKey.prepare(it) }
        val groups = newKey.groups()
        newKey.hide()
        assertEquals(emptyList(), newKey.groups())
        crypto.passwordCorrect = false
        assertIs<UnlockInteractor.PasswordResult.Wrong>(password().use { newKey.reveal(it) })
        assertEquals(NewRecoveryKey.Stage.HIDDEN, newKey.stage.value)
        crypto.passwordCorrect = true
        password().use { newKey.reveal(it) }
        assertEquals(groups, newKey.groups())
    }

    @Test
    fun `going to the background while Argon2id runs hides the key too`() = runTest {
        val newKey = newKey()
        crypto.duringKdf = { newKey.hide() }
        password().use { newKey.prepare(it) }
        assertEquals(NewRecoveryKey.Stage.HIDDEN, newKey.stage.value)
        password().use { newKey.reveal(it) }
        assertEquals(NewRecoveryKey.Stage.HIDDEN, newKey.stage.value)
        crypto.duringKdf = {}
        password().use { newKey.reveal(it) }
        assertEquals(NewRecoveryKey.Stage.SHOWN, newKey.stage.value)
    }

    @Test
    fun `a key that was shown and dropped is told, one that is in use is not`() = runTest {
        val newKey = newKey()
        newKey.discard()
        assertEquals(false, newKey.dropped.value)
        password().use { newKey.prepare(it) }
        newKey.confirmRight()
        newKey.discard()
        assertEquals(false, newKey.dropped.value)
        password().use { newKey.prepare(it) }
        session.lock()
        assertEquals(true, newKey.dropped.value)
        newKey.forgetDropped()
        assertEquals(false, newKey.dropped.value)
    }

    @Test
    fun `a copy for backups that cannot be kept does not undo the new key`() = runTest {
        val newKey = newKey()
        password().use { newKey.prepare(it) }
        settings.beforePut = { error("database closed") }
        assertEquals(NewRecoveryKey.Confirmed.DONE, newKey.confirmRight())
        assertEquals(1, keyfiles.writes)
    }

    @Test
    fun `a keyfile that cannot be written keeps the old key and drops the new one`() = runTest {
        val newKey = newKey()
        password().use { newKey.prepare(it) }
        keyfiles.writeError = CryptoException.KeyfileWriteFailed("test")
        assertFailsWith<CryptoException.KeyfileWriteFailed> { newKey.confirmRight() }
        assertEquals(old, keyfiles.keyfile)
        assertEquals(NewRecoveryKey.Stage.NONE, newKey.stage.value)
        assertWiped()
    }

    @Test
    fun `a write that fails after the new file is in place counts as done`() = runTest {
        val newKey = newKey()
        password().use { newKey.prepare(it) }
        keyfiles.writeErrorAfter = CryptoException.KeyfileWriteFailed("the .prev copy")
        assertEquals(NewRecoveryKey.Confirmed.DONE, newKey.confirmRight())
    }
}
