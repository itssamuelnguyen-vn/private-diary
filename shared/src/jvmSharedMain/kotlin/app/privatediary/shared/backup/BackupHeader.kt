package app.privatediary.shared.backup

import app.privatediary.shared.container.KdfJson
import app.privatediary.shared.container.WrapJson
import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.requireLiveKey
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.secretEquals
import app.privatediary.shared.crypto.wipe
import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** AD of the two BK wraps (SPEC 7.2): a pass wrap cannot be used as the recovery wrap or the other way round. */
internal object BackupWrapAd {
    const val PASS = "pd-backup-v1|pass"
    const val RECOVERY = "pd-backup-v1|recovery"
}

/** The `.pdbak` header of SPEC 7.2, nothing else (no counts, dates or device name). Unknown fields are refused. */
@Serializable
internal data class PdbakHeader(
    @SerialName("created_at") val createdAt: Long,
    val kdf: KdfJson,
    @SerialName("wrap_pass") val wrapPass: WrapJson,
    @SerialName("wrap_recovery") val wrapRecovery: WrapJson,
)

internal object BackupHeaderCodec {
    private const val ALG = "argon2id13"
    const val SALT_BYTES = 16
    const val BK_BYTES = 32
    private const val NONCE_BYTES = 24
    private const val WRAP_CT_BYTES = BK_BYTES + 16

    private val json = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
    }
    private val b64 = Base64.getEncoder()

    fun encode(header: PdbakHeader): ByteArray =
        json.encodeToString(PdbakHeader.serializer(), header).encodeToByteArray()

    /** Parses and checks sizes and the Argon2id limits of SPEC 6.1 (before any key derivation). */
    fun decode(bytes: ByteArray): Parsed {
        val header = parseJson(bytes)
        ensure(header.kdf.alg == ALG) { BackupException.MalformedHeader("Unknown key derivation") }
        return Parsed(
            header,
            checkedParams(header.kdf),
            salt = bytesOf(header.kdf.salt, SALT_BYTES, "salt"),
            wrapPass = sealedOf(header.wrapPass),
            wrapRecovery = sealedOf(header.wrapRecovery),
        )
    }

    private fun parseJson(bytes: ByteArray): PdbakHeader = try {
        json.decodeFromString(PdbakHeader.serializer(), bytes.decodeToString(throwOnInvalidSequence = true))
    } catch (e: SerializationException) {
        malformed(e)
    } catch (e: IllegalArgumentException) {
        malformed(e)
    } catch (e: CharacterCodingException) {
        malformed(e)
    }

    private fun malformed(cause: Throwable): Nothing = throw BackupException.MalformedHeader("Malformed header", cause)

    /** SPEC 6.1 limits, checked before any key derivation. */
    private fun checkedParams(kdf: KdfJson): KdfParams = try {
        KdfParams.of(kdf.ops, kdf.mem)
    } catch (e: CryptoException.KdfParamsOutOfRange) {
        throw BackupException.UnsafeKdfParams(e)
    }

    class Parsed(
        val header: PdbakHeader,
        val params: KdfParams,
        val salt: ByteArray,
        val wrapPass: Sealed,
        val wrapRecovery: Sealed,
    )

    fun wrapJson(sealed: Sealed) = WrapJson(b64.encodeToString(sealed.nonce), b64.encodeToString(sealed.ciphertext))

    fun saltText(salt: ByteArray): String = b64.encodeToString(salt)

    fun kdfJson(params: KdfParams, salt: ByteArray) =
        KdfJson(ALG, params.opsLimit, params.memLimitBytes, saltText(salt))

    private fun sealedOf(w: WrapJson) =
        Sealed(bytesOf(w.nonce, NONCE_BYTES, "nonce"), bytesOf(w.ct, WRAP_CT_BYTES, "wrap"))

    private fun bytesOf(text: String, size: Int, what: String): ByteArray {
        val bytes = try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            throw BackupException.MalformedHeader("Bad $what", e)
        }
        ensure(bytes.size == size) { BackupException.MalformedHeader("Bad $what size") }
        return bytes
    }
}

/**
 * KEK_rec = kdf(recovery key, id 1, "pdrecov_"), the same key as the keyfile's recovery slot (SPEC 6.2, 7.3): 32
 * bytes. Security: the caller must wipe the returned key once the backup is written.
 */
fun recoveryKek(key: RecoveryKey, sodium: SodiumPrimitives = Sodium.primitives): ByteArray =
    Kdf(sodium).derive(key.bytes, KdfContext.RECOVERY)

