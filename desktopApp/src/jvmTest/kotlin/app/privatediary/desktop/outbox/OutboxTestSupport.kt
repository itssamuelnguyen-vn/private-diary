package app.privatediary.desktop.outbox

import app.privatediary.desktop.FakeWallClock
import app.privatediary.desktop.security.DataDirectory
import app.privatediary.desktop.security.FileOps
import app.privatediary.desktop.sodium
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes
import kotlin.test.fail

internal fun newDek(): ByteArray = sodium.randomBytes(32)

internal fun options(
    clock: FakeWallClock = FakeWallClock(),
    files: FileOps = FileOps.SYSTEM,
    maxDrafts: Int = OutboxStore.MAX_DRAFTS,
) = OutboxOptions(sodium = sodium, files = files, nowMillis = clock, maxDrafts = maxDrafts)

internal fun content(
    title: String = "Một ngày ở Đà Lạt",
    body: String = "Trời **se lạnh**, uống cà phê bên hồ.",
    date: String = "2026-12-04",
    mood: Int? = 4,
    tags: List<String> = listOf("du lịch"),
) = DraftContent(
    entryDate = date, tzOffsetMin = 420, title = title, body = body, mood = mood, isFavorite = true, tags = tags,
)

/** A fake JPEG body: random bytes after the JPEG magic, so it is not mistaken for text. */
internal fun imageBytes(size: Int = 4096): ByteArray =
    byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + sodium.randomBytes(size - 3)

internal fun outboxFiles(dir: Path): List<String> =
    Files.list(dir).use { s -> s.map { it.fileName.toString() }.sorted().toList() }

/** Thrown by [FaultyFileOps] to stand for the process dying at that step: an Error, so no code path catches it. */
internal class SimulatedCrash : Error("simulated crash")

/**
 * File operations that "kill the process" at step [crashAt] (1-based, counted only once [armed]): a write at that
 * step leaves half of its bytes on disk, like a power cut in the middle of it.
 */
internal class FaultyFileOps(private val crashAt: Int) : FileOps {
    var armed = false
    var steps = 0
        private set

    private fun step(onCrash: () -> Unit = {}) {
        if (!armed) return
        steps++
        if (steps == crashAt) {
            onCrash()
            throw SimulatedCrash()
        }
    }

    override fun writeSynced(file: Path, bytes: ByteArray) {
        step { Files.write(file, bytes.copyOf(bytes.size / 2)) }
        FileOps.SYSTEM.writeSynced(file, bytes)
    }

    override fun moveReplacing(from: Path, to: Path) {
        step()
        FileOps.SYSTEM.moveReplacing(from, to)
    }

    override fun delete(file: Path) {
        step()
        FileOps.SYSTEM.delete(file)
    }

    override fun syncDirectory(dir: Path) {
        step()
        FileOps.SYSTEM.syncDirectory(dir)
    }
}

/**
 * Searches every file under a directory for diary plaintext (SPEC 5.3, 9.2: never on disk). Each marker is looked
 * for as UTF-8 in NFC and NFD, and as UTF-16 LE/BE; [raw] byte patterns (image bytes) as they are. Markers shorter
 * than 6 bytes are refused: they could turn up by chance in random ciphertext and make the test flaky.
 */
internal object PlaintextScan {
    private fun forms(text: String): List<ByteArray> = listOf(
        Normalizer.normalize(text, Normalizer.Form.NFC).encodeToByteArray(),
        Normalizer.normalize(text, Normalizer.Form.NFD).encodeToByteArray(),
        text.toByteArray(Charsets.UTF_16LE),
        text.toByteArray(Charsets.UTF_16BE),
    )

    fun assertClean(root: Path, markers: List<String>, raw: List<ByteArray> = emptyList(), step: String = "") {
        val patterns = markers.flatMap(::forms) + raw
        require(patterns.all { it.size >= MIN_PATTERN_BYTES }) { "marker too short to be meaningful" }
        val files = Files.walk(root).use { s -> s.filter { it.isRegularFile() }.toList() }
        for (file in files) {
            // Windows refuses to read the locked byte range of the instance lock; it must stay empty anyway.
            if (file.fileName.toString() == DataDirectory.INSTANCE_LOCK_FILE) {
                if (Files.size(file) != 0L) fail("The instance lock file is not empty after $step")
                continue
            }
            val bytes = file.readBytes()
            for (pattern in patterns) {
                if (indexOf(bytes, pattern) >= 0) fail("Plaintext found in ${root.relativize(file)} after $step")
            }
        }
    }

    private const val MIN_PATTERN_BYTES = 6

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || needle.size > haystack.size) return -1
        return (0..haystack.size - needle.size).firstOrNull { i ->
            needle.indices.all { j -> haystack[i + j] == needle[j] }
        } ?: -1
    }
}
