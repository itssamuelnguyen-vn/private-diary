package app.privatediary.desktop.security

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.outbox.content
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import app.privatediary.shared.crypto.SodiumPrimitives
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * File operations that hold the first write of `index.bin.tmp` after [armed] until [release]: the old outbox is then
 * between its new draft file and its index, as a slow disk would leave it.
 */
private class HeldIndexWrite : FileOps by FileOps.SYSTEM {
    @Volatile
    var armed = false
    val held = CountDownLatch(1)
    val release = CountDownLatch(1)

    override fun writeSynced(file: Path, bytes: ByteArray) {
        if (armed && file.fileName.toString() == "index.bin.tmp") {
            armed = false
            held.countDown()
            release.await()
        }
        FileOps.SYSTEM.writeSynced(file, bytes)
    }
}

/** libsodium that counts Argon2id calls. */
private class CountingArgon(private val inner: SodiumPrimitives = sodium) : SodiumPrimitives by inner {
    @Volatile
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
 * SPEC 5.5 / 6.6: an unlock right after a lock waits until the lock's cleanup (save, close the outbox, wipe) is done,
 * with the real asynchronous cleanup thread; and an unlock while unlocked opens nothing.
 * Review phase-5b #1 (git history, 623a99b).
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DesktopRelockTest {
    private val base: Path = tempDir()
    private val dataDirectory = DataDirectory.locate(mapOf("LOCALAPPDATA" to base.toString()))
    private val instanceLock = dataDirectory.acquireInstanceLock()
    private val clock = FakeClock()
    private val pw = randomPasswordText()
    private val runner = Executors.newSingleThreadExecutor()
    private val counting = CountingArgon()

    @AfterTest
    fun cleanUp() {
        runner.shutdownNow()
        instanceLock.close()
        base.deleteRecursively()
    }

    @Test
    fun `an unlock right after a lock waits for the old outbox to finish saving`() {
        val ops = HeldIndexWrite()
        // A long save timeout: the unlock comes while the save step is still allowed to run.
        val session = DesktopSession(saveTimeoutMs = 60_000)
        val vault = DesktopVault(instanceLock, session, clock, TEST_KDF, OutboxOptions(sodium = sodium, files = ops))
        vault.setup(pw, "Laptop")
        session.addSaveStep { it.newDraft(content(title = "lưu lúc khoá")) }
        ops.armed = true
        session.lock(LockReason.USER)
        assertTrue(ops.held.await(10, TimeUnit.SECONDS), "the save step never reached the index write")

        val unlock = runner.submit<DesktopVault.UnlockResult> { vault.unlock(pw) }
        try {
            unlock.get(1, TimeUnit.SECONDS) // with the bug, the unlock is done while the old outbox still writes
        } catch (expected: TimeoutException) {
            // Waiting for the cleanup: the right behaviour.
        }
        ops.release.countDown()

        assertEquals(DesktopVault.UnlockResult.Unlocked, unlock.get(30, TimeUnit.SECONDS))
        assertTrue(session.awaitCleanup(10_000))
        val drafts = session.withOutbox { it.list() }
        assertEquals(listOf("lưu lúc khoá"), drafts.map { it.title })
        assertFalse(drafts.any { it.damaged })
    }

    @Test
    fun `an unlock while unlocked counts no attempt, runs no KDF and opens no second outbox`() {
        val ops = HeldIndexWrite()
        val session = DesktopSession()
        val vault =
            DesktopVault(instanceLock, session, clock, TEST_KDF, OutboxOptions(sodium = counting, files = ops))
        vault.setup(pw, "Laptop")
        val live = session.withOutbox { it }
        // A draft file whose index write is still in flight in the live outbox: a second open would delete it.
        ops.armed = true
        val write = runner.submit<String> { live.newDraft(content(title = "đang ghi")).itemId }
        assertTrue(ops.held.await(10, TimeUnit.SECONDS))
        val calls = counting.argonCalls

        assertEquals(DesktopVault.UnlockResult.AlreadyUnlocked, vault.unlock(pw))
        assertEquals(DesktopVault.UnlockResult.AlreadyUnlocked, vault.createEmptyOutbox(pw, "Laptop"))
        assertEquals(calls, counting.argonCalls)

        ops.release.countDown()
        val id = write.get(10, TimeUnit.SECONDS)
        assertEquals("đang ghi", session.withOutbox { it.load(id).content.title })
        assertFalse(session.withOutbox { store -> store.list().any { it.damaged } })
    }
}
