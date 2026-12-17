package app.privatediary.shared.transfer

import app.privatediary.shared.backup.uuid
import app.privatediary.shared.backup.zipOf
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import java.io.ByteArrayOutputStream
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * SPEC 5.4: the reader checks every item (it becomes `entries.id` on the phone) and normalizes its tag names; every
 * attachment belongs to exactly one item, and no attachment is left over. The writer refuses the same items, so the
 * desktop never makes a package the phone cannot read.
 */
class PackageItemTest {
    private val pw = newPassword()
    private val wrap = passwordWrap(pw)

    /** A package with [items] and [attachments] (bytes per attachment), written as raw files. */
    private fun archive(
        items: List<OutboxItem>,
        attachments: Map<PackageAttachmentInfo, ByteArray> = emptyMap(),
        deviceId: String = DEVICE_ID,
    ): ByteArray = zipOf(
        "manifest.json" to manifestBytes(*attachments.keys.toTypedArray(), items = items.size, deviceId = deviceId),
        "items.jsonl" to itemsBytes(*items.toTypedArray()),
        *attachments.map { (info, data) -> "attachments/${info.id}" to data }.toTypedArray(),
    )

    private fun read(zip: ByteArray): RecordingPackageSink =
        readPackage(encryptPackagePayload(zip, wrap), passwordSecret(pw)).second

    private fun refusedItem(vararg items: OutboxItem) {
        assertFailsWith<PackageException.InvalidItem> { read(archive(items.toList())) }
        // The writer refuses them too.
        assertFailsWith<PackageException.InvalidItem> { writePackage(MemoryPackage(items.toList()), wrap) }
        // And so does the check the desktop outbox runs when a draft is saved (one item at a time).
        if (items.size == 1) {
            assertFailsWith<PackageException.InvalidItem> { PackageWriter(Sodium.primitives).checkItem(items.single()) }
        }
    }

    @Test
    fun `checkItem returns the item with its tags normalized as the reader keeps them`() {
        val checked = PackageWriter(Sodium.primitives).checkItem(item(tags = listOf("  Đà Lạt ", "đà lạt", "Biển")))
        assertEquals(listOf("Đà Lạt", "Biển"), checked.tags)
    }

    @Test
    fun `requires a unique lower-case UUID item id`() {
        refusedItem(item(id = "not-a-uuid"))
        refusedItem(item(id = uuid().uppercase()))
        refusedItem(item(id = ""))
        val id = uuid()
        refusedItem(item(id = id), item(id = id))
    }

    @Test
    fun `requires an entry date that exists in the calendar`() {
        for (bad in listOf("2026-02-31", "2026-02-29", "2026-13-01", "2026-00-10", "2026-2-3", "26-01-01", "", "x")) {
            refusedItem(item(date = bad))
        }
        assertEquals("2024-02-29", read(archive(listOf(item(date = "2024-02-29")))).items.single().entryDate)
    }

    @Test
    fun `accepts only an empty mood or 1 to 5`() {
        refusedItem(item(mood = 0))
        refusedItem(item(mood = 6))
        refusedItem(item(mood = -1))
        val ok = (1..5).map { item(mood = it) } + item(mood = null)
        assertEquals(ok.map { it.mood }, read(archive(ok)).items.map { it.mood })
    }

    @Test
    fun `trims, checks and merges tag names`() {
        val sixtyFour = "\u0110".repeat(64) // 64 characters, each 2 UTF-8 bytes
        val read = read(
            archive(listOf(item(tags = listOf("  a ", "A", "\tb\u00A0", sixtyFour, "\u0111".repeat(64))))),
        ).items.single().tags
        // Trimmed (any Unicode white space), then merged without regard to case: the first spelling stays.
        assertEquals(listOf("a", "b", sixtyFour), read)

        refusedItem(item(tags = listOf("x".repeat(65))))
        refusedItem(item(tags = listOf("  " + "x".repeat(65) + "  "))) // 65 after trimming
        refusedItem(item(tags = listOf("")))
        refusedItem(item(tags = listOf("   ")))
        refusedItem(item(tags = listOf("a\u0000b")))
        refusedItem(item(tags = listOf("a\nb")))
        refusedItem(item(tags = listOf("a\u007Fb")))
        refusedItem(item(tags = listOf("a\u0085b")))
    }

