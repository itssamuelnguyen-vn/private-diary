package app.privatediary.shared.container

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException

/**
 * The encrypted file as the readers get it, remembering whether IT failed. `java.util.zip` throws [ZipException]
 * (bad deflate data, wrong CRC or size) and [EOFException] (archive cut inside an entry) from `read()` as well as from
 * `getNextEntry()`; those are a bad archive, but a real I/O error of the source (disk, SAF) must stay what it is.
 */
internal class ArchiveSource(private val input: InputStream) : InputStream() {
    private var failed = false

    override fun read(): Int = guard { input.read() }

    override fun read(b: ByteArray, off: Int, len: Int): Int = guard { input.read(b, off, len) }

    override fun close() = input.close()

    private inline fun <T> guard(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        failed = true
        throw e
    }

    /**
     * Runs [block], which reads the archive inside the decrypted stream. A [ZipException] or [EOFException] that did
     * not come from this source becomes [ContainerErrors.badArchive] (cause kept); everything else passes unchanged.
     */
    inline fun <T> zipErrorsAsBadArchive(errors: ContainerErrors, block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        if (failedReading() || (e !is ZipException && e !is EOFException)) throw e
        throw errors.badArchive("Malformed archive", e)
    }

    fun failedReading(): Boolean = failed
}
