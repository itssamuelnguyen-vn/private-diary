package app.privatediary.desktop.outbox

import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.password
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.transfer.PackageException
import app.privatediary.shared.transfer.PackageLimits
import app.privatediary.shared.transfer.PackageReader
import app.privatediary.shared.transfer.PackageSecret
import app.privatediary.shared.transfer.PackageSink
import app.privatediary.shared.transfer.WrapMethod
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** Collects what the 5a reader hands out in pass 2. */
private class RecordingSink : PackageSink {
    var manifest: PackageManifest? = null
    val items = mutableListOf<OutboxItem>()
    val attachments = mutableMapOf<String, ByteArray>()
    var committed = false

    override fun begin(manifest: PackageManifest) {
        this.manifest = manifest
    }

    override fun item(item: OutboxItem) {
        items += item
    }

    override fun attachment(info: PackageAttachmentInfo, data: InputStream) {
        attachments[info.id] = data.readBytes()
    }

    override fun commit() {
        committed = true
    }

    override fun abort() = Unit
}

/**
 * SPEC 5.4: export the Ready drafts to a `.pdpkg` with a transfer password through the 5a writer; the 5a reader
 * reads back exactly the same data. Then "mark as sent", confirmed in two steps, destroys only what was exported
 * unchanged.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class OutboxExportTest {
    private val root: Path = tempDir()
    private val store = OutboxStore.initialize(root.resolve("outbox"), newDek(), "Laptop", options())
    private val exporter = OutboxExporter(sodium = sodium, nowMillis = { CREATED_AT }, appVersion = "test")
    private val target = root.resolve("send").resolve("PrivateDiary-test.pdpkg")
    private val pw = randomPasswordText()

    init {
        Files.createDirectories(target.parent)
    }

    @AfterTest
    fun cleanUp() {
        store.close()
        root.deleteRecursively()
    }

    private fun export(): ExportReceipt = exporter.exportWithPassword(store, target, pw, TEST_KDF)

    private fun ready(title: String, image: ByteArray? = null): Draft {
        val draft = store.newDraft(content(title = title, tags = listOf("Đà Lạt", "đà lạt", "biển")))
        image?.let { store.addAttachment(draft.itemId, it, "image/jpeg", 800, 600) }
        store.markReady(draft.itemId)
        return store.load(draft.itemId)
    }

    private fun readBack(): Pair<List<String>, RecordingSink> {
        val reader = PackageReader(sodium)
        val sink = RecordingSink()
        password(pw).use { p ->
            val verified = target.inputStream().buffered().use {
                reader.verify(it, PackageSecret.TransferPassword(p))
            }
            verified.use {
                target.inputStream().buffered().use { input -> reader.read(input, verified.key, sink) }
                return verified.preview.map { it.title } to sink
            }
        }
    }

    @Test
    fun `desktop exports use the SPEC desktop KDF parameters by default`() {
        assertEquals(KdfParams.DESKTOP, OutboxExporter.DEFAULT_PARAMS)
        assertEquals(KdfParams.DESKTOP, OutboxExporter().transferParams, "the app's exporter uses the desktop params")
    }

    @Test
    fun `the ready drafts read back through the 5a reader with every field and image byte`() {
        val image = imageBytes(150_000)
        val a = ready("Bài một", image)
        val b = ready("Bài hai")
        store.newDraft(content(title = "Còn nháp")) // not Ready: not exported
        val receipt = export()

        assertEquals(WrapMethod.PASSWORD, target.inputStream().use { PackageReader(sodium).wrapMethod(it) })
        val (titles, sink) = readBack()
        assertTrue(sink.committed)
        assertEquals(listOf(a.itemId, b.itemId).sorted(), sink.items.map { it.itemId })
        assertEquals(setOf("Bài một", "Bài hai"), titles.toSet())
        val manifest = checkNotNull(sink.manifest)
        assertEquals(store.identity.deviceId, manifest.deviceId)
        assertEquals(CREATED_AT, manifest.createdAt)
        assertEquals("test", manifest.appVersion)

        val item = sink.items.single { it.itemId == a.itemId }
        assertEquals(a.content.entryDate, item.entryDate)
        assertEquals(a.content.tzOffsetMin, item.tzOffsetMin)
        assertEquals(a.content.title, item.title)
        assertEquals(a.content.body, item.body)
        assertEquals(a.content.mood, item.mood)
        assertEquals(a.content.isFavorite, item.isFavorite)
        assertEquals(listOf("Đà Lạt", "biển"), item.tags)
        assertEquals(a.createdAt, item.createdAt)
        assertEquals(a.updatedAt, item.updatedAt)
        val att = a.attachments.single()
        assertEquals(listOf(att.id), item.attachmentIds)
        val info = manifest.attachments.single()
        assertEquals(
            listOf(att.id, a.itemId, "image", "image/jpeg"),
            listOf(info.id, info.itemId, info.kind, info.mime),
        )
        assertEquals(listOf(800, 600, 0), listOf(info.width, info.height, info.position))
        assertContentEquals(image, sink.attachments.getValue(att.id))

        assertEquals(listOf(a.itemId to a.revision, b.itemId to b.revision).sortedBy { it.first }, receipt.items)
        assertEquals(target, receipt.target)
    }

    @Test
    fun `the package uses the given KDF parameters and holds no plaintext`() {
        val image = imageBytes(70_000)
        ready("TIÊU-ĐỀ-gói-3b9e", image)
        export()
        val bytes = target.readBytes()
        val headerLength = ByteBuffer.wrap(bytes, 6, 4).int
        val header = Json.parseToJsonElement(bytes.copyOfRange(10, 10 + headerLength).decodeToString()).jsonObject
        val kdf = header.getValue("kdf").jsonObject
        assertEquals(TEST_KDF.opsLimit, kdf.getValue("ops").jsonPrimitive.long)
        assertEquals(TEST_KDF.memLimitBytes, kdf.getValue("mem").jsonPrimitive.long)
        PlaintextScan.assertClean(
            target.parent, listOf("TIÊU-ĐỀ-gói-3b9e", "Đà Lạt", "Laptop"), listOf(image.copyOfRange(500, 532)),
        )
    }

    @Test
    fun `a ready draft from before the tag limit opens, but is sent only once it has fewer tags`() {
        val dir = root.resolve("old")
        val dek = newDek()
        OutboxStore.initialize(dir, dek.copyOf(), "Laptop", options()).use { old ->
            old.markReady(old.newDraft(content(tags = listOf("một"))).itemId)
        }
        val tags = List(PackageLimits.TAGS_PER_ITEM + 1) { "t$it" }
        val index = dir.resolve(OutboxIndexCodec.FILE_NAME).readBytes()
        val item = OutboxIndexCodec.decode(index, dek, sodium).items.single()
        val disk = OutboxDisk(dir, options())
        val saved = disk.readDraft(item)
        disk.writeDraft(
            StoredDraft(
                saved.itemId, saved.createdAt, saved.updatedAt, saved.revision, saved.content.copy(tags = tags),
                saved.attachments,
            ),
            item.key,
        )
        OutboxStore.open(dir, dek.copyOf(), options()).use { old ->
            val content = old.load(item.itemId).content
            assertEquals(tags, content.tags)
            assertFailsWith<OutboxException.InvalidDraft> { old.save(item.itemId, content) }
            assertFailsWith<PackageException.TooManyTags> { exporter.exportWithPassword(old, target, pw, TEST_KDF) }
            assertEquals(emptyList(), outboxFiles(target.parent), "a part of the package was left")
            old.save(item.itemId, content.copy(tags = tags.drop(1)))
            exporter.exportWithPassword(old, target, pw, TEST_KDF)
        }
        assertEquals(tags.drop(1), readBack().second.items.single().tags)
    }

    @Test
    fun `nothing ready means no package`() {
        store.newDraft(content())
        assertFailsWith<OutboxException.NothingReady> { export() }
        assertFalse(target.exists())
    }

    @Test
    fun `a transfer password shorter than 10 characters after NFC is refused`() {
        ready("x")
        val nineComposed = "abcdefgh\u1EA1"
        val nineDecomposed = Normalizer.normalize(nineComposed, Normalizer.Form.NFD)
        assertEquals(10, nineDecomposed.length)
        for (short in listOf("", "123456789", nineComposed, nineDecomposed)) {
            assertFailsWith<OutboxException.TransferPasswordTooShort> {
                exporter.exportWithPassword(store, target, short, TEST_KDF)
            }
        }
        assertFalse(target.exists())
        // TEST FIXTURE ONLY — not a real secret: exactly 10 characters and strong enough for zxcvbn
        exporter.exportWithPassword(store, target, "Qv7#mZ!p2x", TEST_KDF)
        assertTrue(target.exists())
    }

    @Test
    fun `a long but guessable transfer password is refused by zxcvbn`() {
        ready("x")
        // TEST FIXTURE ONLY — not a real secret: well-known weak passwords of 10+ characters
        for (weak in listOf("0123456789", "password123", "aaaaaaaaaaaa", "nhatkynhatky")) {
            assertFailsWith<OutboxException.TransferPasswordTooWeak> {
                exporter.exportWithPassword(store, target, weak, TEST_KDF)
            }
        }
        assertFalse(target.exists())
    }

    @Test
    fun `an existing file is never overwritten`() {
        ready("x")
        target.writeBytes(byteArrayOf(7))
        assertFailsWith<OutboxException.TargetExists> { export() }
        assertContentEquals(byteArrayOf(7), target.readBytes())
    }

    @Test
    fun `an existing part file is never overwritten nor deleted`() {
        ready("x")
        val part = target.resolveSibling(target.fileName.toString() + ".part")
        part.writeBytes(byteArrayOf(9))
        assertFailsWith<OutboxException.TargetExists> { export() }
        assertContentEquals(byteArrayOf(9), part.readBytes())
        assertFalse(target.exists())
    }

    @Test
    fun `a failure while writing leaves neither the package nor a part file`() {
        val draft = ready("x", imageBytes())
        val att = draft.attachments.single()
        store.directory.resolve("${draft.itemId}.${att.id}.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertFailsWith<OutboxException.Corrupted> { export() }
        assertFalse(target.exists())
        assertEquals(emptyList(), Files.list(target.parent).use { it.toList() })
    }

    @Test
    fun `mark as sent destroys exactly the exported drafts after confirmation`() {
        val a = ready("A", imageBytes())
        val b = ready("B")
        val stays = store.newDraft(content(title = "nháp")).itemId
        val receipt = export()
        val confirmation = exporter.prepareMarkSent(store, receipt)
        assertEquals(listOf(a.itemId, b.itemId).sorted(), confirmation.toDestroy)
        assertEquals(emptyList(), confirmation.changedSinceExport)
        // Nothing happens before the user confirms.
        assertEquals(3, store.list().size)
        assertEquals(2, exporter.confirmMarkSent(store, confirmation))
        assertEquals(listOf(stays), store.list().map { it.itemId })
        assertTrue(outboxFiles(store.directory).none { it.startsWith(a.itemId) || it.startsWith(b.itemId) })
    }

    @Test
    fun `drafts edited, moved back or discarded after the export are not destroyed`() {
        val edited = ready("A")
        val movedBack = ready("B")
        val gone = ready("C")
        val untouched = ready("D")
        val receipt = export()
        store.save(edited.itemId, content(title = "A sửa sau khi xuất"))
        store.backToDraft(movedBack.itemId)
        store.discard(gone.itemId)
        val confirmation = exporter.prepareMarkSent(store, receipt)
        assertEquals(listOf(untouched.itemId), confirmation.toDestroy)
        assertEquals(listOf(edited.itemId, movedBack.itemId).sorted(), confirmation.changedSinceExport)
        assertEquals(listOf(gone.itemId), confirmation.alreadyGone)
        assertEquals(1, exporter.confirmMarkSent(store, confirmation))
        assertEquals(setOf(edited.itemId, movedBack.itemId), store.list().map { it.itemId }.toSet())
    }

    @Test
    fun `a draft edited between the question and the confirmation is kept`() {
        val a = ready("A")
        val b = ready("B")
        val confirmation = exporter.prepareMarkSent(store, export())
        store.save(a.itemId, content(title = "A sửa"))
        assertEquals(1, exporter.confirmMarkSent(store, confirmation))
        assertEquals(listOf(a.itemId), store.list().map { it.itemId })
        assertFalse(store.list().any { it.itemId == b.itemId })
    }

    @Test
    fun `a confirmation works once and only on its own outbox`() {
        ready("A")
        val receipt = export()
        val confirmation = exporter.prepareMarkSent(store, receipt)
        OutboxStore.initialize(root.resolve("other"), newDek(), "Khác", options()).use { other ->
            assertFailsWith<OutboxException.ConfirmationMismatch> { exporter.confirmMarkSent(other, confirmation) }
        }
        exporter.confirmMarkSent(store, confirmation)
        assertFailsWith<OutboxException.ConfirmationMismatch> { exporter.confirmMarkSent(store, confirmation) }
    }

    @Test
    fun `mark as sent can also delete the package it exported, found unchanged`() {
        ready("A")
        val confirmation = exporter.prepareMarkSent(store, export())
        assertEquals(target, confirmation.packageFile)
        assertEquals(1, exporter.confirmMarkSent(store, confirmation, deletePackage = true))
        assertFalse(target.exists())
    }

    @Test
    fun `mark as sent keeps the package unless asked`() {
        ready("A")
        exporter.confirmMarkSent(store, exporter.prepareMarkSent(store, export()))
        assertTrue(target.exists())
    }

    @Test
    fun `a package replaced since the export is never deleted`() {
        ready("A")
        ready("B")
        val receipt = export()
        target.writeBytes(byteArrayOf(1, 2, 3))
        val replacedBefore = exporter.prepareMarkSent(store, receipt)
        assertNull(replacedBefore.packageFile)
        exporter.confirmMarkSent(store, replacedBefore, deletePackage = true)
        assertContentEquals(byteArrayOf(1, 2, 3), target.readBytes())
    }

    @Test
    fun `a package replaced between the question and the confirmation is never deleted`() {
        ready("A")
        val confirmation = exporter.prepareMarkSent(store, export())
        assertEquals(target, confirmation.packageFile)
        target.writeBytes(byteArrayOf(4, 5))
        exporter.confirmMarkSent(store, confirmation, deletePackage = true)
        assertContentEquals(byteArrayOf(4, 5), target.readBytes())
    }

    @Test
    fun `toString of a receipt and a confirmation shows no title`() {
        ready("Bí mật")
        val receipt = export()
        val confirmation = exporter.prepareMarkSent(store, receipt)
        assertFalse("Bí mật" in receipt.toString())
        assertFalse("Bí mật" in confirmation.toString())
    }

    private companion object {
        const val CREATED_AT = 1_800_000_000_000L
    }
}
