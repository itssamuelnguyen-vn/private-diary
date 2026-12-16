package app.privatediary.domain

import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.CryptoException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The note "everything is being deleted" (SPEC 4.1, 4.15): an empty file in [directory]. Its presence alone never
 * deletes anything: see [StartupCheck.route].
 */
class WipeMarker(private val directory: File) {
    private val file = File(directory, FILE_NAME)

    fun exists(): Boolean = file.exists()

    /** Returns once the note is durably on disk. */
    fun set() {
        FileOutputStream(file).use { it.fd.sync() }
        syncDirectory()
    }

    fun clear() {
        if (file.exists() && !file.delete()) throw IOException("Wipe marker not deleted")
        syncDirectory()
    }

    private fun syncDirectory() {
        try {
            FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (ignored: IOException) {
            // No directory fsync on this platform (the JVM tests on Windows).
        }
    }

    companion object {
        const val FILE_NAME = "wipe_pending"
    }
}

/** What the app keeps outside the keyfile, the database and the photos (production: AndroidWipe). */
interface OutsideData {
    /** Makes room on a full phone, for the marker. */
    fun dropCache()

    /** Cancels all background work (automatic backup, reminder), waits for a running backup to stop, drops its key. */
    suspend fun stopWork()

    /** Removes every setting, file, notification and permission left, so that the app is as after installing it. */
    suspend fun clear()
}

/**
 * "Delete all data" (SPEC 4.15), and the same after 20 wrong passwords if the user turned that on (SPEC 4.2).
 *
 * The order makes it safe to be cut short anywhere:
 * 1. the lock (editors saved, database closed, DEK wiped), then the [WipeMarker];
 * 2. the keyfile. Up to here nothing is lost: any failure ends as [State.Refused] and the diary opens as before;
 * 3. from here on nothing can open the diary. Everything else goes, then the marker. Cut short, the next start of the
 *    app finds the marker WITHOUT a keyfile and goes on ([finish]); a keyfile that is still there always wins.
 *
 * One instance per process: it forgets the marker of a wipe that never began when it is made, before another can begin.
 * Runs in [scope], the app's own: leaving the screen does not stop it. Backup files in folders the user chose are not
 * touched.
 */
class WipeDiary(
    private val session: SessionManager,
    private val keyfiles: KeyfileGateway,
    private val startup: StartupCheck,
    private val autosave: AutosaveRegistry,
    private val marker: WipeMarker,
    private val outside: OutsideData,
    private val scope: CoroutineScope,
) {
    sealed interface State {
        data object Idle : State

        /** Asked for; the diary is being closed, and the screens still lead to the lock screen. */
        data object Starting : State

        data object Running : State

        /** Nothing was deleted; [code] names the failure only ([errorCodeOf]). */
        data class Refused(val code: String) : State

        /** The diary is gone, but something could not be removed yet: [finish] goes on. */
        data class Unfinished(val code: String) : State

        data object Finished : State
    }

    private val busy = AtomicBoolean(false)
    private val mutable = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutable.asStateFlow()

    /** The lock screen offers nothing meanwhile, above all no fingerprint prompt by itself (review phase-3e-1 #4). */
    val inProgress: Boolean get() = mutable.value.let { it == State.Starting || it == State.Running }

    init {
        startup.forgetStaleWipe()
    }

    /** The user chose to, and just typed the password again. A [proof] already used (a double tap) does nothing. */
    fun deleteEverything(proof: Reauthenticated) {
        if (proof.consume()) run(::begin)
    }

    /** Only for [FailureWipe]. */
    internal fun afterTooManyFailures() = run(::begin)

    /** Goes on with what was cut short, or failed. Deletes nothing while there is a keyfile, or without the marker. */
    fun finish() = run {
        mutable.value = State.Running
        if (startup.route() == StartRoute.FINISH_WIPE) {
            complete()
        } else {
            startup.forgetStaleWipe()
            mutable.value = State.Finished
        }
    }

    /** The screens have followed [State.Finished]. */
    fun acknowledge() {
        mutable.compareAndSet(State.Finished, State.Idle)
    }

    /** Why nothing was deleted, once, for the lock screen to say. */
    fun takeRefused(): String? {
        val refused = mutable.value as? State.Refused ?: return null
        mutable.compareAndSet(refused, State.Idle)
        return refused.code
    }

    private fun run(block: suspend () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        scope.launch {
            try {
                block()
            } finally {
                busy.set(false)
            }
        }
    }

    private suspend fun begin() {
        mutable.value = State.Starting
        try {
            // First: whatever fails from here on, the lock screen is shown for a diary that is locked.
            lockAndClose()
            setMarker()
            // After the lock, so that its listeners have cleared the screens before the app leaves them.
            mutable.value = State.Running
            keyfiles.delete()
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // reported: the keyfile decides
            if (keyfiles.exists()) {
                refuse(e)
                return
            }
        }
        complete()
    }

    private fun setMarker() = try {
        marker.set()
    } catch (expected: IOException) {
        outside.dropCache() // a full phone must not keep the user from deleting
        marker.set()
    }

    private fun refuse(cause: Exception) {
        try {
            marker.clear()
        } catch (ignored: IOException) {
            // Harmless: with a keyfile the next start removes the marker and deletes nothing.
        }
        mutable.value = State.Refused(errorCodeOf(cause))
    }

    /** Everything but the keyfile, which is gone. Each step can run again. */
    private suspend fun complete() {
        mutable.value = try {
            check(!keyfiles.exists()) { "A keyfile exists: the diary can still be opened" }
            // Again: an unlock that had read the keyfile before it went must not open the database now.
            lockAndClose()
            autosave.discardAll()
            outside.stopWork()
            startup.wipeOrphanedData()
            outside.clear()
            marker.clear()
            State.Finished
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // reported: the marker stays, finish() goes on
            State.Unfinished(errorCodeOf(e))
        }
    }

    private fun lockAndClose() {
        session.lock()
        if (!session.awaitCleanup(CLOSE_WAIT_MS)) throw IOException("The database did not close")
    }

    private companion object {
        const val CLOSE_WAIT_MS = 10_000L
    }
}

/**
 * "Delete all data after 20 wrong passwords" (SPEC 4.2), off by default. Asked only by the lock screen's password
 * check ([UnlockInteractor.unlockWithPassword]): a wrong password typed inside the app counts like any other, but
 * never starts this. A correct password, or a check that was cut short, never does either.
 */
class FailureWipe(
    private val enabled: suspend () -> Boolean,
    private val failures: suspend () -> Int,
    private val wipe: () -> Unit,
) {
    /** A password of the lock screen was wrong, and is already counted. True: everything is being deleted. */
    suspend fun afterWrongPassword(): Boolean {
        val due = enabled() && failures() >= FAILURES
        if (due) wipe()
        return due
    }

    companion object {
        const val FAILURES = 20
    }
}
