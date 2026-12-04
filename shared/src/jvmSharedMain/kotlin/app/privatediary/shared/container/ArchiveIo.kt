package app.privatediary.shared.container

import app.privatediary.shared.crypto.wipe
import java.io.ByteArrayOutputStream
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
            var filled = 0
            while (filled < block.size) {
                val n = input.read(block, filled, block.size - filled)
                if (n < 0) break
                filled += n
                total += n
                budget?.take(n)
                if (total > limit) {
                    block.wipe()
                    throw errors.tooLarge(what)
                }
            }
            blocks += if (filled == block.size) block else block.copyOf(filled).also { block.wipe() }
            if (filled < READ_BLOCK) break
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

/**
 * Lines of a JSON Lines file (UTF-8, '\n'-terminated), each at most [maxLine] bytes, [maxTotal] for the file. A line
 * is held only while it is decoded. [fileWhat] and [lineWhat] name the limits in the error.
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

    /** The next line without its '\n', or null at the end. */
    fun next(): ByteArray? {
        val line = ByteArrayOutputStream()
        while (true) {
            if (pos == end) {
                end = input.read(buffer, 0, buffer.size)
                pos = 0
                if (end <= 0) {
                    end = 0
                    return if (line.size() == 0) null else line.toByteArray()
                }
                total += end
                budget.take(end)
                if (total > maxTotal) throw errors.tooLarge(fileWhat)
            }
            val b = buffer[pos++]
            if (b == '\n'.code.toByte()) return line.toByteArray()
            line.write(b.toInt())
            if (line.size() > maxLine) throw errors.tooLarge(lineWhat)
        }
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
