package app.privatediary.desktop.ui

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.FakeWindowsAccountKey
import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.FailedAttempts
import app.privatediary.desktop.security.InstanceLock
import app.privatediary.desktop.security.SensitiveClipboard
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import java.nio.file.Path
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import kotlin.io.path.deleteRecursively

/** Records what the app put on the clipboard (stands in for the Windows clipboard). */
internal class FakeSensitiveClipboard : SensitiveClipboard {
    val copies = CopyOnWriteArrayList<String>()
    var clears = 0

    override fun copy(text: String): Boolean {
        copies += text
        return true
    }

    override fun clearIfOurs() {
        clears++
    }
}

/**
 * A desktop app on a temporary data directory with the minimum KDF parameters: the real vault, outbox and session
 * (cleanup run on the locking thread), a fake clock, clipboard and Windows account.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
internal class TestDesktop(oneDrive: Boolean = false) : AutoCloseable {
    val base: Path = tempDir("pd-ui-test")
    private val variables = buildMap {
        put("LOCALAPPDATA", base.toString())
        if (oneDrive) put("OneDrive", base.toString())
    }
    val dataDirectory: DataDirectory = DataDirectory.locate(variables)
    val session = DesktopSession(cleanupExecutor = Executor { it.run() })
    val clock = FakeClock()
    val clipboard = FakeSensitiveClipboard()
    val account = FakeWindowsAccountKey()
    private val locks = mutableListOf<InstanceLock>()

    val env = AppEnvironment(
        dataDirectory = dataDirectory,
        session = session,
        vaultFactory = { lock ->
            locks += lock
            DesktopVault(lock, session, clock, TEST_KDF, OutboxOptions(sodium = sodium), accountKey = account)
        },
        clipboard = clipboard,
        clock = clock,
        defaultDeviceName = "Laptop thử",
        zone = { ZoneOffset.ofHours(7) },
        today = { LocalDate.of(2026, 12, 4) },
    )

    /** A vault already set up with [password] and unlocked (for view-model tests). */
    fun unlockedVault(password: String): DesktopVault {
        val vault = env.vaultFactory(dataDirectory.acquireInstanceLock())
        vault.setup(password, "Laptop thử")
        return vault
    }

    /** Failed password attempts counted on disk (attempts.json), read fresh each time. */
    fun vaultFailures(): Int = FailedAttempts(dataDirectory.root.resolve(FailedAttempts.FILE_NAME), clock).failures()

    override fun close() {
        locks.forEach { it.close() }
        base.deleteRecursively()
    }
}