    private fun tags(count: Int, prefix: String = "t") = List(count) { "$prefix$it" }

    private fun tooManyTags(inOneItem: Boolean, block: () -> Unit) =
        assertEquals(inOneItem, assertFailsWith<PackageException.TooManyTags> { block() }.inOneItem)

    @Test
    fun `takes 50 tags in an item and refuses the 51st on both sides`() {
        assertEquals(50, PackageLimits.DEFAULT.maxTagsPerItem)
        assertEquals(tags(50), read(archive(listOf(item(tags = tags(50))))).items.single().tags)
        val over = item(tags = tags(51))
        tooManyTags(inOneItem = true) { read(archive(listOf(over))) }
        tooManyTags(inOneItem = true) { writePackage(MemoryPackage(listOf(over)), wrap) }
        tooManyTags(inOneItem = true) { PackageWriter(Sodium.primitives).checkItem(over) }
    }

    @Test
    fun `counts the tags of an item once merged`() {
        val twice = tags(50) + tags(50, "T") // the same names, in capitals
        assertEquals(50, read(archive(listOf(item(tags = twice)))).items.single().tags.size)
        // The same name in the two forms of Unicode is one tag: the 50th.
        val forms = listOf(Normalizer.Form.NFC, Normalizer.Form.NFD).map { Normalizer.normalize("Đà Lạt", it) }
        assertEquals(50, read(archive(listOf(item(tags = tags(49) + forms)))).items.single().tags.size)
    }

    @Test
    fun `takes 1000 tags as written in an item and refuses one more on both sides`() {
        val same = item(tags = List(OutboxItem.MAX_RAW_LIST) { "một" })
        assertEquals(1_000, same.tags.size)
        assertEquals(listOf("một"), read(archive(listOf(same))).items.single().tags)
        verifyPackage(writePackage(MemoryPackage(listOf(same)), wrap), passwordSecret(pw)).close()

        val over = same.copy(tags = same.tags + "một") // still one tag once merged
        tooManyTags(inOneItem = true) { read(archive(listOf(over))) }
        tooManyTags(inOneItem = true) { writePackage(MemoryPackage(listOf(over)), wrap) }
        tooManyTags(inOneItem = true) { PackageWriter(Sodium.primitives).checkItem(over) }
    }

    @Test
    fun `takes 1000 images in an item and refuses one more on both sides`() {
        fun withImages(count: Int): MemoryPackage {
            val id = uuid()
            val data = byteArrayOf(1, 2, 3)
            val images = List(count) { attachmentInfo(id, data) }
            val item = item(id = id, attachments = images.map { it.id })
            return MemoryPackage(listOf(item), images.associateWith { data })
        }
        val most = withImages(OutboxItem.MAX_RAW_LIST)
        assertEquals(1_000, readPackage(writePackage(most, wrap), passwordSecret(pw)).second.attachments.size)

        val over = withImages(OutboxItem.MAX_RAW_LIST + 1)
        fun refused(block: () -> Unit) =
            assertEquals("images of one item", assertFailsWith<PackageException.TooLarge> { block() }.what)
        refused { read(archive(over.items, over.attachments)) }
        refused { writePackage(over, wrap) }
        refused { PackageWriter(Sodium.primitives).checkItem(over.items.single()) }
    }

    /** The list is dropped while the line is read, before anything else of the item is looked at. */
    @Test
    fun `stops reading a line stuffed with tags or image ids`() {
        fun stuffed(list: String) = zipOf(
            "manifest.json" to manifestBytes(items = 1),
            "items.jsonl" to """{"$list":[${""""a",""".repeat(STUFFED)}"a"],"item_id":5""".encodeToByteArray(),
        )
        // The rest of the line is not even JSON: the limit is met first.
        tooManyTags(inOneItem = true) { read(stuffed("tags")) }
        assertFailsWith<PackageException.TooLarge> { read(stuffed("attachment_ids")) }
    }

