package app.privatediary.shared.container

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.SecretStream
import app.privatediary.shared.crypto.SecretStreamDecryptor
import app.privatediary.shared.crypto.SecretStreamEncryptor
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * The encrypted envelope shared by `.pdbak` (SPEC 7.2) and `.pdpkg` (SPEC 5.4, magic "PDPK"):
 *
 * ```
 * magic 4 B | version u16 BE | hdr_len u32 BE | header JSON | secretstream header 24 B | chunks (≤ 64 KiB + 17 B)
 * ```
 * The whole prefix (magic .. header JSON) is the AD of the first chunk, so no byte of it can change. Only the
 * header JSON (how the stream key is wrapped) differs between the two formats. Failures are reported through
 * [ContainerErrors], so each format throws its own exception type.
 */
internal class ContainerFormat(val magic: String, val version: Int) {
    init {
        require(magic.length == MAGIC_BYTES) { "magic is 4 ASCII characters" }
    }

    companion object {
        const val MAGIC_BYTES = 4
        const val PREFIX_BYTES = MAGIC_BYTES + 2 + 4

        val PDBAK = ContainerFormat("PDBK", 1)
        val PDPKG = ContainerFormat("PDPK", 1)
    }
}

/** The prefix as read: [ad] is every byte of it (the AD of the first chunk), [headerJson] its JSON part. */
internal class ContainerPrefix(val version: Int, val headerJson: ByteArray, val ad: ByteArray)

private const val BYTE_MASK = 0xFF
private const val SHIFT_8 = 8
private const val SHIFT_16 = 16
private const val SHIFT_24 = 24

internal object ContainerCodec {
    /** Writes the prefix and returns it (the AD of the first chunk). */
    fun writePrefix(out: OutputStream, format: ContainerFormat, headerJson: ByteArray): ByteArray {
        val len = headerJson.size
        val prefix = format.magic.encodeToByteArray() +
            byteArrayOf((format.version ushr SHIFT_8).toByte(), format.version.toByte()) +
            byteArrayOf(
                (len ushr SHIFT_24).toByte(), (len ushr SHIFT_16).toByte(), (len ushr SHIFT_8).toByte(), len.toByte(),
            ) + headerJson
        out.write(prefix)
        return prefix
    }

    /**
     * Reads and checks the prefix: magic, a version this app knows ("newer version" above it, "corrupted" below 1), a
     * header length within [maxHeaderBytes] checked BEFORE the header is read or allocated.
     */
    fun readPrefix(
        input: InputStream,
        format: ContainerFormat,
        maxHeaderBytes: Int,
        errors: ContainerErrors,
    ): ContainerPrefix {
        val fixed = readExactly(input, ContainerFormat.PREFIX_BYTES) ?: ByteArray(0)
        val magic = format.magic.encodeToByteArray()
        ensureThat(fixed.size == ContainerFormat.PREFIX_BYTES && fixed.copyOf(magic.size).contentEquals(magic)) {
            errors.notThisFormat()
        }
        val version = ((fixed[4].toInt() and BYTE_MASK) shl SHIFT_8) or (fixed[5].toInt() and BYTE_MASK)
        // Versions start at 1: a lower one is damage, not a file from a newer app (no update would help).
        ensureThat(version >= 1) { errors.corrupted("Unknown format version") }
        ensureThat(version == format.version) { errors.newerVersion(version) }
        val len = ((fixed[6].toLong() and 0xFFL) shl SHIFT_24) or ((fixed[7].toLong() and 0xFFL) shl SHIFT_16) or
            ((fixed[8].toLong() and 0xFFL) shl SHIFT_8) or (fixed[9].toLong() and 0xFFL)
        ensureThat(len <= maxHeaderBytes) { errors.headerTooLarge() }
        val json = readExactly(input, len.toInt()) ?: throw errors.corrupted("Truncated header")
        return ContainerPrefix(version, json, fixed + json)
    }

    /** Exactly [n] bytes, or null at end of input before that. */
    fun readExactly(input: InputStream, n: Int): ByteArray? {
        val out = ByteArray(n)
        return try {
            DataInputStream(input).readFully(out)
            out
        } catch (expectedShort: EOFException) {
            null
        }
    }
}

/**
 * Encrypts what is written into secretstream chunks of exactly 64 KiB (the last one shorter, possibly empty, with
 * TAG_FINAL). [finish] writes the final chunk; it does not close [out]. Plaintext stays in one 64 KiB buffer,
 * wiped after every chunk: nothing is ever written to disk in clear.
 */
