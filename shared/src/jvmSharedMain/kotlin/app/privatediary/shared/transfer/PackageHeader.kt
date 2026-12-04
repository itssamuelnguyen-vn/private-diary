package app.privatediary.shared.transfer

import app.privatediary.shared.container.ARGON2ID13
import app.privatediary.shared.container.KdfJson
import app.privatediary.shared.container.WrapJson
import app.privatediary.shared.container.ensureThat
import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.SealedBox
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * AD of the transfer password wrap of PK: magic, version and wrap method (SPEC 5.4). The device wrap has no AD of its
 * own (`crypto_box_seal` takes none): the whole prefix, `"wrap"` included, is the AD of the first stream chunk.
 */
internal object PackageWrapAd {
    const val PASS = "PDPK|1|pass"
}

/** A sealed box as written in the header: 80 B (ephemeral public key 32 B + PK 32 B + tag 16 B). */
@Serializable
internal data class SealedJson(val ct: String)

/**
 * The `.pdpkg` header (SPEC 5.4): the wrap method and, for it only, how PK is wrapped. Nothing else: no count, date,
 * device name or public key. Unknown fields, fields of the other method or missing ones are refused.
 */
@Serializable
internal data class PdpkgHeader(
    val wrap: String,
    val kdf: KdfJson? = null,
    @SerialName("wrap_pass") val wrapPass: WrapJson? = null,
    @SerialName("wrap_device") val wrapDevice: SealedJson? = null,
)

/** The header as checked: what [unwrapPk] needs, sizes and SPEC 6.1 limits verified before any key derivation. */
internal sealed class ParsedHeader(val method: WrapMethod) {
    class Password(val params: KdfParams, val salt: ByteArray, val wrap: Sealed) : ParsedHeader(WrapMethod.PASSWORD)

    class Device(val sealed: ByteArray) : ParsedHeader(WrapMethod.DEVICE)
}

internal object PackageHeaderCodec {
    const val PK_BYTES = 32
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 24
    private const val WRAP_CT_BYTES = PK_BYTES + 16
    private const val SEALED_BYTES = PK_BYTES + SealedBox.SEAL_BYTES

