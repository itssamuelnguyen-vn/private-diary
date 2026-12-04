package app.privatediary.shared.backup

import app.privatediary.shared.container.hex
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupCounts
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Streaming (SPEC 7.1, 7.2): runs in the `jvmBackupMemoryTest` task with a 128 MiB heap. 300 MB of attachments
 * go through write, verify and read; a 33 MiB attachment is refused while it is read, before it is held whole.
 * Only the ENCRYPTED file touches the disk (a temp file); no plaintext is ever written.
 */
class BackupMemoryTest {
    private val pw = randomPasswordText()
    private val keys = passwordKeys(pw, RecoveryKey.generate())
    private val tmp = File.createTempFile("pd-backup-test", ".pdbak")

    @AfterTest
    fun cleanUp() {
        tmp.delete()
    }

    /** Incompressible test data built from one random 64 KiB block (larger than DEFLATE's 32 KiB window). */
    private val block = Sodium.primitives.randomBytes(64 * 1024)

    private fun imageStream(index: Int, size: Int): InputStream = object : InputStream() {
        private var pos = 0

        override fun read(): Int {
            if (pos >= size) return -1
            val b = block[pos % block.size].toInt() xor (index + pos / block.size)
            pos++
            return b and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= size) return -1
            val n = minOf(len, size - pos)
            for (i in 0 until n) b[off + i] = read().toByte()
            return n
        }
    }

    private fun assertSmallHeap() {
        val max = Runtime.getRuntime().maxMemory()
        assertTrue(max <= 160L * 1024 * 1024, "run in jvmBackupMemoryTest (-Xmx128m); max heap is $max")
    }

    @Test
    fun threeHundredMegabytesThroughA128MiBHeap() {
        assertSmallHeap()
        val count = 100
        val size = 3 * 1024 * 1024
        val entry = BackupEntry(uuid(), "2026-12-03", 420, 1, 1, "ảnh", "", origin = "android")
        val infos = (0 until count).map { i ->
            val data = imageStream(i, size).readBytes()
            val sha = hex(Sha256().hash(data))
            BackupAttachmentInfo(uuid(), entry.id, "image", "image/jpeg", size.toLong(), sha, createdAt = 1)
        }
        val source = object : BackupSource {
            override fun manifest() = BackupManifest(
                schemaVersion = 1,
                appVersion = "t",
                createdAt = 1,
                counts = BackupCounts(1, 0, 0, count),
                attachments = infos,
            )
            override fun tags() = emptyList<app.privatediary.shared.model.BackupTag>()
            override fun templates() = emptyList<app.privatediary.shared.model.BackupTemplate>()
            override fun settings() = BackupSettings()
            override fun entries() = sequenceOf(entry.copy(attachmentIds = infos.map { it.id }))
            override fun openAttachment(id: String) = imageStream(infos.indexOfFirst { it.id == id }, size)
        }
        tmp.outputStream().buffered().use { BackupWriter().write(it, source, keys, 1) }
        assertTrue(tmp.length() > count.toLong() * size, "the attachments are in the file")

        val verified = tmp.inputStream().buffered().use {
            BackupReader().verify(it, BackupSecret.WithPassword(Password.fromChars(pw)))
        }
        assertEquals(count, verified.summary.attachments)
        var received = 0
        var bytes = 0L
        val sink = object : BackupSink {
            override fun begin(manifest: BackupManifest) = Unit
            override fun tag(tag: app.privatediary.shared.model.BackupTag) = Unit
            override fun template(template: app.privatediary.shared.model.BackupTemplate) = Unit
            override fun settings(settings: BackupSettings) = Unit
            override fun entry(entry: BackupEntry) = Unit
            override fun attachment(info: BackupAttachmentInfo, data: InputStream) {
                received++
                bytes += data.readBytes().size
            }
            override fun commit() = Unit
            override fun abort() = Unit
        }
        verified.key.use { key -> tmp.inputStream().buffered().use { BackupReader().read(it, key, sink) } }
        assertEquals(count, received)
        assertEquals(count.toLong() * size, bytes)
    }

    /** A hostile archive whose attachment is [actual] bytes while the manifest claims [declared]. */
    private fun writeHostile(declared: Long, actual: Int) {
        val owner = BackupEntry(uuid(), "2026-12-03", 420, 1, 1, origin = "android")
        val info =
            BackupAttachmentInfo(uuid(), owner.id, "image", "image/jpeg", declared, "00".repeat(32), createdAt = 1)
        val manifest = BackupManifest(
            schemaVersion = 1,
            appVersion = "t",
            createdAt = 1,
            counts = BackupCounts(1, 0, 0, 1),
            attachments = listOf(info),
        )
        val ownerLine = Json.encodeToString(owner.copy(attachmentIds = listOf(info.id))) + "\n"
        tmp.outputStream().buffered().use { out ->
            BackupWriter().writePayload(out, keys, 1) { payload ->
                val zip = ZipOutputStream(payload)
                val files = listOf(
                    "manifest.json" to Json.encodeToString(manifest).encodeToByteArray(),
                    "tags.json" to "[]".encodeToByteArray(),
                    "templates.json" to "[]".encodeToByteArray(),
                    "settings.json" to "{}".encodeToByteArray(),
                    "entries.jsonl" to ownerLine.encodeToByteArray(),
                )
                for ((name, data) in files) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data)
                    zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry("attachments/${info.id}"))
                imageStream(0, actual).copyTo(zip)
                zip.closeEntry()
                zip.finish()
            }
        }
    }

    @Test
    fun aThirtyThreeMiBAttachmentIsRefusedWhileReadingAlthoughTheManifestDeclares1000Bytes() {
        // Counted on the bytes read: the size declared in the manifest plays no part.
        assertEquals("attachment", readHostile(declared = 1_000L).what)
    }

    @Test
    fun aManifestDeclaringAnAttachmentOver32MiBIsRefusedBeforeReadingIt() {
        assertEquals("declared attachment", readHostile(declared = 33L * 1024 * 1024).what)
    }

    private fun readHostile(declared: Long): BackupException.TooLarge {
        assertSmallHeap()
        writeHostile(declared, 33 * 1024 * 1024)
        return assertFailsWith<BackupException.TooLarge> {
            tmp.inputStream().buffered().use {
                BackupReader().verify(it, BackupSecret.WithPassword(Password.fromChars(pw)))
            }
        }
    }

    @Test
    fun theWriterRefusesAnAttachmentOver32MiB() {
        // Declared too large (refused at once) and declared small but really 33 MiB (refused while reading).
        writerRefuses(33L * 1024 * 1024, "declared attachment")
        writerRefuses(1_000L, "attachment")
    }

    private fun writerRefuses(declared: Long, what: String) {
        assertSmallHeap()
        val big = 33 * 1024 * 1024
        val info =
            BackupAttachmentInfo(uuid(), uuid(), "image", "image/jpeg", declared, "00".repeat(32), createdAt = 1)
        val entry =
            BackupEntry(info.entryId, "2026-12-03", 420, 1, 1, origin = "android", attachmentIds = listOf(info.id))
        val source = object : BackupSource {
            override fun manifest() = BackupManifest(
                schemaVersion = 1,
                appVersion = "t",
                createdAt = 1,
                counts = BackupCounts(1, 0, 0, 1),
                attachments = listOf(info),
            )
            override fun tags() = emptyList<app.privatediary.shared.model.BackupTag>()
            override fun templates() = emptyList<app.privatediary.shared.model.BackupTemplate>()
            override fun settings() = BackupSettings()
            override fun entries() = sequenceOf(entry)
            override fun openAttachment(id: String) = imageStream(0, big)
        }
        val e = assertFailsWith<BackupException.TooLarge> {
            tmp.outputStream().use { BackupWriter().write(it, source, keys, 1) }
        }
        assertEquals(what, e.what)
    }
}
