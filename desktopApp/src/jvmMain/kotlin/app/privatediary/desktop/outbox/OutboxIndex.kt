package app.privatediary.desktop.outbox

import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.SealedBox
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** One draft in the index: its id, its own 32-byte key and its state. [key] is wiped when the outbox closes. */
internal class IndexItem(val itemId: String, val key: ByteArray, val state: DraftState) {
    fun withState(newState: DraftState) = IndexItem(itemId, key, newState)

    override fun toString(): String = "IndexItem(itemId=$itemId, key=***)"
}

/**
 * Content of `outbox/index.bin` (SPEC 5.3, 6.5): the device identity with its X25519 secret key, and the key and
 * state of every draft. `peers` (paired phones, phase 6) is part of v1 and always empty until then.
 */
internal class OutboxIndex(
    val deviceId: String,
    val deviceName: String,
    val publicKey: ByteArray,
    val secretKey: ByteArray,
    val items: List<IndexItem>,
) {
    fun withItems(newItems: List<IndexItem>) = OutboxIndex(deviceId, deviceName, publicKey, secretKey, newItems)

    fun withName(name: String) = OutboxIndex(deviceId, name, publicKey, secretKey, items)

    override fun toString(): String = "OutboxIndex(items=${items.size}, keys=***)"
}

/**
 * `index.bin` v1: `"PDIX"` | version u16 big-endian = 1 | nonce 24 B | XChaCha20-Poly1305 with DEK_desktop, AD =
 * the 6 prefix bytes + `"|pd-outbox-index-v1"`. Plaintext: u32 big-endian JSON length | JSON (no secret: ids, states,
 * names, public key) | the 32-byte device secret key | one 32-byte key per item, in the JSON's order. Keys stay in
 * byte arrays (never in a String) and the plaintext buffer is wiped on every path.
 */
internal object OutboxIndexCodec {
    const val FILE_NAME = "index.bin"
    const val VERSION = 1
    const val MAX_FILE_BYTES = 16 * 1024 * 1024
    private val MAGIC = "PDIX".encodeToByteArray()
    private const val PREFIX_BYTES = 6
    private const val LENGTH_BYTES = 4
    private const val KEY_BYTES = 32
    private const val AD_LABEL = "|pd-outbox-index-v1"
    private const val DRAFT = "draft"
    private const val READY = "ready"

    private val json = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
        encodeDefaults = true
    }

    fun encode(index: OutboxIndex, dek: ByteArray, sodium: SodiumPrimitives): ByteArray {
        val dto = IndexDto(
            deviceId = index.deviceId,
            deviceName = index.deviceName,
            publicKey = Base64.encode(index.publicKey),
            items = index.items.map { IndexItemDto(it.itemId, if (it.state == DraftState.READY) READY else DRAFT) },
            peers = emptyList(),
        )
        val text = json.encodeToString(IndexDto.serializer(), dto).encodeToByteArray()
        val plain = ByteBuffer.allocate(LENGTH_BYTES + text.size + KEY_BYTES * (1 + index.items.size))
        val prefix = prefix()
        try {
            plain.putInt(text.size).put(text).put(index.secretKey)
            index.items.forEach { plain.put(it.key) }
            val sealed = Aead(sodium).seal(dek, plain.array(), ad(prefix))
            val out = prefix + sealed.nonce + sealed.ciphertext
            if (out.size > MAX_FILE_BYTES) throw OutboxException.TooLarge("outbox index")
            return out
        } finally {
            plain.array().wipe()
        }
    }

    /** Throws [OutboxException.Corrupted] (wrong DEK, modified, truncated) or [OutboxException.NewerVersion]. */
    fun decode(bytes: ByteArray, dek: ByteArray, sodium: SodiumPrimitives): OutboxIndex {
        ensure(bytes.size >= PREFIX_BYTES + Aead.NONCE_BYTES + Aead.TAG_BYTES)
        ensure(bytes.copyOf(MAGIC.size).contentEquals(MAGIC))
        val version = ByteBuffer.wrap(bytes, MAGIC.size, 2).short.toInt()
        if (version > VERSION) throw OutboxException.NewerVersion()
        ensure(version == VERSION)
        val prefix = bytes.copyOf(PREFIX_BYTES)
        val nonce = bytes.copyOfRange(PREFIX_BYTES, PREFIX_BYTES + Aead.NONCE_BYTES)
        val sealed = Sealed(nonce, bytes.copyOfRange(PREFIX_BYTES + nonce.size, bytes.size))
        val plain = try {
            Aead(sodium).open(dek, sealed, ad(prefix))
        } catch (e: CryptoException) {
            throw OutboxException.Corrupted(e)
        }
        try {
            return parse(plain)
        } finally {
            plain.wipe()
        }
    }

    private fun parse(plain: ByteArray): OutboxIndex {
        val buffer = ByteBuffer.wrap(plain)
        ensure(plain.size >= LENGTH_BYTES)
        val length = buffer.int
        ensure(length >= 0 && length <= plain.size - LENGTH_BYTES)
        val text = ByteArray(length).also { buffer.get(it) }
        val dto = corruptedOnError {
            json.decodeFromString(IndexDto.serializer(), text.decodeToString(throwOnInvalidSequence = true))
        }
        validate(dto)
        ensure(buffer.remaining() == KEY_BYTES * (1 + dto.items.size))
        val secretKey = ByteArray(KEY_BYTES).also { buffer.get(it) }
        val items = dto.items.map { IndexItem(it.itemId, ByteArray(KEY_BYTES).also { k -> buffer.get(k) }, state(it)) }
        return OutboxIndex(dto.deviceId, dto.deviceName, unb64(dto.publicKey), secretKey, items)
    }

    private fun validate(dto: IndexDto) {
        ensure(OutboxIds.isId(dto.deviceId) && DeviceNames.normalize(dto.deviceName) == dto.deviceName)
        ensure(unb64(dto.publicKey).size == SealedBox.PUBLIC_KEY_BYTES && dto.peers.isEmpty())
        ensure(dto.items.size <= OutboxStore.MAX_DRAFTS)
        ensure(dto.items.all { OutboxIds.isId(it.itemId) && it.state in setOf(DRAFT, READY) })
        ensure(dto.items.map { it.itemId }.toSet().size == dto.items.size)
    }

    private fun state(dto: IndexItemDto) = if (dto.state == READY) DraftState.READY else DraftState.DRAFT

    private fun unb64(text: String): ByteArray = try {
        Base64.decode(text)
    } catch (e: IllegalArgumentException) {
        throw OutboxException.Corrupted(e)
    }

    private fun prefix(): ByteArray = MAGIC + byteArrayOf(0, VERSION.toByte())

    private fun ad(prefix: ByteArray): ByteArray = prefix + AD_LABEL.encodeToByteArray()

    private fun ensure(ok: Boolean) {
        if (!ok) throw OutboxException.Corrupted()
    }
}

@Serializable
private class IndexDto(
    @SerialName("device_id") val deviceId: String,
    @SerialName("device_name") val deviceName: String,
    @SerialName("public_key") val publicKey: String,
    val items: List<IndexItemDto>,
    val peers: List<JsonElement>,
)

@Serializable
private class IndexItemDto(@SerialName("item_id") val itemId: String, val state: String)
