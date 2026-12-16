package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.keyfile.Keyfile
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * SPEC 7.3 (phase 4b-2): the KEK copies are sealed with the session's DEK and kept in settings_secure; a backup only
 * uses them while they match the current keyfile (review 4b-1 #1), else it asks for what is missing or stale. JVM
 * tests have no libsodium: [FakeKekSealing] stands in for `KekCopies`/`KeyfileKeks` (reviewed and tested in `shared`).
 */
class KekCopyKeeperTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val session = SessionManager()
    private val settings = FakeSecureSettings()
    private val sealing = FakeKekSealing()
    private val keyfiles = FakeKeyfiles()
    private val keeper = KekCopyKeeper(settings, sealing, session, keyfiles, scope, dispatcher)

    private fun unlock() = check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))

    private fun currentKeyfile(): Keyfile = checkNotNull(keyfiles.keyfile)

    /** A copy of KEK_pass that matches the current keyfile (same salt, the KEK [FakeKekSealing] accepts). */
    private fun matchingPassCopy() =
        PassKekCopy(sealing.validPassKek.copyOf(), currentKeyfile().pass.salt.copyOf(), PARAMS)

    @Test
    fun `a kept KEK_pass copy is sealed with the DEK, stored, closed, and usable for a backup`() = runTest(dispatcher) {
        unlock()
        val copy = matchingPassCopy()
        val kek = copy.kek
        keeper.keepPass(copy)
        keeper.keepRecovery(sealing.validRecoveryKek.copyOf())
        advanceUntilIdle()
        assertTrue(kek.all { it == 0.toByte() }, "the given copy is closed")
        assertTrue(checkNotNull(settings.values[KekCopyKeeper.PASS_KEY]).startsWith("sealed-with-0909"))
        val keks = assertIs<BackupKeks.Ready>(keeper.forBackup())
        keks.use {
            assertContentEquals(sealing.validPassKek, it.pass.kek)
            assertContentEquals(sealing.validRecoveryKek, it.recoveryKek)
        }
    }

    @Test
    fun `a KEK_rec handed over is wiped once kept`() = runTest(dispatcher) {
        unlock()
        val kek = sealing.validRecoveryKek.copyOf()
        keeper.keepRecovery(kek)
        advanceUntilIdle()
        assertTrue(kek.all { it == 0.toByte() })
        assertTrue(KekCopyKeeper.RECOVERY_KEY in settings.values)
    }

    @Test
    fun `after an unlock the KEK_pass copy is written again only when the kept one is missing or stale`() =
        runTest(dispatcher) {
            unlock()
            keeper.keepPass(matchingPassCopy(), refreshFor = currentKeyfile())
            advanceUntilIdle()
            assertEquals(1, settings.puts, "missing: written")
            keeper.keepPass(matchingPassCopy(), refreshFor = currentKeyfile())
            advanceUntilIdle()
            assertEquals(1, settings.puts, "still matching: not written again")
            settings.values[KekCopyKeeper.PASS_KEY] = sealing.sealPass(ByteArray(32) { 9 }, staleCopy())
            keeper.keepPass(matchingPassCopy(), refreshFor = currentKeyfile())
            advanceUntilIdle()
            assertEquals(2, settings.puts, "stale: written again")
        }

    @Test
    fun `nothing is kept once the app locked, and the copies are still wiped`() = runTest(dispatcher) {
        val copy = matchingPassCopy()
        val pass = copy.kek
        val rec = sealing.validRecoveryKek.copyOf()
        keeper.keepPass(copy)
        keeper.keepRecovery(rec)
        advanceUntilIdle()
        assertTrue(settings.values.isEmpty())
        assertTrue(pass.all { it == 0.toByte() })
        assertTrue(rec.all { it == 0.toByte() })
    }

    @Test
    fun `a backup asks for what is missing`() = runTest(dispatcher) {
        unlock()
        assertEquals(BackupKeks.Missing(needPassword = true, needRecoveryKey = true), keeper.forBackup())
        keeper.keepRecovery(sealing.validRecoveryKek.copyOf())
        advanceUntilIdle()
        assertEquals(BackupKeks.Missing(needPassword = true, needRecoveryKey = false), keeper.forBackup())
    }

    @Test
    fun `a stale or unreadable copy is never used for a backup`() = runTest(dispatcher) {
        unlock()
        settings.values[KekCopyKeeper.PASS_KEY] = sealing.sealPass(ByteArray(32) { 9 }, staleCopy())
        val otherDek = ByteArray(32) { 1 }
        settings.values[KekCopyKeeper.RECOVERY_KEY] = sealing.sealRecovery(otherDek, sealing.validRecoveryKek)
        assertEquals(BackupKeks.Missing(needPassword = true, needRecoveryKey = true), keeper.forBackup())
    }

    @Test
    fun `a backup needs the app unlocked`() = runTest(dispatcher) {
        assertFailsWith<SessionLockedException> { keeper.forBackup() }
    }

    @Test
    fun `an opened KEK_pass copy is wiped when opening the KEK_rec copy fails`() = runTest(dispatcher) {
        // Review 4b-2 #5a.
        unlock()
        keeper.keepPassNow(matchingPassCopy())
        // Opens with this DEK, but the "KEK" is not hex: the fake throws while opening it.
        settings.values[KekCopyKeeper.RECOVERY_KEY] = sealing.sealRecovery(ByteArray(32) { 9 }, ByteArray(0)) + "zz"
        val opened = mutableListOf<ByteArray>()
        val spy = object : KekSealing by sealing {
            override fun openPass(dek: ByteArray, stored: String) =
                sealing.openPass(dek, stored).also { opened += it.kek }
        }
        val keeper2 = KekCopyKeeper(settings, spy, session, keyfiles, scope, dispatcher)
        assertFailsWith<NumberFormatException> { keeper2.forBackup() }
        assertTrue(opened.single().all { it == 0.toByte() })
    }

    private fun staleCopy() = PassKekCopy(sealing.validPassKek.copyOf(), ByteArray(16) { 7 }, PARAMS)

    private companion object {
        val PARAMS: KdfParams = KdfParams.ANDROID_LOW
    }
}

