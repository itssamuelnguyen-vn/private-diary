package app.privatediary.desktop.security

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.FakeWindowsAccountKey
import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import app.privatediary.shared.crypto.SodiumPrimitives
import java.nio.file.Path
import java.util.concurrent.Executor
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Counts Argon2id calls: a Windows account unlock must not run the KDF. */
private class CountingSodium(private val inner: SodiumPrimitives = sodium) : SodiumPrimitives by inner {
    var argonCalls = 0

    override fun argon2id(
        outputBytes: Int,
        password: ByteArray,
        salt: ByteArray,
        opsLimit: Long,
        memLimitBytes: Long,
    ): ByteArray {
        argonCalls++
        return inner.argon2id(outputBytes, password, salt, opsLimit, memLimitBytes)
    }
}

/**
 * SPEC 5.1 step 4, 6.5 (phase 5c): "remember the password on this Windows account". Off by default; opening with it
 * is a separate, explicit action that is never counted as a password attempt; turning it on later needs the current
 * password (counted, like turning fingerprint on, SPEC 6.3); turning it off needs nothing.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DesktopVaultWindowsAccountTest {
    private val base: Path = tempDir()
    private val dataDirectory = DataDirectory.locate(mapOf("LOCALAPPDATA" to base.toString()))
    private val instanceLock = dataDirectory.acquireInstanceLock()
    private val root: Path = dataDirectory.root
    private val clock = FakeClock()
    private val counting = CountingSodium()
    private val account = FakeWindowsAccountKey()
    private val session = DesktopSession(cleanupExecutor = Executor { it.run() })
    private val vault = DesktopVault(
        instanceLock, session, clock, TEST_KDF, OutboxOptions(sodium = counting), accountKey = account,
    )
    private val pw = randomPasswordText()
    private val keyfile get() = root.resolve("desktop_keyfile.json")
    private val prev get() = root.resolve("desktop_keyfile.json.prev")
    private val attempts get() = root.resolve("attempts.json")

    @AfterTest
    fun cleanUp() {
        instanceLock.close()
        base.deleteRecursively()
    }

    private fun failures() = FailedAttempts(attempts, clock).failures()

    private fun slotOnDisk() = DesktopKeyfileCodec.decode(keyfile.toFile().readBytes()).dpapi

    @Test
    fun `setup leaves the option off by default`() {
        vault.setup(pw, "Laptop")
        assertNull(slotOnDisk())
        assertFalse(vault.windowsAccount.isEnabled())
        assertEquals(0, account.protectCalls)
    }

    @Test
    fun `setup with the option on writes the slot and a later unlock needs no password and no KDF`() {
        vault.setup(pw, "Laptop", rememberOnWindows = true)
        assertNotNull(slotOnDisk())
        session.withOutbox { it.newDraft(content(title = "nhớ")) }
        session.lock(LockReason.USER)
        val argonBefore = counting.argonCalls
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.windowsAccount.unlock())
        assertEquals(argonBefore, counting.argonCalls)
        assertEquals("nhớ", session.withOutbox { it.list().single().title })
    }

    @Test
    fun `setup refuses the option when no Windows account key is available`() {
        val unavailable = DesktopVault(
            instanceLock, session, clock, TEST_KDF, OutboxOptions(sodium = sodium),
            accountKey = FakeWindowsAccountKey(isAvailable = false),
        )
        assertFailsWith<VaultException.WindowsAccountUnavailable> {
            unavailable.setup(pw, "Laptop", rememberOnWindows = true)
        }
        assertFalse(keyfile.exists())
    }

    @Test
    fun `a DPAPI failure during setup writes nothing`() {
        account.failWith = 87
        assertFailsWith<WindowsAccountKeyException> { vault.setup(pw, "Laptop", rememberOnWindows = true) }
        assertFalse(keyfile.exists())
        assertFalse(root.resolve("outbox").exists())
    }

    @Test
    fun `without the slot a Windows account unlock is refused`() {
        vault.setup(pw, "Laptop")
        session.lock(LockReason.USER)
        assertEquals(DesktopVault.UnlockResult.WindowsAccountNotEnabled, vault.windowsAccount.unlock())
        assertEquals(SessionState.LOCKED, session.state.value)
    }

    @Test
    fun `a Windows account unlock is never counted and works during a lockout`() {
        vault.setup(pw, "Laptop", rememberOnWindows = true)
        session.lock(LockReason.USER)
        repeat(LockoutPolicy.FAILURES_BEFORE_LOCKOUT) { vault.unlock(randomPasswordText()) }
        assertTrue(vault.unlock(pw) is DesktopVault.UnlockResult.LockedOut)
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.windowsAccount.unlock())
        assertEquals(0, failures())
    }

    @Test
    fun `a Windows refusal keeps the slot and reports the error code`() {
        vault.setup(pw, "Laptop", rememberOnWindows = true)
        session.lock(LockReason.USER)
        val before = keyfile.readText()
        account.failWith = 5
        assertEquals(DesktopVault.UnlockResult.WindowsAccountFailed(5), vault.windowsAccount.unlock())
        assertEquals(before, keyfile.readText())
        assertEquals(0, failures())
        account.failWith = null
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
    }

    @Test
    fun `a Windows account unlock while unlocked is refused before anything is read`() {
        vault.setup(pw, "Laptop", rememberOnWindows = true)
        assertEquals(DesktopVault.UnlockResult.AlreadyUnlocked, vault.windowsAccount.unlock())
        assertEquals(0, account.unprotectCalls)
    }

    @Test
    fun `turning it on later needs the right password, counted`() {
        vault.setup(pw, "Laptop")
        assertEquals(DesktopVault.ChangeResult.WrongPassword, vault.windowsAccount.enable(randomPasswordText()))
        assertEquals(1, failures())
        assertNull(slotOnDisk())
        assertEquals(DesktopVault.ChangeResult.Changed, vault.windowsAccount.enable(pw))
        assertEquals(0, failures())
        assertNotNull(slotOnDisk())
        assertFalse(prev.exists())
        session.lock(LockReason.USER)
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.windowsAccount.unlock())
    }

    @Test
    fun `turning it on needs an unlocked app`() {
        vault.setup(pw, "Laptop")
        session.lock(LockReason.USER)
        assertEquals(DesktopVault.ChangeResult.SessionLocked, vault.windowsAccount.enable(pw))
        assertEquals(0, failures())
        assertNull(slotOnDisk())
    }

    @Test
    fun `the fifth wrong password when turning it on reports the lockout at once`() {
        vault.setup(pw, "Laptop")
        repeat(LockoutPolicy.FAILURES_BEFORE_LOCKOUT - 1) {
            assertEquals(DesktopVault.ChangeResult.WrongPassword, vault.windowsAccount.enable(randomPasswordText()))
        }
        assertTrue(vault.windowsAccount.enable(randomPasswordText()) is DesktopVault.ChangeResult.LockedOut)
        assertNull(slotOnDisk())
    }

    @Test
    fun `turning it on is refused while locked out`() {
        vault.setup(pw, "Laptop")
        repeat(LockoutPolicy.FAILURES_BEFORE_LOCKOUT) { vault.windowsAccount.enable(randomPasswordText()) }
        assertTrue(vault.windowsAccount.enable(pw) is DesktopVault.ChangeResult.LockedOut)
        assertNull(slotOnDisk())
    }

    @Test
    fun `turning it off removes the slot without a password, also while locked`() {
        vault.setup(pw, "Laptop", rememberOnWindows = true)
        session.lock(LockReason.USER)
        vault.windowsAccount.disable()
        assertNull(slotOnDisk())
        assertFalse(prev.exists())
        assertFalse(vault.windowsAccount.isEnabled())
        assertEquals(DesktopVault.UnlockResult.WindowsAccountNotEnabled, vault.windowsAccount.unlock())
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.unlock(pw))
    }

    @Test
    fun `a password change keeps the option`() {
        vault.setup(pw, "Laptop", rememberOnWindows = true)
        val newPw = randomPasswordText()
        assertEquals(DesktopVault.ChangeResult.Changed, vault.changePassword(pw, newPw))
        assertNotNull(slotOnDisk())
        session.lock(LockReason.USER)
        assertEquals(DesktopVault.UnlockResult.Unlocked, vault.windowsAccount.unlock())
    }

    @Test
    fun `a lock while Windows unwraps the key keeps the app locked`() {
        vault.setup(pw, "Laptop", rememberOnWindows = true)
        session.lock(LockReason.USER)
        val locking = object : WindowsAccountKey by account {
            override fun unprotect(blob: ByteArray): ByteArray {
                session.lock(LockReason.SLEEP)
                return account.unprotect(blob)
            }
        }
        val v =
            DesktopVault(instanceLock, session, clock, TEST_KDF, OutboxOptions(sodium = sodium), accountKey = locking)
        assertEquals(DesktopVault.UnlockResult.Cancelled, v.windowsAccount.unlock())
        assertEquals(SessionState.LOCKED, session.state.value)
    }
}
