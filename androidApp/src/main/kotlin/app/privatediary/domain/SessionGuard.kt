package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job

/**
 * Stops a backup or a restore at once when the app locks (the lock generation changes) or the coroutine is cancelled
 * (review 4b-2 #3): checked at every read and write of the document, so nothing is written, read or decrypted after
 * it. Throws [SessionLockedException] or [CancellationException] from [check].
 */
internal class SessionGuard(private val session: SessionManager, private val job: Job?) {
    private val generation = session.lockGeneration()

    fun check() {
        if (job != null && !job.isActive) throw CancellationException("The backup was cancelled")
        if (session.lockGeneration() != generation || session.state.value != SessionState.Unlocked) {
            throw SessionLockedException()
        }
    }
}

/** [check] runs before every write: it throws to stop the work (lock, cancellation, deadline). */
internal class GuardedOutput(private val out: OutputStream, private val check: () -> Unit) : OutputStream() {
    override fun write(b: Int) {
        check()
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check()
        out.write(b, off, len)
    }

    override fun flush() = out.flush()

    override fun close() = out.close()
}

/** [check] runs before every read: it throws to stop the work (lock, cancellation, deadline). */
internal class GuardedInput(private val input: InputStream, private val check: () -> Unit) : InputStream() {
    override fun read(): Int {
        check()
        return input.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        check()
        return input.read(b, off, len)
    }

    override fun close() = input.close()
}
