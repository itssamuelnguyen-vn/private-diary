package app.privatediary.desktop.security

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.keyfile.PassSlot
import kotlin.io.encoding.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Content of `desktop_keyfile.json` v1 (SPEC 6.5): DEK_desktop wrapped with KEK_pass = Argon2id(password, salt).
 * The `dpapi` slot (optional "remember on this Windows account", SPEC 5.1 step 4) is part of v1 but always null
 * until phase 5c defines it. Every size is checked on construction ([PassSlot]).
 */
class DesktopKeyfile(val kdf: KdfParams, val pass: PassSlot) {
    override fun toString(): String = "DesktopKeyfile($kdf, pass=***)"
}

/** AD when wrapping DEK_desktop: differs from the Android `pd-keywrap-v1|pass`, so slots never cross apps. */
object DesktopKeyWrapAd {
    const val PASS: String = "pd-desktop-keywrap-v1|pass"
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
            dpapi = null,
        )
        return json.encodeToString(DesktopKeyfileDto.serializer(), dto).encodeToByteArray()
    }

    fun decode(bytes: ByteArray): DesktopKeyfile {
        if (bytes.size > MAX_BYTES) throw CryptoException.MalformedKeyfile("Keyfile too large")
        val dto = parseDto(bytes)
        val problem = when {
            dto.kdf.alg != ALG -> "Unsupported KDF algorithm"
            dto.dpapi != null -> "DPAPI slot not supported yet"
            else -> null
        }
        if (problem != null) throw CryptoException.MalformedKeyfile(problem)
        return DesktopKeyfile(
            kdf = KdfParams.of(dto.kdf.ops, dto.kdf.mem),
            pass = PassSlot(unb64(dto.pass.salt), Sealed(unb64(dto.pass.nonce), unb64(dto.pass.ct))),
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
private class DesktopKeyfileDto(val v: Int, val kdf: KdfDto, val pass: PassDto, val dpapi: JsonElement?)

@Serializable
private class KdfDto(val alg: String, val ops: Long, val mem: Long)

@Serializable
private class PassDto(val salt: String, val nonce: String, val ct: String)
