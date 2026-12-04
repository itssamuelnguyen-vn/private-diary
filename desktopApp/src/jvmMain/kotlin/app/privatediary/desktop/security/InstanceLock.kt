package app.privatediary.desktop.security

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Path

/**
 * The exclusive `instance.lock` of the data directory [root] (SPEC 5.5), held by this process. Only
 * [DataDirectory.acquireInstanceLock] makes one, and [DesktopVault] takes one instead of a bare path, so nothing can
 * read or write the keyfile or the outbox of a directory this process does not hold. The operating system releases
 * it when the process ends, even on a crash; [close] releases it on exit.
 */
class InstanceLock internal constructor(
    val root: Path,
    private val lock: FileLock,
    private val channel: FileChannel,
) : AutoCloseable {
    /** False once [close] ran (or the channel closed). */
    val isHeld: Boolean get() = lock.isValid

    /** Throws [DataDirectoryException.NotLocked] when the lock is no longer held. */
    fun ensureHeld() {
        if (!isHeld) throw DataDirectoryException.NotLocked()
    }

    override fun close() {
        if (lock.isValid) lock.release()
        channel.close()
    }

    override fun toString(): String = "InstanceLock(held=$isHeld)"
}