internal class EncryptingOutputStream(
    private val out: OutputStream,
    key: ByteArray,
    private var firstAd: ByteArray?,
    sodium: SodiumPrimitives,
) : OutputStream() {
    private val encryptor = SecretStreamEncryptor(key, sodium)
    private val buffer = ByteArray(SecretStream.CHUNK_BYTES)
    private var filled = 0
    private var finished = false

    init {
        out.write(encryptor.header)
    }

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(!finished) { "already finished" }
        var pos = off
        var left = len
        while (left > 0) {
            if (filled == buffer.size) pushChunk(isFinal = false)
            val n = minOf(left, buffer.size - filled)
            System.arraycopy(b, pos, buffer, filled, n)
            filled += n
            pos += n
            left -= n
        }
    }

    /** Writes the TAG_FINAL chunk with what is buffered (a full chunk if the data ended on a chunk boundary). */
    fun finish() {
        if (finished) return
        pushChunk(isFinal = true)
        finished = true
        encryptor.close()
        buffer.wipe()
    }

    private fun pushChunk(isFinal: Boolean) {
        val chunk = buffer.copyOf(filled)
        try {
            out.write(encryptor.push(chunk, isFinal, firstAd))
        } finally {
            chunk.wipe()
            buffer.wipe()
        }
        firstAd = null
        filled = 0
    }

    /**
     * Gives up without a final chunk (the output is not a valid file and must be discarded): wipes the buffered
     * plaintext and the stream state. Does nothing after [finish]. Writers call it in `finally`.
     */
    fun abandon() {
        if (finished) return
        finished = true
        buffer.wipe()
        encryptor.close()
    }

    /** Never closes [out] and never finishes the stream (closing the ZIP on top must not end it): see [finish]. */
    override fun close() = Unit
}

/**
 * Decrypts chunk by chunk. Reaching the end of input before TAG_FINAL, any byte after it, a modified, reordered or
 * duplicated chunk: [ContainerErrors.corrupted]. Returns -1 only after TAG_FINAL authenticated AND the input ended.
 *
 * Data comes out before the end is authenticated (streaming): callers must treat it as provisional until this
 * stream returned -1 (SPEC 6.7). The readers only call `commit` after that.
 */
internal class DecryptingInputStream(
    private val input: InputStream,
    key: ByteArray,
    private var firstAd: ByteArray?,
    sodium: SodiumPrimitives,
    private val errors: ContainerErrors,
) : InputStream() {
    private val decryptor: SecretStreamDecryptor
    private var chunk = ByteArray(0)
    private var pos = 0
    private var ended = false

    init {
        val header = ContainerCodec.readExactly(input, SecretStream.HEADER_BYTES)
            ?: throw errors.corrupted("Truncated stream header")
        decryptor = try {
            SecretStreamDecryptor(key, header, sodium)
        } catch (e: CryptoException) {
            throw errors.corrupted("Bad stream header", e)
        }
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and BYTE_MASK
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        while (len > 0 && pos == chunk.size && !ended) nextChunk()
        val n = minOf(len, chunk.size - pos)
        if (n > 0) {
            System.arraycopy(chunk, pos, b, off, n)
            pos += n
        }
        return if (n == 0 && len > 0) -1 else n
    }

    private fun nextChunk() {
        chunk.wipe()
        val frame = readFrame()
        ensureThat(frame.isNotEmpty()) { errors.corrupted("Truncated: no final chunk") }
        chunk = try {
            decryptor.pull(frame, firstAd)
        } catch (e: CryptoException) {
            throw errors.corrupted("Authentication failed", e)
        }
        firstAd = null
        pos = 0
        if (decryptor.isComplete) {
            ensureThat(input.read() == -1) { errors.corrupted("Data after the final chunk") }
            decryptor.close()
            ended = true
        }
    }

    /** Up to one full frame (64 KiB + 17 B); shorter only at the end of input. */
    private fun readFrame(): ByteArray {
        val buf = ByteArrayOutputStream(FRAME_BYTES)
        val tmp = ByteArray(FRAME_BYTES)
        var total = 0
        while (total < FRAME_BYTES) {
            val n = input.read(tmp, 0, FRAME_BYTES - total)
            if (n < 0) break
            buf.write(tmp, 0, n)
            total += n
        }
        return buf.toByteArray()
    }

    override fun close() {
        chunk.wipe()
        if (!ended) decryptor.close()
    }

    private companion object {
        const val FRAME_BYTES = SecretStream.CHUNK_BYTES + SecretStream.ABYTES
    }
}
