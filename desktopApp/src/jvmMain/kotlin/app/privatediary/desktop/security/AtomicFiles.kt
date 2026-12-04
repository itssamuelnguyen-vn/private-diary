package app.privatediary.desktop.security

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * The file-system steps of an atomic write, one call each, so tests can stop the "process" between any two of them
 * and check what a crash at that point leaves on disk.
 */
interface FileOps {
    /** Creates or truncates [file], writes [bytes] and fsyncs it. */
    fun writeSynced(file: Path, bytes: ByteArray)

    /** Renames [from] to [to] atomically, replacing [to] if it exists. */
    fun moveReplacing(from: Path, to: Path)

    /** Deletes [file] if it exists. */
    fun delete(file: Path)

    /** Makes renames in [dir] durable where the platform allows it (not on Windows). */
    fun syncDirectory(dir: Path)

    companion object {
        val SYSTEM: FileOps = SystemFileOps
    }
}

private object SystemFileOps : FileOps {
    override fun writeSynced(file: Path, bytes: ByteArray) {
        FileChannel.open(
            file,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING,
        ).use { channel ->
            val buffer = java.nio.ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
    }

    override fun moveReplacing(from: Path, to: Path) {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    override fun delete(file: Path) {
        Files.deleteIfExists(file)
    }

    override fun syncDirectory(dir: Path) {
        try {
            FileChannel.open(dir, StandardOpenOption.READ).use { it.force(true) }
        } catch (ignored: IOException) {
            // No directory fsync on this platform (Windows); the file data itself was fsynced.
        }
    }
}

/**
 * Atomic replacement of a whole file (SPEC 5.3): `<name>.tmp` → fsync → rename over `<name>` → fsync dir. A crash at
 * any step leaves either the old file or the new one, plus at worst a stale `.tmp` that the owner deletes. There is
 * no `.prev`: the outbox index must not keep the keys of destroyed drafts anywhere (crypto-shredding).
 */
object AtomicFiles {
    const val TMP_SUFFIX: String = ".tmp"

    /** Writes [bytes] to [target] atomically. Throws `IOException`; the old [target] is then untouched. */
    fun write(target: Path, bytes: ByteArray, ops: FileOps = FileOps.SYSTEM) {
        val tmp = tmpOf(target)
        ops.writeSynced(tmp, bytes)
        ops.moveReplacing(tmp, target)
        ops.syncDirectory(target.toAbsolutePath().parent)
    }

    fun tmpOf(target: Path): Path = target.resolveSibling(target.fileName.toString() + TMP_SUFFIX)

    /**
     * The whole of [file], or null if it is larger than [maxBytes] (checked before and while reading, so a file that
     * grows cannot make it allocate more). Throws `IOException` (including `NoSuchFileException`).
     */
    fun readBounded(file: Path, maxBytes: Int): ByteArray? {
        val size = Files.size(file)
        if (size > maxBytes) return null
        val buffer = ByteArray(size.toInt())
        Files.newInputStream(file).use { input ->
            var total = 0
            while (total < buffer.size) {
                val n = input.read(buffer, total, buffer.size - total)
                if (n < 0) break
                total += n
            }
            if (total != buffer.size || input.read() >= 0) {
                buffer.fill(0)
                throw IOException("File changed while it was read")
            }
        }
        return buffer
    }
}