/** Like settings_secure: with a [session], unreadable and unwritable while it is locked. */
internal class FakeSecureSettings(private val session: SessionManager? = null) : SecureSettingsStore {
    val values = mutableMapOf<String, String>()
    var puts = 0

    /** Called with the key before every put: a test locks the session here to cut an operation at that write. */
    var beforePut: (String) -> Unit = {}

    /** The same before every remove. */
    var beforeRemove: (String) -> Unit = {}

    private fun requireUnlocked() {
        if (session != null && session.state.value != SessionState.Unlocked) throw SessionLockedException()
    }

    override suspend fun get(key: String): String? {
        requireUnlocked()
        return values[key]
    }

    override suspend fun put(key: String, value: String) {
        beforePut(key)
        requireUnlocked()
        puts++
        values[key] = value
    }

    override suspend fun remove(key: String) {
        beforeRemove(key)
        requireUnlocked()
        values.remove(key)
    }
}

/**
 * Stands in for KekCopies/KeyfileKeks (JVM tests have no libsodium): "sealing" writes the DEK and the key in hex, so a
 * test can see which DEK was used and an opening with another DEK fails like an AEAD would. A KEK "opens" the keyfile
 * when it equals [validPassKek]/[validRecoveryKek] and, for KEK_pass, the salt equals the keyfile's.
 */
// TEST FIXTURE ONLY — not real secrets, not real crypto
internal class FakeKekSealing : KekSealing {
    val validPassKek = ByteArray(32) { 5 }
    val validRecoveryKek = ByteArray(32) { 6 }

    private fun hex(b: ByteArray) = b.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    override fun sealPass(dek: ByteArray, copy: PassKekCopy) =
        "sealed-with-${hex(dek)}:pass:${hex(copy.kek)}:${hex(copy.salt)}"

    override fun openPass(dek: ByteArray, stored: String): PassKekCopy {
        val parts = stored.split(":")
        if (parts[0] != "sealed-with-${hex(dek)}" || parts[1] != "pass") throw CryptoException.AuthenticationFailed()
        return PassKekCopy(unhex(parts[2]), unhex(parts[3]), KdfParams.ANDROID_LOW)
    }

    override fun sealRecovery(dek: ByteArray, kek: ByteArray) = "sealed-with-${hex(dek)}:rec:${hex(kek)}"

    override fun openRecovery(dek: ByteArray, stored: String): ByteArray {
        val parts = stored.split(":")
        if (parts[0] != "sealed-with-${hex(dek)}" || parts[1] != "rec") throw CryptoException.AuthenticationFailed()
        return unhex(parts[2])
    }

    override fun passMatches(keyfile: Keyfile, copy: PassKekCopy) =
        copy.kek.contentEquals(validPassKek) && copy.salt.contentEquals(keyfile.pass.salt)

    override fun recoveryMatches(keyfile: Keyfile, kek: ByteArray) = kek.contentEquals(validRecoveryKek)

    /** Whether a typed recovery key "opens" the keyfile. */
    var recoveryKeyOpens = true

    override fun recoveryKekFor(keyfile: Keyfile, recoveryKey: RecoveryKey): ByteArray {
        if (!recoveryKeyOpens) throw CryptoException.WrongRecoveryKey()
        return validRecoveryKek.copyOf()
    }
}
