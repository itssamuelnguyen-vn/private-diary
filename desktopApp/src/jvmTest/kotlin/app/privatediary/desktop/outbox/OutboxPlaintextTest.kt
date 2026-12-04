package app.privatediary.desktop.outbox

import app.privatediary.desktop.tempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** SPEC 5.3, 9.2 (T7): after every outbox operation, no diary text, tag, image or device name is on disk in clear. */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class OutboxPlaintextTest {
    private val root: Path = tempDir()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun `the scan itself finds plaintext in every form it looks for`() {
        val marker = "Nhật ký đánh dấu"
        val forms = listOf(
            java.text.Normalizer.normalize(marker, java.text.Normalizer.Form.NFD).encodeToByteArray(),
            marker.toByteArray(Charsets.UTF_16LE),
            byteArrayOf(1, 2) + marker.encodeToByteArray() + byteArrayOf(3),
        )
        for (bytes in forms) {
            val file = root.resolve("leak.bin")
            Files.write(file, bytes)
            assertFailsWith<AssertionError> { PlaintextScan.assertClean(root, listOf(marker)) }
            Files.delete(file)
        }
        val image = imageBytes()
        Files.write(root.resolve("image.bin"), image)
        assertFailsWith<AssertionError> { PlaintextScan.assertClean(root, emptyList(), listOf(image.copyOf(32))) }
    }

    @Test
    fun `no plaintext reaches the outbox directory after any operation`() {
        val title = "TIÊU-ĐỀ-đánh-dấu-7f3a"
        val body = "NỘI-DUNG-đánh-dấu-91c2 viết trên laptop"
        val tag = "THẺ-đánh-dấu-55e0"
        val device = "MÁY-đánh-dấu-c4d1"
        val image = imageBytes(70_000)
        val markers = listOf(title, body, tag, device, "TIÊU-ĐỀ", "NỘI-DUNG")
        val raw = listOf(image.copyOfRange(100, 132), image.copyOfRange(66_000, 66_032))
        val dir = root.resolve("outbox")
        val dek = newDek()
        val scan = { step: String -> PlaintextScan.assertClean(root, markers, raw, step) }

        val id = OutboxStore.initialize(dir, dek, device, options()).use { store ->
            scan("initialize")
            val id = store.newDraft(content(title = title, body = body, tags = listOf(tag))).itemId
            scan("new draft")
            store.save(id, content(title = "$title 2", body = "$body 2", tags = listOf(tag, "$tag 2")))
            scan("save")
            val att = store.addAttachment(id, image, "image/jpeg", 100, 100)
            scan("add attachment")
            store.markReady(id)
            scan("ready")
            store.addAttachment(id, image.copyOf(), "image/jpeg", 100, 100)
            store.removeAttachment(id, att.id)
            scan("remove attachment")
            store.renameDevice("$device 2")
            scan("rename")
            // No key in clear either: not the DEK, the device secret key or a draft key.
            PlaintextScan.assertClean(root, emptyList(), listOf(dek) + store.keyMaterial().map { it.copyOf() }, "keys")
            id
        }
        OutboxStore.open(dir, dek, options()).use { store ->
            store.list()
            store.load(id)
            scan("reopen")
            store.discard(id)
            scan("discard")
        }
    }
}