    /**
     * SPEC 5.4: a package is opened on the phone, so its Argon2id memory is capped below the 1 GiB of SPEC 6.1, at the
     * desktop's own 256 MiB. Checked before any key derivation, by the reader and the writer alike.
     */
    const val MAX_KDF_MEM_BYTES = 256L * 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = false
        explicitNulls = false
    }
    private val b64 = Base64.getEncoder()

    fun encode(header: PdpkgHeader): ByteArray =
        json.encodeToString(PdpkgHeader.serializer(), header).encodeToByteArray()

    fun decode(bytes: ByteArray): ParsedHeader {
        val header = parseJson(bytes)
        return when (header.wrap) {
            WrapMethod.PASSWORD.json -> passwordHeader(header)
            WrapMethod.DEVICE.json -> deviceHeader(header)
            else -> throw PackageException.MalformedHeader("Unknown wrap method")
        }
    }

    private fun passwordHeader(header: PdpkgHeader): ParsedHeader {
        val kdf = header.kdf
        val wrap = header.wrapPass
        if (kdf == null || wrap == null || header.wrapDevice != null) throw fieldsMismatch()
        ensureThat(kdf.alg == ARGON2ID13) { PackageException.MalformedHeader("Unknown key derivation") }
        return ParsedHeader.Password(
            checkedParams(kdf),
            salt = bytesOf(kdf.salt, SALT_BYTES, "salt"),
            wrap = Sealed(bytesOf(wrap.nonce, NONCE_BYTES, "nonce"), bytesOf(wrap.ct, WRAP_CT_BYTES, "wrap")),
        )
    }

    private fun deviceHeader(header: PdpkgHeader): ParsedHeader {
        val sealed = header.wrapDevice
        if (sealed == null || header.kdf != null || header.wrapPass != null) throw fieldsMismatch()
        return ParsedHeader.Device(bytesOf(sealed.ct, SEALED_BYTES, "sealed key"))
    }

    private fun fieldsMismatch() = PackageException.MalformedHeader("Header fields do not match the wrap method")

    /** Exactly the keys of each method (SPEC 5.4): an explicit `null` for the other method's field is refused too. */
    private val KEYS = mapOf(
        WrapMethod.PASSWORD.json to setOf("wrap", "kdf", "wrap_pass"),
        WrapMethod.DEVICE.json to setOf("wrap", "wrap_device"),
    )

    private fun parseJson(bytes: ByteArray): PdpkgHeader = try {
        val tree = json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true))
        if (tree !is JsonObject) malformed(null)
        val keys = KEYS[(tree["wrap"] as? JsonPrimitive)?.takeIf { it.isString }?.content]
        if (keys != null && tree.keys != keys) throw fieldsMismatch()
        json.decodeFromJsonElement(PdpkgHeader.serializer(), tree)
    } catch (e: SerializationException) {
        malformed(e)
    } catch (e: IllegalArgumentException) {
        malformed(e)
    } catch (e: CharacterCodingException) {
        malformed(e)
    }

    private fun malformed(cause: Throwable?): Nothing =
        throw PackageException.MalformedHeader("Malformed header", cause)

    private fun checkedParams(kdf: KdfJson): KdfParams = try {
        KdfParams.of(kdf.ops, kdf.mem).also(::requirePackageMemory)
    } catch (e: CryptoException.KdfParamsOutOfRange) {
        throw PackageException.UnsafeKdfParams(e)
    }

    private fun requirePackageMemory(params: KdfParams) {
        ensureThat(params.memLimitBytes <= MAX_KDF_MEM_BYTES) { PackageException.UnsafeKdfParams() }
    }

    private fun bytesOf(text: String, size: Int, what: String): ByteArray {
        val bytes = try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            throw PackageException.MalformedHeader("Bad $what", e)
        }
        ensureThat(bytes.size == size) { PackageException.MalformedHeader("Bad $what size") }
        return bytes
    }

    /** Wraps [pk] as [wrap] says and builds the header (SPEC 5.4). A new salt for every password package. */
    fun build(wrap: PackageWrap, pk: ByteArray, sodium: SodiumPrimitives): PdpkgHeader = when (wrap) {
        is PackageWrap.TransferPassword -> {
            requirePackageMemory(wrap.params)
            val salt = sodium.randomBytes(SALT_BYTES)
            val kek = Argon2id(sodium).deriveKey(wrap.password, salt, wrap.params)
            try {
                val sealed = Aead(sodium).seal(kek, pk, PackageWrapAd.PASS.encodeToByteArray())
                PdpkgHeader(
                    wrap = WrapMethod.PASSWORD.json,
                    kdf = KdfJson(
                        ARGON2ID13, wrap.params.opsLimit, wrap.params.memLimitBytes, b64.encodeToString(salt),
                    ),
                    wrapPass = WrapJson(b64.encodeToString(sealed.nonce), b64.encodeToString(sealed.ciphertext)),
                )
            } finally {
                kek.wipe()
            }
        }
        is PackageWrap.ToDevice -> PdpkgHeader(
            wrap = WrapMethod.DEVICE.json,
            wrapDevice = SealedJson(b64.encodeToString(SealedBox(sodium).seal(wrap.devicePublicKey, pk))),
        )
    }
}

/**
 * Unwraps PK with [secret], which must match the header's method (checked before any key derivation). A wrong
 * password or another phone's key: [PackageException.WrongPassword] / [PackageException.NotForThisDevice].
 */
internal fun unwrapPk(parsed: ParsedHeader, secret: PackageSecret, sodium: SodiumPrimitives): ByteArray =
    when {
        parsed is ParsedHeader.Password && secret is PackageSecret.TransferPassword -> {
            val kek = Argon2id(sodium).deriveKey(secret.password, parsed.salt, parsed.params)
            try {
                Aead(sodium).open(kek, parsed.wrap, PackageWrapAd.PASS.encodeToByteArray())
            } catch (expectedWrong: CryptoException.AuthenticationFailed) {
                throw PackageException.WrongPassword()
            } finally {
                kek.wipe()
            }
        }
        parsed is ParsedHeader.Device && secret is PackageSecret.DeviceKey -> try {
            SealedBox(sodium).open(secret.keyPair, parsed.sealed)
        } catch (expectedOther: CryptoException.AuthenticationFailed) {
            throw PackageException.NotForThisDevice()
        }
        else -> throw PackageException.WrongSecretKind()
    }.also { pk ->
        if (pk.size != PackageHeaderCodec.PK_BYTES) {
            pk.wipe()
            throw PackageException.Corrupted("Bad package key")
        }
    }
