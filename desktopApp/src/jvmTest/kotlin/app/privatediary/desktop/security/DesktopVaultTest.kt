package app.privatediary.desktop.security

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.outbox.OutboxException
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.outbox.SimulatedCrash
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import app.privatediary.shared.crypto.SodiumPrimitives
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer
import java.util.concurrent.Executor
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** libsodium with a hook run inside every Argon2id call (counts calls; can read state or "kill" the process). */
private class HookedSodium(
    private val inner: SodiumPrimitives = sodium,
    var onArgon: () -> Unit = {},
) : SodiumPrimitives by inner {
    var argonCalls = 0

    override fun argon2id(
        outputBytes: Int,
        password: ByteArray,
        salt: ByteArray,
        opsLimit: Long,
        memLimitBytes: Long,
    ): ByteArray {
        argonCalls++
        onArgon()
        return inner.argon2id(outputBytes, password, salt, opsLimit, memLimitBytes)
    }
}

/**
 * SPEC 5.1, 6.5, 4.1 (startup table, desktop version), 4.2 (attempts): setup, unlock, change password and the
 * keyfile × outbox cases, end to end on a real data directory.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DesktopVaultTest {
    private val base: Path = tempDir()
    private val dataDirectory = DataDirectory.locate(mapOf("LOCALAPPDATA" to base.toString()))
    private val instanceLock = dataDirectory.acquireInstanceLock()
    private val root: Path = dataDirectory.root
    private val clock = FakeClock()
    private val hooked = HookedSodium()
    private val session = DesktopSession(cleanupExecutor = Executor { it.run() })
    private val vault = vault()
    private val pw = randomPasswordText()

    @AfterTest
    fun cleanUp() {
        instanceLock.close()
        base.deleteRecursively()
    }

    private fun vault(s: DesktopSession = session) =
        DesktopVault(instanceLock, s, clock, TEST_KDF, OutboxOptions(sodium = hooked))

    private val keyfile get() = root.resolve("desktop_keyfile.json")
    private val prev get() = root.resolve("desktop_keyfile.json.prev")
    private val outbox get() = root.resolve("outbox")
    private val attempts get() = root.resolve("attempts.json")

    private fun setUpAndLock() {
        vault.setup(pw, "Laptop")
        session.lock(LockReason.USER)
    }

    @Test
    fun `a fresh directory needs setup`() {
        assertEquals(DesktopVault.StartupState.NeedsSetup, vault.startupState())
    }

    @Test
    fun `setup writes the keyfile and the outbox and leaves the session open`() {
        vault.setup(pw, "Laptop của An")
        assertTrue(keyfile.exists())
        assertTrue(outbox.resolve("index.bin").exists())
        assertEquals(SessionState.UNLOCKED, session.state.value)
        assertEquals("Laptop của An", session.withOutbox { it.identity.name })
        session.lock(LockReason.USER)
        assertEquals(DesktopVault.StartupState.Locked, vault.startupState())
    }

    @Test
    fun `setup refuses a password shorter than 10 characters, counted after NFC`() {
        val nineComposed = "abcdefghạ"
        val nineDecomposed = Normalizer.normalize(nineComposed, Normalizer.Form.NFD)
        assertEquals(10, nineDecomposed.length)
        for (short in listOf("", "123456789", nineComposed, nineDecomposed)) {
            assertFailsWith<VaultException.PasswordTooShort> { vault.setup(short, "Laptop") }
        }
        assertFalse(keyfile.exists())
    }

    @Test
    fun `setup refuses a long password with a zxcvbn score below 3`() {
        // TEST FIXTURE ONLY — not a real secret: well-known weak passwords of 10+ characters
        for (weak in listOf("0123456789", "password123", "qwertyuiop")) {
            assertFailsWith<VaultException.PasswordTooWeak> { vault.setup(weak, "Laptop") }
        }
        assertFalse(keyfile.exists())
        assertFalse(attempts.exists())
    }

    @Test
    fun `setup with a bad device name writes nothing`() {
        assertFailsWith<OutboxException.InvalidDeviceName> { vault.setup(pw, "  ") }
        assertFalse(keyfile.exists())
        assertFalse(outbox.exists())
    }

    @Test
    fun `setup twice is refused`() {
        setUpAndLock()
        assertFailsWith<VaultException.AlreadySetUp> { vault.setup(randomPasswordText(), "Laptop") }
    }

    @Test
    fun `the right password unlocks the outbox`() {
        setUpAndLock()
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        assertEquals(SessionState.UNLOCKED, session.state.value)
        session.withOutbox { it.newDraft(content()) }
    }

    @Test
    fun `a wrong password is WrongPassword and the session stays locked`() {
        setUpAndLock()
        assertEquals(DesktopVault.UnlockResult.WrongPassword, vault.unlock(randomPasswordText()))
        assertEquals(SessionState.LOCKED, session.state.value)
    }

    @Test
    fun `the attempt is on disk before the KDF runs`() {
        setUpAndLock()
        var seen = ""
        hooked.onArgon = { seen = attempts.readText() }
        vault.unlock(randomPasswordText())
        assertEquals("""{"failures":1}""", seen)
    }

    @Test
    fun `a process killed during the KDF still loses the attempt`() {
        setUpAndLock()
        hooked.onArgon = { throw SimulatedCrash() }
        assertFailsWith<SimulatedCrash> { vault.unlock(pw) }
        hooked.onArgon = {}
        assertEquals(1, FailedAttempts(attempts, clock).failures())
    }

    @Test
    fun `five wrong passwords lock out, and then even the right one runs no KDF`() {
        setUpAndLock()
        repeat(4) { assertEquals(DesktopVault.UnlockResult.WrongPassword, vault.unlock(randomPasswordText())) }
        // The 5th wrong password starts the lockout: it says so at once, not at the 6th try (2026-12-05).
        assertEquals(DesktopVault.UnlockResult.LockedOut(30_000), vault.unlock(randomPasswordText()))
        val calls = hooked.argonCalls
        assertEquals(DesktopVault.UnlockResult.LockedOut(30_000), vault.unlock(pw))
        assertEquals(calls, hooked.argonCalls)
        clock.advance(30_000)
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        assertEquals("""{"failures":0}""", attempts.readText())
    }

    @Test
    fun `setup writes a zero attempt counter before the keyfile`() {
        var keyfileExistedAtCounterWrite: Boolean? = null
        val watching = object : FileOps by FileOps.SYSTEM {
            override fun writeSynced(file: Path, bytes: ByteArray) {
                if (file.fileName.toString() == "attempts.json.tmp") keyfileExistedAtCounterWrite = keyfile.exists()
                FileOps.SYSTEM.writeSynced(file, bytes)
            }
        }
        DesktopVault(instanceLock, session, clock, TEST_KDF, OutboxOptions(sodium = hooked, files = watching))
            .setup(pw, "Laptop")
        assertEquals(false, keyfileExistedAtCounterWrite)
        assertEquals("""{"failures":0}""", attempts.readText())
    }

    @Test
    fun `a deleted attempt counter is a lockout once a keyfile exists, not zero failures`() {
        setUpAndLock()
        Files.deleteIfExists(attempts)
        val calls = hooked.argonCalls
        // A new vault, as after a restart: nothing of the count is left in RAM.
        val restarted = vault()
        assertEquals(DesktopVault.UnlockResult.LockedOut(30_000), restarted.unlock(pw))
        assertEquals(calls, hooked.argonCalls)
        clock.advance(30_000)
        assertEquals(DesktopVault.UnlockResult.Unlocked, restarted.unlock(pw))
    }

    @Test
    fun `a damaged main keyfile falls back to prev and promotes it`() {
        setUpAndLock()
        prev.writeBytes(keyfile.readBytes())
        keyfile.writeText("{broken")
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        assertFalse(prev.exists())
        assertTrue(keyfile.readText().startsWith("{\"v\":1"))
    }

    @Test
    fun `an old password in prev never opens after a password change`() {
        setUpAndLock()
        val old = keyfile.readBytes()
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        val newPw = randomPasswordText()
        assertEquals(DesktopVault.ChangeResult.Changed, vault.changePassword(pw, newPw))
        session.lock(LockReason.USER)
        prev.writeBytes(old)
        assertEquals(DesktopVault.UnlockResult.WrongPassword, vault.unlock(pw))
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(newPw))
    }

    @Test
    fun `a malformed keyfile or one with out-of-range KDF parameters runs no KDF and counts no attempt`() {
        setUpAndLock()
        val good = keyfile.readText()
        val bad = listOf(
            good.replace("\"ops\":2", "\"ops\":11"),
            good.replace("\"mem\":33554432", "\"mem\":16777216"),
            good.replace("argon2id13", "argon2i13"),
            "{broken",
        )
        for (text in bad) {
            assertNotEquals(good, text)
            keyfile.writeText(text)
            val calls = hooked.argonCalls
            assertEquals(DesktopVault.UnlockResult.KeyfileDamaged, vault.unlock(pw), text)
            assertEquals(calls, hooked.argonCalls, text)
            assertEquals("""{"failures":0}""", attempts.readText(), text)
        }
    }

    @Test
    fun `a keyfile that cannot be read now is a busy file, not damage, and nothing is counted`() {
        // Review 7e-D: a folder in place of the keyfile reads as an I/O error, like a file another program holds.
        setUpAndLock()
        java.nio.file.Files.move(keyfile, prev)
        java.nio.file.Files.createDirectory(keyfile)
        val calls = hooked.argonCalls
        assertEquals(DesktopVault.UnlockResult.CounterBusy, vault.unlock(pw))
        assertEquals(calls, hooked.argonCalls)
        assertEquals("""{"failures":0}""", attempts.readText())
        assertTrue(prev.exists(), "the older copy is not used")
    }

    @Test
    fun `both keyfile copies damaged is KeyfileDamaged`() {
        setUpAndLock()
        keyfile.writeText("x")
        prev.writeText("y")
        assertEquals(DesktopVault.UnlockResult.KeyfileDamaged, vault.unlock(pw))
    }

    @Test
    fun `a keyfile from a newer app version is reported and left alone`() {
        setUpAndLock()
        val newer = keyfile.readText().replace("\"v\":1", "\"v\":2")
        keyfile.writeText(newer)
        val argonBefore = hooked.argonCalls
        assertEquals(DesktopVault.UnlockResult.KeyfileFromNewerVersion, vault.unlock(pw))
        assertEquals(argonBefore, hooked.argonCalls)
        assertEquals(0, FailedAttempts(attempts, clock).failures())
        assertEquals(newer, keyfile.readText())
        assertFalse(prev.exists())
    }

    @Test
    fun `change password needs the old one, counts it and keeps the drafts`() {
        setUpAndLock()
        vault.unlock(pw)
        session.withOutbox { it.newDraft(content(title = "giữ lại")) }
        val newPw = randomPasswordText()
        assertEquals(DesktopVault.ChangeResult.WrongPassword, vault.changePassword(randomPasswordText(), newPw))
        assertEquals(1, FailedAttempts(attempts, clock).failures())
        assertFailsWith<VaultException.PasswordTooShort> { vault.changePassword(pw, "short") }
        // TEST FIXTURE ONLY — not a real secret
        assertFailsWith<VaultException.PasswordTooWeak> { vault.changePassword(pw, "password123") }
        assertEquals(1, FailedAttempts(attempts, clock).failures())
        assertEquals(DesktopVault.ChangeResult.Changed, vault.changePassword(pw, newPw))
        assertFalse(prev.exists())
        session.lock(LockReason.USER)
        assertEquals(DesktopVault.UnlockResult.WrongPassword, vault.unlock(pw))
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(newPw))
        assertEquals("giữ lại", session.withOutbox { it.list().single().title })
    }

    @Test
    fun `the fifth wrong old password of a change reports the lockout at once`() {
        setUpAndLock()
        vault.unlock(pw)
        val newPw = randomPasswordText()
        repeat(4) {
            assertEquals(DesktopVault.ChangeResult.WrongPassword, vault.changePassword(randomPasswordText(), newPw))
        }
        assertEquals(DesktopVault.ChangeResult.LockedOut(30_000), vault.changePassword(randomPasswordText(), newPw))
        assertEquals(DesktopVault.ChangeResult.LockedOut(30_000), vault.changePassword(pw, newPw))
    }

    @Test
    fun `change password while locked is refused before any KDF`() {
        setUpAndLock()
        val calls = hooked.argonCalls
        assertEquals(DesktopVault.ChangeResult.SessionLocked, vault.changePassword(pw, randomPasswordText()))
        assertEquals(calls, hooked.argonCalls)
    }

    @Test
    fun `sleep during the KDF keeps the app locked`() {
        setUpAndLock()
        hooked.onArgon = { session.lock(LockReason.SLEEP) }
        assertEquals(DesktopVault.UnlockResult.Cancelled, vault.unlock(pw))
        assertEquals(SessionState.LOCKED, session.state.value)
        hooked.onArgon = {}
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
    }

    @Test
    fun `keyfile without outbox unlocks to OutboxMissing and an empty outbox is made only on request`() {
        setUpAndLock()
        vault.unlock(pw)
        val oldDevice = session.withOutbox { it.identity.deviceId }
        session.lock(LockReason.USER)
        outbox.deleteRecursively()
        assertEquals(DesktopVault.StartupState.Locked, vault.startupState())
        assertEquals(DesktopVault.UnlockResult.OutboxMissing, vault.unlock(pw))
        assertEquals(SessionState.LOCKED, session.state.value)
        assertFalse(outbox.exists())
        assertEquals(DesktopVault.UnlockResult.WrongPassword, vault.createEmptyOutbox(randomPasswordText(), "Laptop"))
        assertFalse(outbox.exists())
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.createEmptyOutbox(pw, "Laptop"))
        assertNotEquals(oldDevice, session.withOutbox { it.identity.deviceId })
    }

    @Test
    fun `a damaged outbox index unlocks to OutboxDamaged`() {
        setUpAndLock()
        outbox.resolve("index.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(DesktopVault.UnlockResult.OutboxDamaged, vault.unlock(pw))
        assertEquals(SessionState.LOCKED, session.state.value)
    }

    @Test
    fun `create empty outbox never replaces a readable one`() {
        setUpAndLock()
        vault.unlock(pw)
        session.withOutbox { it.newDraft(content(title = "còn đây")) }
        session.lock(LockReason.USER)
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.createEmptyOutbox(pw, "Laptop"))
        assertEquals("còn đây", session.withOutbox { it.list().single().title })
    }

    @Test
    fun `an outbox without keyfile is KeyMissing and only then can be deleted`() {
        setUpAndLock()
        assertFailsWith<VaultException.KeyfilePresent> { vault.deleteOrphanedOutbox() }
        assertTrue(outbox.exists())
        Files.delete(keyfile)
        assertEquals(DesktopVault.StartupState.KeyMissing, vault.startupState())
        assertFailsWith<VaultException.OrphanedOutbox> { vault.setup(pw, "Laptop") }
        vault.deleteOrphanedOutbox()
        assertFalse(OutboxStore.hasData(outbox))
        assertEquals(DesktopVault.StartupState.NeedsSetup, vault.startupState())
        vault.setup(randomPasswordText(), "Laptop")
    }

    @Test
    fun `a prev keyfile alone still counts as a keyfile`() {
        setUpAndLock()
        Files.move(keyfile, prev)
        assertEquals(DesktopVault.StartupState.Locked, vault.startupState())
        assertFailsWith<VaultException.KeyfilePresent> { vault.deleteOrphanedOutbox() }
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
    }

    private fun heldVault(held: HeldCounterFile) = DesktopVault(
        instanceLock,
        session,
        clock,
        TEST_KDF,
        OutboxOptions(sodium = hooked, files = held),
        attemptsRetrySleep = {},
    )

    @Test
    fun `an attempt counter that cannot be written refuses the unlock without running the KDF`() {
        setUpAndLock()
        val held = HeldCounterFile(heldMoves = Int.MAX_VALUE)
        val calls = hooked.argonCalls
        assertEquals(DesktopVault.UnlockResult.CounterBusy, heldVault(held).unlock(pw))
        assertEquals(calls, hooked.argonCalls)
        assertEquals(SessionState.LOCKED, session.state.value)
        assertEquals("""{"failures":0}""", attempts.readText())
    }

    @Test
    fun `the right password with a counter that cannot be reset does not unlock`() {
        setUpAndLock()
        // Counting this attempt works; only the reset to 0 after the right password is refused.
        var refuseReset = true
        val files = object : FileOps by FileOps.SYSTEM {
            override fun writeSynced(file: Path, bytes: ByteArray) {
                val reset = file.fileName.toString() == "attempts.json.tmp" &&
                    bytes.decodeToString() == """{"failures":0}"""
                if (refuseReset && reset) throw java.nio.file.AccessDeniedException(file.toString())
                FileOps.SYSTEM.writeSynced(file, bytes)
            }
        }
        val vault = DesktopVault(
            instanceLock,
            session,
            clock,
            TEST_KDF,
            OutboxOptions(sodium = hooked, files = files),
            attemptsRetrySleep = {},
        )
        assertEquals(DesktopVault.UnlockResult.CounterBusy, vault.unlock(pw))
        assertEquals(SessionState.LOCKED, session.state.value)
        assertEquals("""{"failures":1}""", attempts.readText())
        refuseReset = false
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        assertEquals("""{"failures":0}""", attempts.readText())
    }

    @Test
    fun `a right old password whose counter reset cannot be written changes nothing`() {
        setUpAndLock()
        var refuseReset = false
        val files = object : FileOps by FileOps.SYSTEM {
            override fun writeSynced(file: Path, bytes: ByteArray) {
                val reset = file.fileName.toString() == "attempts.json.tmp" &&
                    bytes.decodeToString() == """{"failures":0}"""
                if (refuseReset && reset) throw java.nio.file.AccessDeniedException(file.toString())
                FileOps.SYSTEM.writeSynced(file, bytes)
            }
        }
        val vault = DesktopVault(
            instanceLock,
            session,
            clock,
            TEST_KDF,
            OutboxOptions(sodium = hooked, files = files),
            attemptsRetrySleep = {},
        )
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        val before = keyfile.readBytes()
        refuseReset = true
        assertEquals(DesktopVault.ChangeResult.CounterBusy, vault.changePassword(pw, randomPasswordText()))
        assertTrue(before.contentEquals(keyfile.readBytes()))
        assertEquals("""{"failures":1}""", attempts.readText())
    }

    @Test
    fun `a password change with a counter that cannot be written changes nothing`() {
        setUpAndLock()
        val held = HeldCounterFile()
        val vault = heldVault(held)
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
        val before = keyfile.readBytes()
        held.heldMoves = Int.MAX_VALUE
        assertEquals(DesktopVault.ChangeResult.CounterBusy, vault.changePassword(pw, randomPasswordText()))
        assertTrue(before.contentEquals(keyfile.readBytes()))
    }
}
