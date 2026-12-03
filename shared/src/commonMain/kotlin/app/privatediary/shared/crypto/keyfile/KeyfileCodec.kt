package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Sealed
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.io.encoding.Base64

/**
 * Reads and writes keyfile.json v1 (SPEC 6.2). The file lives outside the database and is readable before unlock,
 * so it is untrusted input: bounded size, `v` checked first, unknown fields rejected, every length and the KDF
 * parameters validated.
 */
object KeyfileCodec {
    const val VERSION = 1
    const val ALG = "argon2id13"
    const val MAX_BYTES = 64 * 1024

    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        explicitNulls = true
        encodeDefaults = true
    }

    fun encode(keyfile: Keyfile): ByteArray {
        val pass = keyfile.pass
        val recovery = keyfile.recovery.wrapped
        val dto = KeyfileDto(
            v = VERSION,
            kdf = KdfDto(ALG, keyfile.kdf.opsLimit, keyfile.kdf.memLimitBytes),
            pass = PassDto(b64(pass.salt), b64(pass.wrapped.nonce), b64(pass.wrapped.ciphertext)),
            recovery = RecoveryDto(b64(recovery.nonce), b64(recovery.ciphertext)),
            bio = keyfile.bio?.let { BioDto(it.alias, b64(it.iv), b64(it.ciphertext)) },
        )
        return json.encodeToString(KeyfileDto.serializer(), dto).encodeToByteArray()
    }

    /**
     * Throws [CryptoException.MalformedKeyfile], [CryptoException.UnsupportedKeyfileVersion] or
     * [CryptoException.KdfParamsOutOfRange]. Runs no KDF and decrypts nothing.
     */
    fun decode(bytes: ByteArray): Keyfile {
        if (bytes.size > MAX_BYTES) throw CryptoException.MalformedKeyfile("Keyfile too large")
        val dto = parseDto(bytes.decodeToString())
        if (dto.kdf.alg != ALG) throw CryptoException.MalformedKeyfile("Unsupported KDF algorithm")
        return Keyfile(
            kdf = KdfParams.of(dto.kdf.ops, dto.kdf.mem),
            pass = PassSlot(unb64(dto.pass.salt), Sealed(unb64(dto.pass.nonce), unb64(dto.pass.ct))),
            recovery = RecoverySlot(Sealed(unb64(dto.recovery.nonce), unb64(dto.recovery.ct))),
            bio = dto.bio?.let { BioSlot(it.alias, unb64(it.iv), unb64(it.ct)) },
        )
    }

    /** Checks `v` before decoding the rest, so a future format is reported as a version problem. */
    private fun parseDto(text: String): KeyfileDto = try {
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw CryptoException.MalformedKeyfile("Keyfile is not a JSON object")
        checkVersion(root)
        json.decodeFromJsonElement(KeyfileDto.serializer(), root)
    } catch (e: IllegalArgumentException) {
        // kotlinx.serialization.SerializationException is an IllegalArgumentException.
        throw CryptoException.MalformedKeyfile("Malformed keyfile JSON", e)
    }

    private fun checkVersion(root: JsonObject) {
        val version = root["v"] as? JsonPrimitive
        if (version == null || version.isString) throw CryptoException.MalformedKeyfile("Missing or invalid v")
        if (version.intOrNull != VERSION) throw CryptoException.UnsupportedKeyfileVersion()
    }

    private fun b64(bytes: ByteArray): String = Base64.encode(bytes)

    private fun unb64(text: String): ByteArray = try {
        Base64.decode(text)
    } catch (e: IllegalArgumentException) {
        throw CryptoException.MalformedKeyfile("Invalid Base64", e)
    }
}

@Serializable
private class KeyfileDto(
    val v: Int,
    val kdf: KdfDto,
    val pass: PassDto,
    val recovery: RecoveryDto,
    val bio: BioDto?,
)

@Serializable
private class KdfDto(val alg: String, val ops: Long, val mem: Long)

@Serializable
private class PassDto(val salt: String, val nonce: String, val ct: String)

@Serializable
private class RecoveryDto(val nonce: String, val ct: String)

@Serializable
private class BioDto(val alias: String, val iv: String, val ct: String)
