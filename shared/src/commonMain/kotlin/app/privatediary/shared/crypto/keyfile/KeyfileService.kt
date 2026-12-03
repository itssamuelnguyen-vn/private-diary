package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Dek
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.KeyWrapAd
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.secretEquals
import app.privatediary.shared.crypto.wipe

/**
 * Android key tree (SPEC 6.2, 6.3): one random DEK, wrapped separately with KEK_pass (Argon2id) and KEK_rec
 * (kdf "pdrecov_" from the recovery key). The `bio` slot is produced by the app's Keystore layer and only
 * attached/removed here.
 *
 * Every KEK is wiped right after use. The returned DEK belongs to the caller (`SessionManager`).
 * Each new keyfile is test-opened with its own new KEK before it is returned (SPEC 6.2, `.prev` rule).
 */
class KeyfileService(private val sodium: SodiumPrimitives = Sodium.primitives) {
    private val aead = Aead(sodium)
    private val argon = Argon2id(sodium)
    private val kdf = Kdf(sodium)

    /** First-time setup result. [recoveryKey] is shown once, then [RecoveryKey.close]d. */
    class Created(val keyfile: Keyfile, val dek: ByteArray, val recoveryKey: RecoveryKey)

    class RotatedRecovery(val keyfile: Keyfile, val recoveryKey: RecoveryKey)

    fun create(password: Password, params: KdfParams): Created {
        val dek = sodium.randomBytes(Dek.SIZE_BYTES)
        val recoveryKey = RecoveryKey.generate(sodium)
        var created: Created? = null
        try {
            val keyfile = Keyfile(params, wrapPass(dek, password, params), wrapRecovery(dek, recoveryKey), bio = null)
            created = Created(keyfile, dek, recoveryKey)
            return created
        } finally {
            if (created == null) {
                dek.wipe()
                recoveryKey.close()
            }
        }
    }

    /** Throws [CryptoException.WrongPassword] for a wrong password or a modified `pass` slot. */
    fun unlockWithPassword(keyfile: Keyfile, password: Password): ByteArray {
        val kek = argon.deriveKey(password, keyfile.pass.salt, keyfile.kdf)
        return try {
            aead.open(kek, keyfile.pass.wrapped, KeyWrapAd.PASS.encodeToByteArray())
        } catch (e: CryptoException.AuthenticationFailed) {
            throw CryptoException.WrongPassword(e)
        } finally {
            kek.wipe()
        }
    }

    /** Throws [CryptoException.WrongRecoveryKey] for a wrong recovery key or a modified `recovery` slot. */
    fun unlockWithRecoveryKey(keyfile: Keyfile, recoveryKey: RecoveryKey): ByteArray {
        val kek = kdf.derive(recoveryKey.bytes, KdfContext.RECOVERY)
        return try {
            aead.open(kek, keyfile.recovery.wrapped, KeyWrapAd.RECOVERY.encodeToByteArray())
        } catch (e: CryptoException.AuthenticationFailed) {
            throw CryptoException.WrongRecoveryKey(e)
        } finally {
            kek.wipe()
        }
    }

    /*
     * No function below takes a bare DEK (review finding 1): each one derives the DEK itself from a credential,
     * re-wraps it, and wipes it. A DEK that the lock flow already wiped (SPEC 6.6), or any other wrong 32 bytes,
     * can therefore never end up in a new slot.
     */

    /** Changes the password: the old one must be correct; new salt; DEK and database unchanged (SPEC 6.3). */
    fun changePassword(keyfile: Keyfile, oldPassword: Password, newPassword: Password): Keyfile =
        withDek(unlockWithPassword(keyfile, oldPassword)) { dek -> rewrapPass(keyfile, dek, newPassword) }

    /**
     * Sets a new password right after a recovery-key unlock (SPEC 6.3). Throws [CryptoException.WrongRecoveryKey]
     * if [recoveryKey] does not open this keyfile.
     */
    fun resetPassword(keyfile: Keyfile, recoveryKey: RecoveryKey, newPassword: Password): Keyfile =
        withDek(unlockWithRecoveryKey(keyfile, recoveryKey)) { dek -> rewrapPass(keyfile, dek, newPassword) }

    /**
     * New recovery key: the old one stops working with this keyfile (old backups still open with it, SPEC 6.3).
     * Needs the current password, so a phone left unlocked (or unlocked by fingerprint) is not enough to mint a key
     * that opens everything. Throws [CryptoException.WrongPassword] for a wrong password.
     */
    fun rotateRecoveryKey(keyfile: Keyfile, password: Password): RotatedRecovery =
        withDek(unlockWithPassword(keyfile, password)) { dek ->
            val recoveryKey = RecoveryKey.generate(sodium)
            var rotated: RotatedRecovery? = null
            try {
                rotated = RotatedRecovery(
                    Keyfile(keyfile.kdf, keyfile.pass, wrapRecovery(dek, recoveryKey), keyfile.bio),
                    recoveryKey,
                )
                rotated
            } finally {
                if (rotated == null) recoveryKey.close()
            }
        }

    /** Attaches ([bio] non-null) or removes the fingerprint slot; the other slots are unchanged. */
    fun setBio(keyfile: Keyfile, bio: BioSlot?): Keyfile = keyfile.withBio(bio)

    private fun rewrapPass(keyfile: Keyfile, dek: ByteArray, newPassword: Password): Keyfile =
        Keyfile(keyfile.kdf, wrapPass(dek, newPassword, keyfile.kdf), keyfile.recovery, keyfile.bio)

    private fun wrapPass(dek: ByteArray, password: Password, params: KdfParams): PassSlot {
        val salt = sodium.randomBytes(Argon2id.SALT_BYTES)
        val kek = argon.deriveKey(password, salt, params)
        return try {
            PassSlot(salt, wrapAndVerify(kek, dek, KeyWrapAd.PASS))
        } finally {
            kek.wipe()
        }
    }

    private fun wrapRecovery(dek: ByteArray, recoveryKey: RecoveryKey): RecoverySlot {
        val kek = kdf.derive(recoveryKey.bytes, KdfContext.RECOVERY)
        return try {
            RecoverySlot(wrapAndVerify(kek, dek, KeyWrapAd.RECOVERY))
        } finally {
            kek.wipe()
        }
    }

    /** Wraps, then opens again with the same KEK: the new slot is known to open before it is ever written. */
    private fun wrapAndVerify(kek: ByteArray, dek: ByteArray, ad: String): Sealed {
        if (dek.size != Dek.SIZE_BYTES) throw CryptoException.InvalidInput("Wrong DEK size")
        val adBytes = ad.encodeToByteArray()
        val sealed = aead.seal(kek, dek, adBytes)
        val check = aead.open(kek, sealed, adBytes)
        try {
            if (!secretEquals(check, dek, sodium)) throw CryptoException.AuthenticationFailed()
        } finally {
            check.wipe()
        }
        return sealed
    }
}

/** Runs [block] with a DEK that this service derived itself, then wipes it. */
private inline fun <T> withDek(dek: ByteArray, block: (ByteArray) -> T): T =
    try {
        block(dek)
    } finally {
        dek.wipe()
    }
