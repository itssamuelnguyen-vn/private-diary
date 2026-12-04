package app.privatediary.desktop.outbox

import app.privatediary.desktop.sodium
import app.privatediary.shared.crypto.SealedBox
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * SPEC 5.3, 6.5: `index.bin` (AEAD with DEK_desktop), `<item_id>.bin` and `<item_id>.<att_id>.bin` (secretstream with
 * the draft's own key). Round trip, wrong key, modified data, truncated data, files swapped between drafts.
 */
class OutboxCodecTest {
    private val dek = newDek()
    private val itemId = Uuid7.generate()
    private val attId = Uuid7.generate()
    private val key = sodium.randomBytes(32)

    private fun index(): OutboxIndex {
        val pair = SealedBox(sodium).generateKeyPair()
        return OutboxIndex(
            deviceId = Uuid7.generate(),
            deviceName = "Laptop của An",
            publicKey = pair.publicKey,
            secretKey = pair.secretKey,
            items = listOf(
                IndexItem(itemId, key.copyOf(), DraftState.READY),
                IndexItem(Uuid7.generate(), newDek(), DraftState.DRAFT),
            ),
        )
    }

    private fun draft(id: String = itemId) = StoredDraft(
        itemId = id, createdAt = 1L, updatedAt = 2L, revision = 3L, content = content(),
        attachments = listOf(
            DraftAttachment(attId, "image/jpeg", 4096, "ab".repeat(32), 640, 480, 0, 5L),
        ),
    )

    private fun flipped(bytes: ByteArray, at: Int) = bytes.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }

    @Test
    fun `the index round-trips every field and key`() {
        val original = index()
        val decoded = OutboxIndexCodec.decode(OutboxIndexCodec.encode(original, dek, sodium), dek, sodium)
        assertEquals(original.deviceId, decoded.deviceId)
        assertEquals(original.deviceName, decoded.deviceName)
        assertContentEquals(original.publicKey, decoded.publicKey)
        assertContentEquals(original.secretKey, decoded.secretKey)
        assertEquals(original.items.map { it.itemId to it.state }, decoded.items.map { it.itemId to it.state })
        original.items.zip(decoded.items).forEach { (a, b) -> assertContentEquals(a.key, b.key) }
    }

    @Test
    fun `the index starts with PDIX and version 1 and holds no key in clear`() {
        val original = index()
        val bytes = OutboxIndexCodec.encode(original, dek, sodium)
        assertContentEquals("PDIX".encodeToByteArray() + byteArrayOf(0, 1), bytes.copyOf(6))
        for (secret in listOf(original.secretKey, key)) {
            assertEquals(-1, bytes.toList().windowed(secret.size).indexOfFirst { it == secret.toList() })
        }
    }

    @Test
    fun `two encodings of the same index differ (new nonce)`() {
        val original = index()
        val a = OutboxIndexCodec.encode(original, dek, sodium)
        val b = OutboxIndexCodec.encode(original, dek, sodium)
        assertEquals(false, a.contentEquals(b))
    }

    @Test
    fun `the index refuses a wrong DEK`() {
        val bytes = OutboxIndexCodec.encode(index(), dek, sodium)
        assertFailsWith<OutboxException.Corrupted> { OutboxIndexCodec.decode(bytes, newDek(), sodium) }
    }

    @Test
    fun `the index refuses any modified byte`() {
        val bytes = OutboxIndexCodec.encode(index(), dek, sodium)
        for (at in listOf(0, 3, 6, 10, 29, 30, bytes.size / 2, bytes.size - 1)) {
            assertFailsWith<OutboxException>("byte $at") { OutboxIndexCodec.decode(flipped(bytes, at), dek, sodium) }
        }
    }

    @Test
    fun `the index refuses truncated data`() {
        val bytes = OutboxIndexCodec.encode(index(), dek, sodium)
        for (size in listOf(0, 5, 6, 30, 46, bytes.size - 1)) {
            assertFailsWith<OutboxException.Corrupted>("size $size") {
                OutboxIndexCodec.decode(bytes.copyOf(size), dek, sodium)
            }
        }
    }

    @Test
    fun `an index from a newer version is NewerVersion`() {
        val bytes = OutboxIndexCodec.encode(index(), dek, sodium).also { it[5] = 2 }
        assertFailsWith<OutboxException.NewerVersion> { OutboxIndexCodec.decode(bytes, dek, sodium) }
    }

    @Test
    fun `an index item never prints its key`() {
        val item = IndexItem(itemId, key, DraftState.DRAFT)
        assertEquals("IndexItem(itemId=$itemId, key=***)", item.toString())
        assertEquals("IndexItem(itemId=$itemId, key=***)", item.withState(DraftState.READY).toString())
    }

    @Test
    fun `a draft round-trips`() {
        val original = draft()
        val decoded = DraftFiles.decodeDraft(DraftFiles.encodeDraft(original, key, sodium), itemId, key, sodium)
        assertEquals(original.content, decoded.content)
        assertEquals(original.attachments, decoded.attachments)
        assertEquals(listOf(1L, 2L, 3L), listOf(decoded.createdAt, decoded.updatedAt, decoded.revision))
    }

    @Test
    fun `a draft starts with PDOI and version 1`() {
        val bytes = DraftFiles.encodeDraft(draft(), key, sodium)
        assertContentEquals("PDOI".encodeToByteArray() + byteArrayOf(1), bytes.copyOf(5))
    }

    @Test
    fun `a draft refuses a wrong key, a modified byte and truncation`() {
        val bytes = DraftFiles.encodeDraft(draft(), key, sodium)
        assertFailsWith<OutboxException.Corrupted> { DraftFiles.decodeDraft(bytes, itemId, newDek(), sodium) }
        for (at in listOf(0, 4, 5, 20, 29, bytes.size / 2, bytes.size - 1)) {
            assertFailsWith<OutboxException>("byte $at") {
                DraftFiles.decodeDraft(flipped(bytes, at), itemId, key, sodium)
            }
        }
        for (size in listOf(0, 4, 5, 29, 46, bytes.size - 1)) {
            assertFailsWith<OutboxException.Corrupted>("size $size") {
                DraftFiles.decodeDraft(bytes.copyOf(size), itemId, key, sodium)
            }
        }
        assertFailsWith<OutboxException.Corrupted> { DraftFiles.decodeDraft(bytes + 0, itemId, key, sodium) }
    }

    @Test
    fun `a draft file renamed to another draft does not open (item id is AD)`() {
        val other = Uuid7.generate()
        val bytes = DraftFiles.encodeDraft(draft(), key, sodium)
        assertFailsWith<OutboxException.Corrupted> { DraftFiles.decodeDraft(bytes, other, key, sodium) }
    }

    @Test
    fun `an attachment round-trips, across several chunks`() {
        val data = imageBytes(200_000)
        val bytes = DraftFiles.encodeAttachment(data, itemId, attId, key, sodium)
        assertContentEquals("PDOA".encodeToByteArray() + byteArrayOf(1), bytes.copyOf(5))
        assertContentEquals(data, DraftFiles.decodeAttachment(bytes, itemId, attId, key, sodium))
    }

    @Test
    fun `an attachment refuses a wrong key, a modified byte and truncation`() {
        val bytes = DraftFiles.encodeAttachment(imageBytes(100_000), itemId, attId, key, sodium)
        assertFailsWith<OutboxException.Corrupted> {
            DraftFiles.decodeAttachment(bytes, itemId, attId, newDek(), sodium)
        }
        for (at in listOf(0, 5, 29, 70_000, bytes.size - 1)) {
            assertFailsWith<OutboxException>("byte $at") {
                DraftFiles.decodeAttachment(flipped(bytes, at), itemId, attId, key, sodium)
            }
        }
        for (size in listOf(0, 5, 29, 65_600, bytes.size - 1)) {
            assertFailsWith<OutboxException.Corrupted>("size $size") {
                DraftFiles.decodeAttachment(bytes.copyOf(size), itemId, attId, key, sodium)
            }
        }
    }

    @Test
    fun `an attachment moved to another draft or id does not open (item id and attachment id are AD)`() {
        val bytes = DraftFiles.encodeAttachment(imageBytes(), itemId, attId, key, sodium)
        assertFailsWith<OutboxException.Corrupted> {
            DraftFiles.decodeAttachment(bytes, Uuid7.generate(), attId, key, sodium)
        }
        assertFailsWith<OutboxException.Corrupted> {
            DraftFiles.decodeAttachment(bytes, itemId, Uuid7.generate(), key, sodium)
        }
    }
}
