package app.privatediary.shared.crypto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.io.encoding.Base64

/**
 * KEK_pass as kept for backups (SPEC 7.3): the key derived from the password with [salt] and [params], which a backup
 * header needs to be opened with that password. Security: [kek] is secret. The copy takes the given array itself (no
 * copy): [close] wipes it, so the caller must not use or wipe that array afterwards. [salt] is not secret.
 */
class PassKekCopy(kek: ByteArray, val salt: ByteArray, val params: KdfParams) : AutoCloseable {
    private val key = kek
    private var closed = false

    /** The key itself (the constructor's array, not a copy). Throws [IllegalStateException] after [close]. */
    val kek: ByteArray
        get() {
            check(!closed) { "PassKekCopy already closed" }
            return key
        }

    /** Wipes [kek] (the caller's array too, since it is the same array). Idempotent. */
    override fun close() {
        closed = true
        key.wipe()
    }

    override fun toString(): String = "PassKekCopy(***)"
}

/**
 * The copies of KEK_pass and KEK_rec kept in `settings_secure` (SPEC 7.3), so backups (manual and automatic) wrap
 * their key without asking for the password or the recovery key again. Copy format version 1, one JSON text per copy:
 *
 * - KEK_pass: `{"v":1,"kdf":{"alg":"argon2id13","ops":…,"mem":…},"salt":"<b64>","nonce":"<b64>","ct":"<b64>"}`
 * - KEK_rec: `{"v":1,"nonce":"<b64>","ct":"<b64>"}`
 *
 * `ct` = XChaCha20-Poly1305 of the 32-byte KEK with a new random nonce on every seal, under kdf(DEK, id 2,
 * "pdbackup") ([KdfContext.BACKUP]), never the DEK itself. AD: `"pd-kekcopy-v1|recovery"` for KEK_rec;
 * `"pd-kekcopy-v1|pass|argon2id13|<ops>|<mem>|"` followed by the 16 salt bytes for KEK_pass, so a copy cannot move
 * to the other slot and its salt and parameters cannot be changed. A stored copy is untrusted input: bounded size,
 * `v` checked first, unknown fields rejected, every length and the Argon2id parameters (SPEC 6.1) checked before
 * anything is decrypted.
 */
class KekCopies(private val sodium: SodiumPrimitives = Sodium.primitives) {
    private val aead = Aead(sodium)
    private val kdf = Kdf(sodium)

    /**
     * The stored text of [copy], sealed under [dek]'s backup subkey. Neither [dek] nor [copy] is wiped: the caller
     * still owns both. Throws [CryptoException.InvalidInput] for a key or salt of the wrong size or an all-zero key,
     * [IllegalStateException] if [copy] is closed.
     */
    fun sealPass(dek: ByteArray, copy: PassKekCopy): String {
        requireLiveKey(copy.kek, KEK_BYTES, "KEK_pass")
        requireSize(copy.salt, SALT_BYTES, "KEK_pass salt")
        val sealed = withSubkey(dek) { aead.seal(it, copy.kek, passAd(copy.salt, copy.params)) }
        val dto = PassCopyDto(
            VERSION, KdfDto(ALG, copy.params.opsLimit, copy.params.memLimitBytes), b64(copy.salt),
            b64(sealed.nonce), b64(sealed.ciphertext),
        )
        return json.encodeToString(PassCopyDto.serializer(), dto)
    }

    /**
     * Opens a KEK_pass copy; the caller closes the result. Throws [CryptoException.MalformedKekCopy],
     * [CryptoException.KdfParamsOutOfRange] or [CryptoException.AuthenticationFailed].
     */
    fun openPass(dek: ByteArray, stored: String): PassKekCopy {
        val dto = decode(stored, PassCopyDto.serializer())
        if (dto.kdf.alg != ALG) throw CryptoException.MalformedKekCopy("Unsupported KDF algorithm")
        val params = KdfParams.of(dto.kdf.ops, dto.kdf.mem)
        val salt = unb64(dto.salt, SALT_BYTES)
        val sealed = sealedOf(dto.nonce, dto.ct)
        val kek = withSubkey(dek) { aead.open(it, sealed, passAd(salt, params)) }
        return PassKekCopy(kek, salt, params)
    }

    /**
     * The stored text of KEK_rec [kek], sealed under [dek]'s backup subkey. Neither array is wiped: the caller still
     * owns both. Throws [CryptoException.InvalidInput] for a key of the wrong size or an all-zero key.
     */
    fun sealRecovery(dek: ByteArray, kek: ByteArray): String {
        requireLiveKey(kek, KEK_BYTES, "KEK_rec")
        val sealed = withSubkey(dek) { aead.seal(it, kek, RECOVERY_AD) }
        val dto = RecoveryCopyDto(VERSION, b64(sealed.nonce), b64(sealed.ciphertext))
        return json.encodeToString(RecoveryCopyDto.serializer(), dto)
    }