/** Wraps a new random BK with KEK_pass and KEK_rec, and builds the header (SPEC 7.2). */
internal fun buildHeader(keys: BackupWrapKeys, bk: ByteArray, createdAt: Long, sodium: SodiumPrimitives): PdbakHeader {
    val aead = Aead(sodium)
    val salt: ByteArray
    val params: KdfParams
    val passKek: ByteArray
    val ownsKek: Boolean // derived here (wiped here) or the caller's (FromKeks: the caller wipes it)
    when (keys) {
        is BackupWrapKeys.FromPassword -> {
            salt = sodium.randomBytes(BackupHeaderCodec.SALT_BYTES)
            params = keys.params
            passKek = Argon2id(sodium).deriveKey(keys.password, salt, keys.params)
            ownsKek = true
        }
        is BackupWrapKeys.FromKeks -> {
            require(keys.salt.size == BackupHeaderCodec.SALT_BYTES) { "salt is 16 bytes" }
            salt = keys.salt
            params = keys.params
            passKek = keys.passKek
            ownsKek = false
        }
    }
    val recoveryKek = when (keys) {
        is BackupWrapKeys.FromPassword -> keys.recoveryKek
        is BackupWrapKeys.FromKeks -> keys.recoveryKek
    }
    try {
        // A wiped (all-zero) KEK would wrap BK so that anyone holding the file opens it (review 4b-1 #2).
        requireLiveKey(passKek, Argon2id.KEY_BYTES, "KEK_pass")
        requireLiveKey(recoveryKek, Argon2id.KEY_BYTES, "KEK_rec")
        return PdbakHeader(
            createdAt = createdAt,
            kdf = BackupHeaderCodec.kdfJson(params, salt),
            wrapPass = BackupHeaderCodec.wrapJson(aead.seal(passKek, bk, BackupWrapAd.PASS.encodeToByteArray())),
            wrapRecovery = BackupHeaderCodec.wrapJson(
                aead.seal(recoveryKek, bk, BackupWrapAd.RECOVERY.encodeToByteArray()),
            ),
        )
    } finally {
        if (ownsKek) passKek.wipe()
    }
}

/** Unwraps BK with the password (Argon2id with the header's checked parameters) or the recovery key. */
internal fun unwrapBk(parsed: BackupHeaderCodec.Parsed, secret: BackupSecret, sodium: SodiumPrimitives): ByteArray {
    val aead = Aead(sodium)
    return when (secret) {
        is BackupSecret.WithPassword -> {
            val kek = Argon2id(sodium).deriveKey(secret.password, parsed.salt, parsed.params)
            try {
                aead.open(kek, parsed.wrapPass, BackupWrapAd.PASS.encodeToByteArray())
            } catch (expectedWrong: CryptoException.AuthenticationFailed) {
                throw BackupException.WrongPassword()
            } finally {
                kek.wipe()
            }
        }
        is BackupSecret.WithRecoveryKey -> {
            val kek = recoveryKek(secret.key, sodium)
            try {
                aead.open(kek, parsed.wrapRecovery, BackupWrapAd.RECOVERY.encodeToByteArray())
            } catch (expectedWrong: CryptoException.AuthenticationFailed) {
                throw BackupException.WrongRecoveryKey()
            } finally {
                kek.wipe()
            }
        }
        is BackupSecret.WithKeks -> unwrapWithBothKeks(aead, parsed, secret, sodium)
    }
}

/**
 * The header must hold KEK_pass's own salt and parameters; then both wraps must open, to the same BK (the writer wraps
 * one BK twice). The second copy is wiped.
 */
private fun unwrapWithBothKeks(
    aead: Aead,
    parsed: BackupHeaderCodec.Parsed,
    secret: BackupSecret.WithKeks,
    sodium: SodiumPrimitives,
): ByteArray {
    requireKdfOf(parsed, secret)
    val fromPass = openOr(BackupException.WrongPassword()) {
        aead.open(secret.passKek, parsed.wrapPass, BackupWrapAd.PASS.encodeToByteArray())
    }
    val fromRecovery = try {
        openOr(BackupException.WrongRecoveryKey()) {
            aead.open(secret.recoveryKek, parsed.wrapRecovery, BackupWrapAd.RECOVERY.encodeToByteArray())
        }
    } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only
        fromPass.wipe()
        throw t
    }
    try {
        if (!secretEquals(fromPass, fromRecovery, sodium)) {
            fromPass.wipe()
            throw BackupException.Corrupted("The two key wraps hold different keys")
        }
    } finally {
        fromRecovery.wipe()
    }
    return fromPass
}

private fun requireKdfOf(parsed: BackupHeaderCodec.Parsed, secret: BackupSecret.WithKeks) {
    if (!parsed.salt.contentEquals(secret.salt) || parsed.params != secret.params) {
        throw BackupException.Corrupted("The header does not hold the salt and parameters of KEK_pass")
    }
}

/** A wrap that does not open means the wrong key; a key of the wrong size stays a programming error (InvalidInput). */
private inline fun openOr(wrong: BackupException, open: () -> ByteArray): ByteArray = try {
    open()
} catch (expectedWrong: CryptoException.AuthenticationFailed) {
    throw wrong
}
