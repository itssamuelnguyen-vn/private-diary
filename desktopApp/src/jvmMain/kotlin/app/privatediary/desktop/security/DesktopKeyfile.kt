package app.privatediary.desktop.security

import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Dek
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.keyfile.PassSlot
import kotlin.io.encoding.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Content of `desktop_keyfile.json` v1 (SPEC 6.5): DEK_desktop wrapped with KEK_pass = Argon2id(password, salt), and
 * optionally ([dpapi], "remember on this Windows account", SPEC 5.1 step 4, defined in phase 5c without changing the
 * version) with KEK_dpapi. Every size is checked on construction ([PassSlot], [DpapiSlot]).
 */
class DesktopKeyfile(val kdf: KdfParams, val pass: PassSlot, val dpapi: DpapiSlot? = null) {
    /** The same keyfile with [slot] as its Windows account slot (null removes it). */
    fun withDpapi(slot: DpapiSlot?): DesktopKeyfile = DesktopKeyfile(kdf, pass, slot)

    override fun toString(): String = "DesktopKeyfile($kdf, pass=***, dpapi=${if (dpapi == null) "none" else "***"})"
}

/**
 * The Windows account slot (SPEC 6.5): [blob] is KEK_dpapi (32 random bytes) protected by Windows DPAPI for the
 * current account; [wrapped] is DEK_desktop sealed with KEK_dpapi (XChaCha20-Poly1305, AD [DesktopKeyWrapAd.DPAPI]).
 * Sizes are checked on construction: blob 1..[MAX_BLOB_BYTES], nonce 24 B, ct 48 B; otherwise
 * [CryptoException.MalformedKeyfile].
 */
class DpapiSlot(val blob: ByteArray, val wrapped: Sealed) {
    init {
        val wrongSize = blob.isEmpty() || blob.size > MAX_BLOB_BYTES ||
            wrapped.nonce.size != Aead.NONCE_BYTES || wrapped.ciphertext.size != Dek.SIZE_BYTES + Aead.TAG_BYTES
        if (wrongSize) throw CryptoException.MalformedKeyfile("Wrong length in the dpapi slot")
    }

    override fun toString(): String = "DpapiSlot(***)"

    companion object {
        /** A DPAPI blob of a 32-byte secret is about 200–300 bytes; far more is refused before any call. */
        const val MAX_BLOB_BYTES: Int = 4096
    }
}

/** AD when wrapping DEK_desktop: differs from the Android `pd-keywrap-v1|pass`, so slots never cross apps. */
object DesktopKeyWrapAd {
    const val PASS: String = "pd-desktop-keywrap-v1|pass"

    /** The Windows account slot (SPEC 6.5): a slot cannot be opened as the other one. */
    const val DPAPI: String = "pd-desktop-keywrap-v1|dpapi"
}

/**
 * Reads and writes desktop_keyfile.json v1. The file is readable before unlock, so it is untrusted input: bounded
 * size, `v` checked first, unknown or missing fields rejected, every length and the KDF parameters validated
 * (SPEC 6.1, 6.2). Throws [CryptoException.MalformedKeyfile], [CryptoException.UnsupportedKeyfileVersion] or
 * [CryptoException.KdfParamsOutOfRange]; runs no KDF.
 */
object DesktopKeyfileCodec {
    const val FILE_NAME: String = "desktop_keyfile.json"
    const val VERSION: Int = 1
    const val ALG: String = "argon2id13"
    const val MAX_BYTES: Int = 64 * 1024

    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        explicitNulls = true
        encodeDefaults = true
    }

    fun encode(keyfile: DesktopKeyfile): ByteArray {
        val pass = keyfile.pass
        val dto = DesktopKeyfileDto(
            v = VERSION,
            kdf = KdfDto(ALG, keyfile.kdf.opsLimit, keyfile.kdf.memLimitBytes),
            pass = PassDto(b64(pass.salt), b64(pass.wrapped.nonce), b64(pass.wrapped.ciphertext)),
            dpapi = keyfile.dpapi?.let { DpapiDto(b64(it.blob), b64(it.wrapped.nonce), b64(it.wrapped.ciphertext)) },
        )
        return json.encodeToString(DesktopKeyfileDto.serializer(), dto).encodeToByteArray()
    }

    fun decode(bytes: ByteArray): DesktopKeyfile {
        if (bytes.size > MAX_BYTES) throw CryptoException.MalformedKeyfile("Keyfile too large")
        val dto = parseDto(bytes)
        if (dto.kdf.alg != ALG) throw CryptoException.MalformedKeyfile("Unsupported KDF algorithm")
        return DesktopKeyfile(
            kdf = KdfParams.of(dto.kdf.ops, dto.kdf.mem),
            pass = PassSlot(unb64(dto.pass.salt), Sealed(unb64(dto.pass.nonce), unb64(dto.pass.ct))),
            dpapi = dto.dpapi?.let { DpapiSlot(unb64(it.blob), Sealed(unb64(it.nonce), unb64(it.ct))) },
        )
    }

    private fun parseDto(bytes: ByteArray): DesktopKeyfileDto = try {
        val root = json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
            ?: throw CryptoException.MalformedKeyfile("Keyfile is not a JSON object")
        checkVersion(root)
        json.decodeFromJsonElement(DesktopKeyfileDto.serializer(), root)
    } catch (e: IllegalArgumentException) {
        // kotlinx.serialization.SerializationException is an IllegalArgumentException.
        throw CryptoException.MalformedKeyfile("Malformed keyfile JSON", e)
    } catch (e: CharacterCodingException) {
        throw CryptoException.MalformedKeyfile("Keyfile is not UTF-8", e)
    }

    /**
     * The integer `v` that [bytes] declares, or null when the bytes are not a JSON object with an integer `v`. Runs
     * no other check: only used to tell a keyfile from a newer app version (SPEC 6.5).
     */
    fun declaredVersion(bytes: ByteArray): Int? = try {
        val root = json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
        (root?.get("v") as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
    } catch (expected: IllegalArgumentException) {
        null
    } catch (expected: CharacterCodingException) {
        null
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
private class DesktopKeyfileDto(val v: Int, val kdf: KdfDto, val pass: PassDto, val dpapi: DpapiDto?)

@Serializable
private class DpapiDto(val blob: String, val nonce: String, val ct: String)

@Serializable
private class KdfDto(val alg: String, val ops: Long, val mem: Long)

@Serializable
private class PassDto(val salt: String, val nonce: String, val ct: String)