    /**
     * Opens a KEK_rec copy; the caller wipes the result. Throws [CryptoException.MalformedKekCopy] or
     * [CryptoException.AuthenticationFailed].
     */
    fun openRecovery(dek: ByteArray, stored: String): ByteArray {
        val dto = decode(stored, RecoveryCopyDto.serializer())
        val sealed = sealedOf(dto.nonce, dto.ct)
        return withSubkey(dek) { aead.open(it, sealed, RECOVERY_AD) }
    }

    private inline fun <T> withSubkey(dek: ByteArray, block: (ByteArray) -> T): T {
        requireLiveKey(dek, Dek.SIZE_BYTES, "DEK")
        val subkey = kdf.derive(dek, KdfContext.BACKUP)
        try {
            return block(subkey)
        } finally {
            subkey.wipe()
        }
    }

    private fun passAd(salt: ByteArray, params: KdfParams): ByteArray =
        "$AD_PREFIX|pass|$ALG|${params.opsLimit}|${params.memLimitBytes}|".encodeToByteArray() + salt

    private fun sealedOf(nonce: String, ct: String) =
        Sealed(unb64(nonce, Aead.NONCE_BYTES), unb64(ct, KEK_BYTES + Aead.TAG_BYTES))

    /**
     * Checks the size and `v` before decoding the rest, so a future or hostile format is never misread; then accepts
     * only the exact text [sealPass]/[sealRecovery] write for these values (no duplicate keys, quoted or padded
     * numbers, extra spaces), so there is one spelling per copy (review 4b-1 #6).
     */
    private fun <T> decode(stored: String, serializer: kotlinx.serialization.KSerializer<T>): T {
        if (stored.length > MAX_STORED_CHARS) throw CryptoException.MalformedKekCopy("KEK copy too large")
        val root = parseVersion1(stored)
        val dto = try {
            json.decodeFromJsonElement(serializer, root)
        } catch (e: IllegalArgumentException) {
            // kotlinx.serialization.SerializationException is an IllegalArgumentException.
            throw CryptoException.MalformedKekCopy("Malformed KEK copy", e)
        }
        return dto.also { requireCanonical(json.encodeToString(serializer, it), stored) }
    }


    private fun parseVersion1(stored: String): JsonObject {
        val root = try {
            json.parseToJsonElement(stored)
        } catch (e: IllegalArgumentException) {
            throw CryptoException.MalformedKekCopy("Malformed KEK copy", e)
        }
        val version = (root as? JsonObject)?.get("v") as? JsonPrimitive
        val isVersion1 = version != null && !version.isString && version.intOrNull == VERSION
        if (root !is JsonObject || !isVersion1) throw CryptoException.MalformedKekCopy("Not KEK copy format version 1")
        return root
    }

    private fun b64(bytes: ByteArray): String = Base64.encode(bytes)

    private fun unb64(text: String, size: Int): ByteArray {
        val bytes = try {
            Base64.decode(text)
        } catch (e: IllegalArgumentException) {
            throw CryptoException.MalformedKekCopy("Invalid Base64", e)
        }
        if (bytes.size != size) throw CryptoException.MalformedKekCopy("Wrong field size")
        return bytes
    }

    companion object {
        const val VERSION = 1
        const val KEK_BYTES = 32
        const val SALT_BYTES = Argon2id.SALT_BYTES
        const val MAX_STORED_CHARS = 4 * 1024
        private const val ALG = "argon2id13"
        private const val AD_PREFIX = "pd-kekcopy-v1"
        private val RECOVERY_AD = "$AD_PREFIX|recovery".encodeToByteArray()

        private val json = Json {
            ignoreUnknownKeys = false
            isLenient = false
            explicitNulls = true
            encodeDefaults = true
        }
    }
}

@Serializable
private class PassCopyDto(val v: Int, val kdf: KdfDto, val salt: String, val nonce: String, val ct: String)

@Serializable
private class RecoveryCopyDto(val v: Int, val nonce: String, val ct: String)

@Serializable
private class KdfDto(val alg: String, val ops: Long, val mem: Long)

/** The stored text must be exactly what this format writes for its values (review 4b-1 #6). */
private fun requireCanonical(written: String, stored: String) {
    if (written != stored) throw CryptoException.MalformedKekCopy("KEK copy not in its canonical form")
}
