package app.privatediary.desktop.outbox

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.SecretStream
import app.privatediary.shared.crypto.SecretStreamCipher
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A draft as stored in `<item_id>.bin` (its state lives in the index). */
internal class StoredDraft(
    val itemId: String,
    val createdAt: Long,
    val updatedAt: Long,
    val revision: Long,
    val content: DraftContent,
    val attachments: List<DraftAttachment>,
) {
    fun toDraft(state: DraftState) = Draft(itemId, state, createdAt, updatedAt, revision, content, attachments)

    override fun toString(): String = "StoredDraft(itemId=$itemId)"
}

/**
 * The per-draft files (SPEC 5.3, 6.5), all encrypted with the draft's own 32-byte key through
 * `crypto_secretstream_xchacha20poly1305` (64 KiB chunks, TAG_FINAL, nothing after it):
 * - `<item_id>.bin`: `"PDOI"` | version u8 = 1 | stream of the draft JSON; AD of the first chunk `"PDOI|1|<item_id>"`.
 * - `<item_id>.<att_id>.bin`: `"PDOA"` | version u8 = 1 | stream of the image; AD `"PDOA|1|<item_id>|<att_id>"`.
 * Each file has its own random stream header. The ids in the AD stop a file from being opened as another draft's or
 * as another attachment. Deleting the draft's key from the index makes every one of its files unreadable.
 */
internal object DraftFiles {
    private const val ITEM_MAGIC = "PDOI"
    private const val ATTACHMENT_MAGIC = "PDOA"
    private const val VERSION: Byte = 1
    private const val PREFIX_BYTES = 5
    private const val MIB = 1024 * 1024
    private const val ENVELOPE_SLACK = 64 * 1024

    /** Draft JSON at most 16 MiB: its `.pdpkg` item line (a subset of it) then fits the 16 MiB line limit. */
    const val MAX_DRAFT_JSON_BYTES = 16 * MIB
    const val MAX_ITEM_FILE_BYTES = MAX_DRAFT_JSON_BYTES + ENVELOPE_SLACK
    const val MAX_ATTACHMENT_FILE_BYTES = 32 * MIB + ENVELOPE_SLACK

    private val json = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
        encodeDefaults = true
    }

    fun itemFileName(itemId: String) = "$itemId.bin"

    fun attachmentFileName(itemId: String, attachmentId: String) = "$itemId.$attachmentId.bin"

    fun encodeDraft(draft: StoredDraft, key: ByteArray, sodium: SodiumPrimitives): ByteArray {
        val plain = json.encodeToString(DraftDto.serializer(), DraftDto.of(draft)).encodeToByteArray()
        try {
            if (plain.size > MAX_DRAFT_JSON_BYTES) throw OutboxException.TooLarge("draft")
            return seal(ITEM_MAGIC, plain, key, itemAd(draft.itemId), sodium)
        } finally {
            plain.wipe()
        }
    }

    /** Throws [OutboxException.Corrupted] (wrong key, modified, truncated, another draft's file). */
    fun decodeDraft(bytes: ByteArray, itemId: String, key: ByteArray, sodium: SodiumPrimitives): StoredDraft {
        val plain = open(ITEM_MAGIC, bytes, key, itemAd(itemId), sodium)
        try {
            val dto = corruptedOnError {
                json.decodeFromString(DraftDto.serializer(), plain.decodeToString(throwOnInvalidSequence = true))
            }
            if (dto.itemId != itemId) throw OutboxException.Corrupted()
            return corruptedOnError { dto.toStored() }
        } finally {
            plain.wipe()
        }
    }

    fun encodeAttachment(
        data: ByteArray,
        itemId: String,
        attachmentId: String,
        key: ByteArray,
        sodium: SodiumPrimitives,
    ): ByteArray = seal(ATTACHMENT_MAGIC, data, key, attachmentAd(itemId, attachmentId), sodium)

    /** The image bytes (the caller wipes them). Throws [OutboxException.Corrupted]. */
    fun decodeAttachment(
        bytes: ByteArray,
        itemId: String,
        attachmentId: String,
        key: ByteArray,
        sodium: SodiumPrimitives,
    ): ByteArray = open(ATTACHMENT_MAGIC, bytes, key, attachmentAd(itemId, attachmentId), sodium)

    private fun seal(magic: String, plain: ByteArray, key: ByteArray, ad: ByteArray, sodium: SodiumPrimitives) =
        prefix(magic) + SecretStreamCipher(sodium).encrypt(key, plain, ad)

    private fun open(
        magic: String,
        bytes: ByteArray,
        key: ByteArray,
        ad: ByteArray,
        sodium: SodiumPrimitives,
    ): ByteArray {
        val prefix = prefix(magic)
        if (bytes.size < PREFIX_BYTES + SecretStream.HEADER_BYTES + SecretStream.ABYTES ||
            !bytes.copyOf(PREFIX_BYTES).contentEquals(prefix)
        ) {
            throw OutboxException.Corrupted()
        }
        return try {
            SecretStreamCipher(sodium).decrypt(key, bytes.copyOfRange(PREFIX_BYTES, bytes.size), ad)
        } catch (e: CryptoException) {
            throw OutboxException.Corrupted(e)
        }
    }

    private fun prefix(magic: String) = magic.encodeToByteArray() + VERSION

    private fun itemAd(itemId: String) = "$ITEM_MAGIC|$VERSION|$itemId".encodeToByteArray()

    private fun attachmentAd(itemId: String, attachmentId: String) =
        "$ATTACHMENT_MAGIC|$VERSION|$itemId|$attachmentId".encodeToByteArray()
}

@Serializable
private class DraftDto(
    @SerialName("item_id") val itemId: String,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("updated_at") val updatedAt: Long,
    val revision: Long,
    @SerialName("entry_date") val entryDate: String,
    @SerialName("tz_offset_min") val tzOffsetMin: Int,
    val title: String,
    val body: String,
    val mood: Int?,
    @SerialName("is_favorite") val isFavorite: Boolean,
    val tags: List<String>,
    val attachments: List<AttachmentDto>,
) {
    fun toStored() = StoredDraft(
        itemId, createdAt, updatedAt, revision,
        DraftContent(entryDate, tzOffsetMin, title, body, mood, isFavorite, tags),
        attachments.map {
            DraftAttachment(it.id, it.mime, it.size, it.sha256, it.width, it.height, it.position, it.createdAt)
        },
    )

    companion object {
        fun of(d: StoredDraft) = DraftDto(
            d.itemId, d.createdAt, d.updatedAt, d.revision, d.content.entryDate, d.content.tzOffsetMin, d.content.title,
            d.content.body, d.content.mood, d.content.isFavorite, d.content.tags,
            d.attachments.map {
                AttachmentDto(it.id, it.mime, it.size, it.sha256, it.width, it.height, it.position, it.createdAt)
            },
        )
    }
}

@Serializable
private class AttachmentDto(
    val id: String,
    val mime: String,
    val size: Long,
    val sha256: String,
    val width: Int?,
    val height: Int?,
    val position: Int,
    @SerialName("created_at") val createdAt: Long,
)
