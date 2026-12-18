package app.privatediary.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.FakeWindowsAccountKey
import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.outbox.OutboxExporter
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.outbox.OutboxStore
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.DesktopSession
import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.security.FailedAttempts
import app.privatediary.desktop.security.FileOps
import app.privatediary.desktop.security.InstanceLock
import app.privatediary.desktop.security.SensitiveClipboard
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import java.io.IOException
import java.nio.file.Path
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import kotlin.io.path.deleteRecursively
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler

/** Records what the app put on the clipboard (stands in for the Windows clipboard). */
internal class FakeSensitiveClipboard : SensitiveClipboard {
    val copies = CopyOnWriteArrayList<String>()
    var clears = 0

    /** When true, every copy fails (review 7e-D L6). */
    @Volatile
    var failing = false

    override fun copy(text: String): Boolean {
        if (failing) return false
        copies += text
        return true
    }

    override fun clearIfOurs() {
        clears++
    }
}

/**
 * The real file steps, except: writes into the outbox folder fail with `IOException` while [failing]; deletes there
 * fail with `IOException` while [failingDeletes]; writes of `index.bin` throw what [indexWriteError] makes, if set;
 * moves onto `attempts.json` throw what [attemptsMoveError] makes, if set (another program holds the counter file);
 * writes there wait [slowWritesMs] first.
 */
internal class FlakyOutboxFiles : FileOps {
    @Volatile
    var failing = false

    @Volatile
    var failingDeletes = false

    @Volatile
    var indexWriteError: (() -> Throwable)? = null

    @Volatile
    var attemptsMoveError: (() -> Throwable)? = null

    /** Each write into the outbox folder first waits this long (a slow or busy disk). */
    @Volatile
    var slowWritesMs = 0L

    private fun inOutbox(file: Path) = file.any { it.toString() == OutboxStore.DIR_NAME }

    private fun waitLikeASlowDisk() {
        try {
            Thread.sleep(slowWritesMs)
        } catch (expected: InterruptedException) {
            // As a real write does when its thread is interrupted (the lock's save past its time).
            Thread.currentThread().interrupt()
            throw java.nio.channels.ClosedByInterruptException()
        }
    }

    override fun writeSynced(file: Path, bytes: ByteArray) {
        if (failing && inOutbox(file)) throw IOException("test: disk full")
        if (slowWritesMs > 0 && inOutbox(file)) waitLikeASlowDisk()
        indexWriteError?.takeIf { file.fileName.toString().startsWith("index.bin") }?.let { throw it() }
        FileOps.SYSTEM.writeSynced(file, bytes)
    }

    override fun moveReplacing(from: Path, to: Path) {
        attemptsMoveError?.takeIf { to.fileName.toString() == FailedAttempts.FILE_NAME }?.let { throw it() }
        FileOps.SYSTEM.moveReplacing(from, to)
    }

    override fun delete(file: Path) {
        if (failingDeletes && inOutbox(file)) throw IOException("test: file in use")
        FileOps.SYSTEM.delete(file)
    }

    override fun syncDirectory(dir: Path) = FileOps.SYSTEM.syncDirectory(dir)
}

/**
 * A desktop app on a temporary data directory with the minimum KDF parameters: the real vault, outbox and session
 * (cleanup run on the locking thread, or on the session's own cleanup thread with [asyncCleanup], as in the app),
 * a fake clock, clipboard and Windows account. [files] can make outbox writes fail.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
internal class TestDesktop(oneDrive: Boolean = false, asyncCleanup: Boolean = false) : AutoCloseable {
    val base: Path = tempDir("pd-ui-test")
    private val variables = buildMap {
        put("LOCALAPPDATA", base.toString())
        if (oneDrive) put("OneDrive", base.toString())
    }
    val dataDirectory: DataDirectory = DataDirectory.locate(variables)
    val session = if (asyncCleanup) DesktopSession() else DesktopSession(cleanupExecutor = Executor { it.run() })
    val files = FlakyOutboxFiles()
    val clock = FakeClock()
    val clipboard = FakeSensitiveClipboard()
    val account = FakeWindowsAccountKey()
    private val locks = mutableListOf<InstanceLock>()

    val env = AppEnvironment(
        dataDirectory = dataDirectory,
        session = session,
        vaultFactory = { lock ->
            locks += lock
            val options = OutboxOptions(sodium = sodium, files = files)
            DesktopVault(lock, session, clock, TEST_KDF, options, accountKey = account, attemptsRetrySleep = {})
        },
        clipboard = clipboard,
        clock = clock,
        defaultDeviceName = "Laptop thử",
        // Light Argon2id for the export flows (BACKLOG: ExportFlowTest timed out under a full check while 256 MiB
        // Argon2id ran). The app itself always uses OutboxExporter.DEFAULT_PARAMS (OutboxExportTest checks it).
        exporter = OutboxExporter(sodium = sodium, transferParams = TEST_KDF),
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

/**
 * An IO dispatcher whose tasks run only when the test says so, in any order: a test can keep one background step (a
 * discard) waiting while the others go on. Use with a test dispatcher on [scheduler] for the screen's own scope.
 */
internal class ManualIo(private val scheduler: TestCoroutineScheduler) : Executor {
    private val tasks = ArrayList<Runnable>()
    val dispatcher: CoroutineDispatcher = asCoroutineDispatcher()

    override fun execute(command: Runnable) {
        synchronized(tasks) { tasks += command }
    }

    /** Runs the screen, then one IO task; what follows it on the screen has not run yet when this returns. */
    fun step() {
        scheduler.runCurrent()
        synchronized(tasks) { tasks.removeFirstOrNull() }?.run()
    }

    /** Runs the screen and IO work until both are idle, leaving the first [held] IO tasks (oldest first) waiting. */
    fun settle(held: Int = 0) {
        while (true) {
            scheduler.runCurrent()
            val next = synchronized(tasks) { if (tasks.size > held) tasks.removeAt(held) else null } ?: return
            next.run()
        }
    }
}

/** The fill colour of a button: one pixel at the middle of its left edge, inside its padding (no text there). */
internal fun SemanticsNodeInteraction.fillColor(): Color {
    val pixels = captureToImage().toPixelMap()
    return pixels[FILL_PROBE_X, pixels.height / 2]
}

private const val FILL_PROBE_X = 6