    @Test
    fun `takes 10000 different tags in a package`() {
        val items = List(200) { i -> item(tags = tags(50, "t$i-")) }
        verifyPackage(writePackage(MemoryPackage(items), wrap), passwordSecret(pw)).close()
        tooManyTags(inOneItem = false) { writePackage(MemoryPackage(items + item(tags = listOf("x"))), wrap) }
    }

    @Test
    fun `refuses a very long tag at once, however its marks are ordered`() {
        // Review phase-3f-1 #1: putting these marks in order for NFC took hours for one tag of 16 MiB.
        val marks = "a" + (0x0301.toChar().toString() + 0x0316.toChar()).repeat(400_000)
        val took = measureTime { refusedItem(item(tags = listOf(marks))) }
        assertTrue(took < 20.seconds, "took $took")
    }

    @Test
    fun `takes 64 characters in their longest spelling`() {
        // Four code points for one character, the most there are.
        val longest = Normalizer.normalize(0x1F82.toChar().toString().repeat(64), Normalizer.Form.NFD)
        assertEquals(256, longest.length)
        assertEquals(listOf(longest), read(archive(listOf(item(tags = listOf(longest))))).items.single().tags)
    }

    @Test
    fun `refuses a package with more different tags than the limit, on both sides`() {
        assertEquals(10_000, PackageLimits.DEFAULT.maxTags)
        val limits = PackageLimits(maxTags = 3)
        val reader = PackageReader(limits = limits)
        val writer = PackageWriter(limits = limits)
        // Used again, and in another spelling, a tag counts once: three different ones in all.
        val fits = listOf(item(tags = listOf("a", "b")), item(tags = listOf("A", "c")), item(tags = listOf("b", "C")))
        verifyPackage(writePackage(MemoryPackage(fits), wrap), passwordSecret(pw), reader).close()
        writer.write(ByteArrayOutputStream(), MemoryPackage(fits), wrap)
        val over = fits + item(tags = listOf("d"))
        val file = writePackage(MemoryPackage(over), wrap)
        tooManyTags(inOneItem = false) { verifyPackage(file, passwordSecret(pw), reader) }
        tooManyTags(inOneItem = false) { writer.write(ByteArrayOutputStream(), MemoryPackage(over), wrap) }
    }

    @Test
    fun `requires a real time zone offset and non-negative timestamps`() {
        refusedItem(item().copy(tzOffsetMin = 1081))
        refusedItem(item().copy(tzOffsetMin = -1081))
        refusedItem(item().copy(createdAt = -1))
        refusedItem(item().copy(updatedAt = -1))
        val edges = listOf(item().copy(tzOffsetMin = 1080), item().copy(tzOffsetMin = -1080, createdAt = 0))
        assertEquals(2, read(archive(edges)).items.size)
    }

    @Test
    fun `requires sane attachment dimensions, position and time`() {
        val data = Sodium.primitives.randomBytes(100)
        val owner = item()
        val good = attachmentInfo(owner.itemId, data)
        for (bad in listOf(
            good.copy(width = 0), good.copy(height = 0), good.copy(width = -5), good.copy(height = Int.MAX_VALUE),
            good.copy(width = 16_385), good.copy(position = -1), good.copy(createdAt = -1),
        )) {
            val items = listOf(owner.copy(attachmentIds = listOf(bad.id)))
            assertFailsWith<PackageException.ManifestMismatch> { read(archive(items, mapOf(bad to data))) }
            assertFailsWith<PackageException.ManifestMismatch> {
                writePackage(MemoryPackage(items, mapOf(bad to data)), wrap)
            }
        }
        for (ok in listOf(good.copy(width = null, height = null), good.copy(width = 16_384, height = 1))) {
            read(archive(listOf(owner.copy(attachmentIds = listOf(ok.id))), mapOf(ok to data)))
        }
    }

    @Test
    fun `refuses invisible format and separator characters in tag names`() {
        // Look-alikes of a real tag (zero-width space, BOM), text shown reversed (bidi override), hidden line breaks.
        for (bad in listOf(
            "Gia đình\u200B", "a\u200Db", "\u202Eabc", "a\u2066b\u2069", "\uFEFFx", "a\u2028b", "a\u2029b",
        )) {
            refusedItem(item(tags = listOf(bad)))
        }
    }

