package app.privatediary.desktop.outbox

import app.privatediary.desktop.FakeWallClock
import app.privatediary.desktop.security.FileOps
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import app.privatediary.desktop.ui.FlakyOutboxFiles
import app.privatediary.shared.crypto.BoxKeyPair
import app.privatediary.shared.crypto.SealedBox
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 5.3, 6.5: the encrypted outbox, its draft lifecycle and crypto-shredding. */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class OutboxStoreTest {
    private val root: Path = tempDir()
    private val dir: Path = root.resolve("outbox")
    private val dek = newDek()
    private val clock = FakeWallClock()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun initialize(name: String = "Laptop của An", maxDrafts: Int = OutboxStore.MAX_DRAFTS) =
        OutboxStore.initialize(dir, dek, name, options(clock, maxDrafts = maxDrafts))

    private fun reopen() = OutboxStore.open(dir, dek, options(clock))

    private fun indexOnDisk(): OutboxIndex =
        OutboxIndexCodec.decode(dir.resolve("index.bin").readBytes(), dek, sodium)

    @Test
    fun `a new outbox has a device identity whose secret key is only in the encrypted index`() {
        initialize().use { store ->
            val id = store.identity
            assertEquals("Laptop của An", id.name)
            assertTrue(Regex("^[0-9a-f-]{36}$").matches(id.deviceId))
            val index = indexOnDisk()
            assertEquals(id.deviceId, index.deviceId)
            assertContentEquals(id.publicKey, index.publicKey)
            // The stored secret key matches the public key: a box sealed to it opens with the pair.
            val sealed = SealedBox(sodium).seal(id.publicKey, "x".encodeToByteArray())
            BoxKeyPair(index.publicKey, index.secretKey).use { pair ->
                assertContentEquals("x".encodeToByteArray(), SealedBox(sodium).open(pair, sealed))
            }
        }
        assertEquals(listOf("index.bin"), outboxFiles(dir))
    }

    @Test
    fun `drafts live through create, save, ready, back to draft and reopen`() {
        val id = initialize().use { store ->
            val draft = store.newDraft(content(title = "Bản đầu"))
            assertEquals(DraftState.DRAFT, draft.state)
            assertEquals(1, draft.revision)
            val saved = store.save(draft.itemId, content(title = "Bản sửa"))
            assertEquals(2, saved.revision)
            assertTrue(saved.updatedAt > draft.updatedAt)
            assertEquals(draft.createdAt, saved.createdAt)
            store.markReady(draft.itemId)
            assertEquals(DraftState.READY, store.load(draft.itemId).state)
            store.backToDraft(draft.itemId)
            store.markReady(draft.itemId)
            draft.itemId
        }
        reopen().use { store ->
            val loaded = store.load(id)
            assertEquals("Bản sửa", loaded.content.title)
            assertEquals(DraftState.READY, loaded.state)
            assertEquals(listOf(id), store.list().map { it.itemId })
            assertEquals("Bản sửa", store.list().single().title)
        }
    }

    @Test
    fun `the list is newest first`() {
        initialize().use { store ->
            val first = store.newDraft(content()).itemId
            Thread.sleep(2)
            val second = store.newDraft(content()).itemId
            assertEquals(listOf(second, first), store.list().map { it.itemId })
        }
    }

    @Test
    fun `tags are normalized on save as the phone keeps them`() {
        initialize().use { store ->
            val draft = store.newDraft(content(tags = listOf(" Đà Lạt ", "đà lạt", "Biển")))
            assertEquals(listOf("Đà Lạt", "Biển"), draft.content.tags)
        }
    }

    @Test
    fun `a draft the phone would refuse is refused on save and nothing is written`() {
        initialize().use { store ->
            val id = store.newDraft(content()).itemId
            val before = Files.readAllBytes(dir.resolve("$id.bin"))
            val bad = listOf(
                content(date = "2026-02-31"),
                content(mood = 7),
                content(tags = listOf("a​b")),
                content(tags = listOf("   ")),
                content().copy(tzOffsetMin = 2000),
            )
            for (c in bad) {
                assertFailsWith<OutboxException.InvalidDraft> { store.save(id, c) }
                assertFailsWith<OutboxException.InvalidDraft> { store.newDraft(c) }
            }
            assertContentEquals(before, Files.readAllBytes(dir.resolve("$id.bin")))
            assertEquals(1, store.list().size)
        }
    }

    @Test
    fun `attachments are added, read back and removed`() {
        initialize().use { store ->
            val id = store.newDraft(content()).itemId
            val data = imageBytes(100_000)
            val att = store.addAttachment(id, data, "image/jpeg", 2560, 1920)
            assertEquals(100_000L, att.size)
            assertEquals(64, att.sha256.length)
            assertTrue(dir.resolve("$id.${att.id}.bin").exists())
            assertContentEquals(data, store.readAttachment(id, att.id))
            assertEquals(listOf(att), store.load(id).attachments)
            assertEquals(2, store.load(id).revision)
            store.removeAttachment(id, att.id)
            assertFalse(dir.resolve("$id.${att.id}.bin").exists())
            assertEquals(emptyList(), store.load(id).attachments)
            assertFailsWith<OutboxException.NotFound> { store.readAttachment(id, att.id) }
        }
    }

    @Test
    fun `attachment limits follow SPEC 4_4 and the package rules`() {
        initialize().use { store ->
            val id = store.newDraft(content()).itemId
            assertFailsWith<OutboxException.InvalidAttachment> {
                store.addAttachment(id, imageBytes(), "image/gif", 1, 1)
            }
            assertFailsWith<OutboxException.InvalidAttachment> {
                store.addAttachment(id, imageBytes(), "image/jpeg", 0, 1)
            }
            assertFailsWith<OutboxException.InvalidAttachment> {
                store.addAttachment(id, imageBytes(), "image/webp", 1, 16_385)
            }
            assertFailsWith<OutboxException.TooLarge> {
                store.addAttachment(id, ByteArray(OutboxStore.MAX_ATTACHMENT_BYTES + 1), "image/jpeg", null, null)
            }
            repeat(OutboxStore.MAX_ATTACHMENTS_PER_DRAFT) {
                store.addAttachment(id, imageBytes(64), "image/webp", null, null)
            }
            assertFailsWith<OutboxException.TooManyAttachments> {
                store.addAttachment(id, imageBytes(64), "image/webp", null, null)
            }
            val positions = store.load(id).attachments.map { it.position }
            assertEquals((0 until OutboxStore.MAX_ATTACHMENTS_PER_DRAFT).toList(), positions)
        }
    }

    @Test
    fun `the outbox refuses more drafts than its limit`() {
        initialize(maxDrafts = 2).use { store ->
            store.newDraft(content())
            store.newDraft(content())
            assertFailsWith<OutboxException.TooManyDrafts> { store.newDraft(content()) }
        }
    }

    @Test
    fun `a discarded draft cannot be decrypted even when its files come back`() {
        val (id, attId) = initialize().use { store ->
            val id = store.newDraft(content()).itemId
            val att = store.addAttachment(id, imageBytes(), "image/jpeg", 10, 10)
            store.newDraft(content(title = "Bài khác"))
            id to att.id
        }
        val itemFile = dir.resolve("$id.bin")
        val attFile = dir.resolve("$id.$attId.bin")
        val savedItem = itemFile.readBytes()
        val savedAtt = attFile.readBytes()
        reopen().use { store ->
            store.discard(id)
            assertFalse(itemFile.exists())
            assertFalse(attFile.exists())
            assertFailsWith<OutboxException.NotFound> { store.load(id) }
        }
        // An attacker restores the files (SSD remnants, backup): no key left anywhere opens them.
        itemFile.writeBytes(savedItem)
        attFile.writeBytes(savedAtt)
        val index = indexOnDisk()
        assertFalse(index.items.any { it.itemId == id })
        val candidates = index.items.map { it.key } + listOf(index.secretKey, dek)
        for (key in candidates) {
            assertFailsWith<OutboxException.Corrupted> { DraftFiles.decodeDraft(savedItem, id, key, sodium) }
            assertFailsWith<OutboxException.Corrupted> {
                DraftFiles.decodeAttachment(savedAtt, id, attId, key, sodium)
            }
        }
        // The next open treats them as orphans and deletes them again.
        reopen().use { store -> assertEquals(1, store.list().size) }
        assertFalse(itemFile.exists())
        assertFalse(attFile.exists())
    }

    @Test
    fun `opening cleans stale tmp files, orphans and unreferenced attachments but not unknown files`() {
        val id = initialize().use { it.newDraft(content()).itemId }
        val orphan = Uuid7.generate()
        dir.resolve("index.bin.tmp").writeBytes(byteArrayOf(1, 2))
        dir.resolve("$id.bin.tmp").writeBytes(byteArrayOf(1, 2))
        dir.resolve("$orphan.bin").writeBytes(byteArrayOf(1, 2))
        dir.resolve("$orphan.${Uuid7.generate()}.bin").writeBytes(byteArrayOf(1, 2))
        dir.resolve("$id.${Uuid7.generate()}.bin").writeBytes(byteArrayOf(1, 2))
        dir.resolve("notes.txt").writeBytes(byteArrayOf(1, 2))
        reopen().use { store -> assertEquals(listOf(id), store.list().map { it.itemId }) }
        assertEquals(listOf("$id.bin", "index.bin", "notes.txt"), outboxFiles(dir))
    }

    @Test
    fun `the list gives an excerpt without Markdown, the tags, the word count and the image count`() {
        initialize().use { store ->
            val body = "## Sáng\nTrời **se lạnh**."
            val id = store.newDraft(content(title = "Đà Lạt", body = body, tags = listOf("biển", "Đà Lạt"))).itemId
            store.addAttachment(id, imageBytes(), "image/jpeg", 2, 2)
            val summary = store.list().single()
            assertEquals("Sáng Trời se lạnh.", summary.excerpt)
            assertEquals(listOf("biển", "Đà Lạt"), summary.tags)
            assertEquals(6, summary.wordCount) // title 2 + body 4, as the editor counts
            assertEquals(1, summary.attachmentCount)
        }
    }

    @Test
    fun `a summary never prints its title, excerpt or tags`() {
        initialize().use { store ->
            store.newDraft(content(title = "Bí mật", body = "nội dung riêng", tags = listOf("riêng tư")))
            val text = store.list().single().toString()
            assertFalse(text.contains("Bí mật") || text.contains("nội dung") || text.contains("riêng tư"), text)
        }
    }

    @Test
    fun `a damaged draft is listed as damaged and can still be discarded`() {
        val (good, bad) = initialize().use { it.newDraft(content()).itemId to it.newDraft(content()).itemId }
        dir.resolve("$bad.bin").writeBytes(byteArrayOf(9, 9, 9))
        reopen().use { store ->
            val list = store.list().associateBy { it.itemId }
            assertTrue(list.getValue(bad).damaged)
            assertFalse(list.getValue(good).damaged)
            assertFailsWith<OutboxException.Corrupted> { store.load(bad) }
            store.discard(bad)
            assertEquals(listOf(good), store.list().map { it.itemId })
        }
    }

    @Test
    fun `opening without an index, with a damaged index or with the wrong DEK fails`() {
        assertFailsWith<OutboxException.IndexMissing> { reopen() }
        initialize().close()
        assertFailsWith<OutboxException.Corrupted> { OutboxStore.open(dir, newDek(), options(clock)) }
        dir.resolve("index.bin").writeBytes(byteArrayOf(1, 2, 3))
        assertFailsWith<OutboxException.Corrupted> { reopen() }
    }

    @Test
    fun `the device can be renamed within the name rules`() {
        initialize().use { store ->
            store.renameDevice("  Máy bàn  ")
            assertEquals("Máy bàn", store.identity.name)
            for (bad in listOf("", "   ", "a‮b", "x".repeat(65), "a\nb")) {
                assertFailsWith<OutboxException.InvalidDeviceName> { store.renameDevice(bad) }
            }
        }
        reopen().use { assertEquals("Máy bàn", it.identity.name) }
        assertFailsWith<OutboxException.InvalidDeviceName> {
            OutboxStore.initialize(root.resolve("x"), dek, " ", options())
        }
    }

    @Test
    fun `discard wipes the discarded draft's key in RAM and keeps the others`() {
        initialize().use { store ->
            val gone = store.newDraft(content()).itemId
            val kept = store.newDraft(content(title = "giữ")).itemId
            val keys = store.keyMaterial() // device secret key, then the drafts in index order
            val goneKey = keys[1]
            val keptKey = keys[2]
            store.discard(gone)
            assertTrue(goneKey.all { it == 0.toByte() })
            assertTrue(keptKey.any { it != 0.toByte() })
            assertEquals("giữ", store.load(kept).content.title)
        }
    }

    /** A draft with an image, whose files then fail to delete (file in use): [files] is the outbox's file steps. */
    private fun draftWithStuckFiles(store: OutboxStore, files: FlakyOutboxFiles): String {
        val id = store.newDraft(content()).itemId
        store.addAttachment(id, imageBytes(), "image/jpeg", 10, 10)
        files.failingDeletes = true
        return id
    }

    private fun filesOf(itemId: String) = outboxFiles(dir).filter { it.startsWith(itemId) }

    @Test
    fun `a discard whose file deletes fail is done once the key left the index`() {
        val files = FlakyOutboxFiles()
        OutboxStore.initialize(dir, dek, "Laptop", options(clock, files = files)).use { store ->
            val id = draftWithStuckFiles(store, files)
            val key = store.keyMaterial()[1]
            store.discard(id)
            assertTrue(key.all { it == 0.toByte() }, "the key is wiped")
            assertTrue(indexOnDisk().items.none { it.itemId == id }, "the key left index.bin")
            assertTrue(store.list().none { it.itemId == id })
            assertFailsWith<OutboxException.NotFound> { store.load(id) }
            assertEquals(2, filesOf(id).size, "the draft and image files are still on disk")
        }
    }

    @Test
    fun `files a failed delete left are deleted at the next discard`() {
        val files = FlakyOutboxFiles()
        OutboxStore.initialize(dir, dek, "Laptop", options(clock, files = files)).use { store ->
            val stuck = draftWithStuckFiles(store, files)
            store.discard(stuck)
            files.failingDeletes = false
            val other = store.newDraft(content(title = "khác")).itemId
            store.discard(other)
            assertEquals(emptyList(), filesOf(stuck))
            assertEquals(listOf("index.bin"), outboxFiles(dir))
        }
    }

    @Test
    fun `files a failed delete left are deleted when the outbox closes`() {
        val files = FlakyOutboxFiles()
        val store = OutboxStore.initialize(dir, dek, "Laptop", options(clock, files = files))
        val stuck = draftWithStuckFiles(store, files)
        store.discard(stuck)
        files.failingDeletes = false
        store.close()
        assertEquals(listOf("index.bin"), outboxFiles(dir))
    }

    @Test
    fun `closing still wipes the keys when the leftover files cannot be deleted`() {
        val files = FlakyOutboxFiles()
        val store = OutboxStore.initialize(dir, dek, "Laptop", options(clock, files = files))
        val stuck = draftWithStuckFiles(store, files)
        store.newDraft(content(title = "giữ"))
        store.discard(stuck)
        val keys = store.keyMaterial()
        store.close()
        assertTrue(keys.all { k -> k.all { it == 0.toByte() } })
        assertEquals(2, filesOf(stuck).size)
        // The next open deletes files without a key (SPEC 5.3).
        files.failingDeletes = false
        OutboxStore.open(dir, dek, options(clock, files = files)).use { assertEquals(emptyList(), filesOf(stuck)) }
    }

    @Test
    fun `an image whose file cannot be deleted is removed once the draft no longer lists it, and goes later`() {
        val files = FlakyOutboxFiles()
        OutboxStore.initialize(dir, dek, "Laptop", options(clock, files = files)).use { store ->
            val id = store.newDraft(content()).itemId
            val att = store.addAttachment(id, imageBytes(), "image/jpeg", 10, 10).id
            files.failingDeletes = true
            store.removeAttachment(id, att)
            assertEquals(emptyList(), store.load(id).attachments)
            assertTrue(outboxFiles(dir).contains("$id.$att.bin"), "the file is still on disk")
            assertFailsWith<OutboxException.NotFound> { store.removeAttachment(id, att) }
            files.failingDeletes = false
            store.discard(store.newDraft(content(title = "khác")).itemId)
            assertFalse(outboxFiles(dir).contains("$id.$att.bin"))
        }
    }

    @Test
    fun `close wipes every key it held and refuses further use`() {
        val store = initialize()
        val id = store.newDraft(content()).itemId
        val keys = store.keyMaterial()
        assertTrue(keys.size >= 2)
        assertTrue(keys.all { k -> k.any { it != 0.toByte() } })
        store.close()
        assertTrue(keys.all { k -> k.all { it == 0.toByte() } })
        assertFailsWith<OutboxException.Closed> { store.load(id) }
        assertFailsWith<OutboxException.Closed> { store.newDraft(content()) }
        assertFailsWith<OutboxException.Closed> { store.list() }
    }

    @Test
    fun `toString never prints diary content`() {
        initialize().use { store ->
            val draft = store.newDraft(content(title = "Bí mật"))
            for (text in listOf(draft.toString(), draft.content.toString(), store.list().single().toString())) {
                assertFalse("Bí mật" in text, text)
            }
        }
    }

    @Test
    fun `a left-over file that cannot be deleted now never stops the outbox from opening`() {
        // Review 7e-D L5: the clean-up after a crash is best effort; a held or read-only file is kept for next time.
        initialize().close()
        val stale = dir.resolve("index.bin.tmp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val held = object : FileOps by FileOps.SYSTEM {
            override fun delete(file: Path) = throw java.nio.file.AccessDeniedException(file.fileName.toString())
        }
        OutboxStore.open(dir, dek, options(clock, files = held)).use { store ->
            assertEquals(0, store.list().size)
        }
        assertTrue(stale.exists(), "kept for the next clean-up")
        reopen().use { assertFalse(stale.exists(), "deleted once it can be") }
    }
}
