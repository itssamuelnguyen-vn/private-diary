package app.privatediary.desktop.security.windows

import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.security.WindowsAccountKeyException
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import java.util.concurrent.Executor
import kotlin.io.path.deleteRecursively
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

/** SPEC 5.1 step 4, 6.5: real DPAPI of the Windows account running the test. */
class WindowsDpapiTest {
    private val dpapi = WindowsDpapi()

    @BeforeTest
    fun onlyOnWindows() = assumeWindows()

    @Test
    fun `protect then unprotect gives the secret back, and the blob does not contain it`() {
        val secret = sodium.randomBytes(32)
        val blob = dpapi.protect(secret)
        assertFalse(blob.toList().windowed(secret.size).any { it == secret.toList() })
        assertContentEquals(secret, dpapi.unprotect(blob))
    }

    @Test
    fun `two protections of the same secret differ`() {
        val secret = sodium.randomBytes(32)
        assertFalse(dpapi.protect(secret).contentEquals(dpapi.protect(secret)))
    }

    @Test
    fun `a modified blob is refused with a Win32 error code`() {
        val blob = dpapi.protect(sodium.randomBytes(32))
        blob[blob.size - 1] = (blob[blob.size - 1].toInt() xor 1).toByte()
        val e = assertFailsWith<WindowsAccountKeyException> { dpapi.unprotect(blob) }
        assertNotEquals(0, e.errorCode)
    }

    @Test
    fun `random bytes are not a blob`() {
        assertFailsWith<WindowsAccountKeyException> { dpapi.unprotect(sodium.randomBytes(200)) }
    }

    @OptIn(kotlin.io.path.ExperimentalPathApi::class)
    @Test
    fun `the vault opens with the real Windows account after setup with the option on`() {
        val base = tempDir()
        val lock = DataDirectory.locate(mapOf("LOCALAPPDATA" to base.toString())).acquireInstanceLock()
        try {
            val session = DesktopSession(cleanupExecutor = Executor { it.run() })
            val vault = DesktopVault(
                lock, session, kdfParams = TEST_KDF, options = OutboxOptions(sodium = sodium), accountKey = dpapi,
            )
            vault.setup(randomPasswordText(), "Laptop", rememberOnWindows = true)
            session.lock(LockReason.USER)
            assertEquals(DesktopVault.UnlockResult.Unlocked, vault.windowsAccount.unlock())
        } finally {
            lock.close()
            base.deleteRecursively()
        }
    }
}