    @Test
    fun `refuses a lone surrogate in a tag name`() {
        // Only a JSON escape can carry one (UTF-8 cannot): write the line by hand.
        val line = itemsBytes(item(tags = listOf("PLACEHOLDER"))).decodeToString().replace("PLACEHOLDER", "a\\ud800b")
        val zip = zipOf("manifest.json" to manifestBytes(items = 1), "items.jsonl" to line.encodeToByteArray())
        assertFailsWith<PackageException.InvalidItem> { read(zip) }
        assertFailsWith<PackageException.InvalidItem> {
            writePackage(MemoryPackage(listOf(item(tags = listOf("a\uD800b")))), wrap)
        }
    }

    @Test
    fun `counts the 64 tag characters after NFC`() {
        // "\u1EC7" (one character) typed as "e" + two combining marks: still one character.
        val decomposed = "e\u0302\u0323".repeat(64)
        assertEquals(1, read(archive(listOf(item(tags = listOf(decomposed))))).items.single().tags.size)
        refusedItem(item(tags = listOf("e\u0302\u0323".repeat(65))))
    }

    @Test
    fun `requires every attachment to belong to exactly one item with none left over`() {
        val data = Sodium.primitives.randomBytes(100)
        val a = item()
        val b = item()
        val info = attachmentInfo(a.itemId, data)
        // The item refers to an attachment that is not in the manifest.
        assertFailsWith<PackageException.ManifestMismatch> {
            read(archive(listOf(a.copy(attachmentIds = listOf(uuid())))))
        }
        // An attachment that no item refers to.
        assertFailsWith<PackageException.ManifestMismatch> { read(archive(listOf(a), mapOf(info to data))) }
        // Referred to by another item than the one the manifest names.
        assertFailsWith<PackageException.ManifestMismatch> {
            read(archive(listOf(a, b.copy(attachmentIds = listOf(info.id))), mapOf(info to data)))
        }
        // Referred to twice.
        assertFailsWith<PackageException.ManifestMismatch> {
            read(archive(listOf(a.copy(attachmentIds = listOf(info.id, info.id))), mapOf(info to data)))
        }
        // The manifest names an item that is not in the package.
        val orphan = attachmentInfo(uuid(), data)
        assertFailsWith<PackageException.ManifestMismatch> { read(archive(listOf(a), mapOf(orphan to data))) }
        // And the right one passes.
        val ok = read(archive(listOf(a.copy(attachmentIds = listOf(info.id)), b), mapOf(info to data)))
        assertEquals(listOf(info.id), ok.attachments.keys.toList())
    }

    @Test
    fun `accepts only JPEG or WebP image attachments`() {
        val data = Sodium.primitives.randomBytes(100)
        val a = item()
        for (bad in listOf(
            attachmentInfo(a.itemId, data, mime = "image/png"),
            attachmentInfo(a.itemId, data, mime = "text/html"),
            attachmentInfo(a.itemId, data).copy(kind = "video"),
            attachmentInfo(a.itemId, data).copy(itemId = "not-a-uuid"),
        )) {
            assertFailsWith<PackageException.ManifestMismatch> {
                read(archive(listOf(a.copy(attachmentIds = listOf(bad.id))), mapOf(bad to data)))
            }
        }
    }

    @Test
    fun `requires the desktop device id in the manifest`() {
        assertEquals(DEVICE_ID, read(archive(listOf(item()))).manifest?.deviceId)
        assertFailsWith<PackageException.ManifestMismatch> { read(archive(listOf(item()), deviceId = "")) }
        assertFailsWith<PackageException.ManifestMismatch> { read(archive(listOf(item()), deviceId = "a\u0000")) }
    }

    @Test
    fun `rejects an item count that differs from the manifest`() {
        val zip = zipOf(
            "manifest.json" to manifestBytes(items = 2),
            "items.jsonl" to itemsBytes(item()),
        )
        assertFailsWith<PackageException.ManifestMismatch> { read(zip) }
    }

    private companion object {
        const val STUFFED = 3_000_000
    }
}
