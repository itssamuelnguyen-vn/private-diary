package app.privatediary.shared.container

import app.privatediary.shared.crypto.wipe
import java.io.InputStream

/** Paths inside the archives of `.pdbak` (SPEC 7.1) and `.pdpkg` (SPEC 5.4). */
internal object ArchivePaths {
    /** Lower-case 8-4-4-4-12 hex: the ids of the app (UUIDv7, SPEC 3.1). */
    val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    /** Empty, absolute, Windows-style, drive letter, or a "." / ".." segment. */
    private val UNSAFE: List<(String) -> Boolean> = listOf(
        { it.isEmpty() },
        { it.startsWith("/") },
        { it.contains('\\') },
        { it.contains(':') },
        { n -> n.split('/').any { it == ".." || it == "." } },
    )

    fun requireSafe(name: String, errors: ContainerErrors) {
        ensureThat(UNSAFE.none { it(name) }) { errors.badArchive("Unsafe path in the archive") }
    }
}

/**
 * The order the writers use and the readers require (SPEC 7.1, 5.4): the files of [required], each exactly once and
 * in that order, then the attachments. A sink thus meets every foreign key in order (tags before the entries that
 * use them, entries before their attachments).
 */
internal class ArchiveOrder(private val required: List<String>, private val errors: ContainerErrors) {
    private var next = 0

    /** Checks [name] (an attachment when [isAttachment]) against the order. */
    fun check(name: String, isAttachment: Boolean) {
        if (isAttachment) {
            ensureThat(next == required.size) { errors.badArchive("Attachment before the other files") }
        } else {
            ensureThat(next < required.size && required[next] == name) { errors.badArchive("Files out of order") }
            next++
        }
    }
}

/** Counts every decompressed byte of the archive against [limit] (zip bomb guard on what is really read). */
internal class TotalBudget(private val limit: Long, private val errors: ContainerErrors) {
    private var used = 0L

    fun take(n: Int) {
        used += n
        if (used > limit) throw errors.tooLarge("archive")
    }
}

private const val READ_BLOCK = 64 * 1024

/**
 * Reads [input] to its end, refusing more than [limit] bytes AS THEY ARRIVE: memory grows in 64 KiB blocks with
 * what is really read, never by a size declared in the ZIP or the manifest (SPEC 7.1). The blocks are wiped.
 */
internal fun readBounded(
    input: InputStream,
    limit: Long,
    what: String,
    errors: ContainerErrors,
    budget: TotalBudget? = null,
): ByteArray {
    val blocks = mutableListOf<ByteArray>()
    var total = 0L
    try {
        while (true) {
            val block = ByteArray(READ_BLOCK)
            var full = false
            try {
                val filled = fillBlock(input, block) { n ->
                    total += n
                    budget?.take(n)
                    if (total > limit) throw errors.tooLarge(what)
                }
                full = filled == block.size
                blocks += if (full) block else block.copyOf(filled)
            } finally {
                // Kept whole, or copied out (last block), or a read error / limit stopped mid-block: wipe it.
                if (!full) block.wipe()
            }
            if (!full) break
        }
        val out = ByteArray(total.toInt())
        var pos = 0
        for (b in blocks) {
            b.copyInto(out, pos)
            pos += b.size
        }
        return out
    } finally {
        blocks.forEach { it.wipe() }
    }
}

/** Reads into [block] until it is full or the input ends; [counted] sees every read. Returns the bytes filled. */
private inline fun fillBlock(input: InputStream, block: ByteArray, counted: (Int) -> Unit): Int {
    var filled = 0
    while (filled < block.size) {
        val n = input.read(block, filled, block.size - filled)
        if (n < 0) break
        filled += n
        counted(n)
    }
    return filled
}

/**
 * Lines of a JSON Lines file (UTF-8, '\n'-terminated), each at most [maxLine] bytes, [maxTotal] for the file. A line
 * is held only while it is decoded: the caller wipes each returned line, and [wipe] clears the internal buffers once
 * the file is done (or failed). [fileWhat] and [lineWhat] name the limits in the error.
 */
internal class LineReader(
    private val input: InputStream,
    private val maxLine: Int,
    private val maxTotal: Long,
    private val budget: TotalBudget,
    private val errors: ContainerErrors,
    private val fileWhat: String,
    private val lineWhat: String,
) {
    private var total = 0L
    private val buffer = ByteArray(READ_BLOCK)
    private var pos = 0
    private var end = 0
    private var line = ByteArray(LINE_START)
    private var lineLen = 0

    /** The next line without its '\n', or null at the end. The caller wipes the returned array after use. */
    fun next(): ByteArray? {
        lineLen = 0
        var atEnd = false
        while (!atEnd) {
            if (pos == end) {
                end = input.read(buffer, 0, buffer.size)
                pos = 0
                if (end <= 0) {
                    end = 0
                    atEnd = true
                    continue
                }
                total += end
                budget.take(end)
                if (total > maxTotal) throw errors.tooLarge(fileWhat)
            }
            val b = buffer[pos++]
            if (b == '\n'.code.toByte()) return takeLine()
            append(b)
        }
        return if (lineLen == 0) null else takeLine()
    }

    /** Wipes the read buffer and the line buffer. */
    fun wipe() {
        buffer.wipe()
        line.wipe()
    }

    private fun append(b: Byte) {
        if (lineLen == line.size) {
            val bigger = line.copyOf(minOf(line.size * 2, maxLine + 1))
            line.wipe()
            line = bigger
        }
        line[lineLen++] = b
        if (lineLen > maxLine) throw errors.tooLarge(lineWhat)
    }

    private fun takeLine(): ByteArray = line.copyOf(lineLen).also { line.fill(0, 0, lineLen) }

    private companion object {
        const val LINE_START = 4 * 1024
    }
}

private const val HEX = "0123456789abcdef"
private const val NIBBLE = 4
private const val LOW_NIBBLE = 0x0F

/** Lower-case hex, as in the manifests' sha256. */
internal fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) {
    for (b in bytes) {
        append(HEX[(b.toInt() shr NIBBLE) and LOW_NIBBLE])
        append(HEX[b.toInt() and LOW_NIBBLE])
    }
}
