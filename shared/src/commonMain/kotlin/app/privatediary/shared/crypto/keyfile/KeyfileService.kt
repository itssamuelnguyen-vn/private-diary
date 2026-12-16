package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Dek
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.KeyWrapAd
import app.privatediary.shared.crypto.PassKekCopy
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
 * Every KEK is wiped right after use, except the copies handed out for backups (SPEC 7.3: [Created], [Opened],
 * [Rewrapped]), which the caller seals into settings_secure ([KekCopies]) and then closes. The returned DEK belongs to
 * the caller (`SessionManager`). Each new keyfile is test-opened with its own new KEK before it is returned (SPEC 6.2,
 * `.prev` rule).
 */
// TooManyFunctions: one public function per key flow of SPEC 6.3 plus the slot builders they share.
@Suppress("TooManyFunctions")
class KeyfileService(private val sodium: SodiumPrimitives = Sodium.primitives) {
    private val aead = Aead(sodium)
    private val argon = Argon2id(sodium)
    private val kdf = Kdf(sodium)

    /**
     * First-time setup result. [recoveryKey] is shown once, then [RecoveryKey.close]d. [passKek] and [recoveryKek] are
     * the copies kept for backups (SPEC 7.3): the caller seals them, then closes [passKek] and wipes [recoveryKek].
     */
    class Created(
        val keyfile: Keyfile,
        val dek: ByteArray,
        val recoveryKey: RecoveryKey,
        val passKek: PassKekCopy,
        val recoveryKek: ByteArray,
    )

    /** A password unlock: the DEK (for the session) and the copy of KEK_pass (SPEC 7.3), which the caller closes. */
    class Opened(val dek: ByteArray, val passKek: PassKekCopy)

    /**
     * A keyfile with a new `pass` slot and the copies for backups (SPEC 7.3): [passKek] always, [recoveryKek] when the
     * recovery key was given. [close] wipes both copies; [keyfile] stays usable.
     */
    class Rewrapped(val keyfile: Keyfile, val passKek: PassKekCopy, val recoveryKek: ByteArray?) : AutoCloseable {
        override fun close() {
            passKek.close()
            recoveryKek?.wipe()
        }

        override fun toString(): String = "Rewrapped(***)"
    }

    /**
     * A keyfile with a new `recovery` slot. [recoveryKey] is shown once; [recoveryKek] is the copy kept for backups
     * (SPEC 7.3). [close] wipes both; [keyfile] stays usable.
     */
    class RotatedRecovery(val keyfile: Keyfile, val recoveryKey: RecoveryKey, val recoveryKek: ByteArray) :
        AutoCloseable {
        override fun close() {
            recoveryKey.close()
            recoveryKek.wipe()
        }

        override fun toString(): String = "RotatedRecovery(***)"
    }

    fun create(password: Password, params: KdfParams): Created {
        val dek = sodium.randomBytes(Dek.SIZE_BYTES)
        val recoveryKey = RecoveryKey.generate(sodium)
        var pass: Pair<PassSlot, PassKekCopy>? = null
        var recovery: Pair<RecoverySlot, ByteArray>? = null
        var created: Created? = null
        try {
            pass = wrapPass(dek, password, params)
            recovery = wrapRecovery(dek, recoveryKey)
            val keyfile = Keyfile(params, pass.first, recovery.first, bio = null)
            created = Created(keyfile, dek, recoveryKey, pass.second, recovery.second)
            return created
        } finally {
            if (created == null) {
                dek.wipe()
                recoveryKey.close()
                pass?.second?.close()
                recovery?.second?.wipe()
            }
        }
    }

    /** Throws [CryptoException.WrongPassword] for a wrong password or a modified `pass` slot. */
    fun unlockWithPassword(keyfile: Keyfile, password: Password): ByteArray {
        val opened = openWithPassword(keyfile, password)
        opened.passKek.close()
        return opened.dek
    }

    /**
     * [unlockWithPassword] that also hands out the copy of KEK_pass with the keyfile's salt and parameters (SPEC 7.3),
     * from the same single Argon2id run. Throws [CryptoException.WrongPassword]; then nothing is returned.
     */
    fun openWithPassword(keyfile: Keyfile, password: Password): Opened {
        val kek = argon.deriveKey(password, keyfile.pass.salt, keyfile.kdf)
        val dek = try {
            aead.open(kek, keyfile.pass.wrapped, KeyWrapAd.PASS.encodeToByteArray())
        } catch (e: CryptoException.AuthenticationFailed) {
            kek.wipe()
            throw CryptoException.WrongPassword(e)
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only (review 4b-2 #5e)
            kek.wipe()
            throw t
        }
        return Opened(dek, PassKekCopy(kek, keyfile.pass.salt.copyOf(), keyfile.kdf))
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

    /**
     * Changes the password: the old one must be correct; new salt; DEK and database unchanged (SPEC 6.3). The result
     * holds the copy of the NEW KEK_pass (SPEC 7.3); the caller closes it.
     */
    fun changePassword(keyfile: Keyfile, oldPassword: Password, newPassword: Password): Rewrapped =
        withDek(unlockWithPassword(keyfile, oldPassword)) { dek -> rewrapPass(keyfile, dek, newPassword, null) }

    /**
     * Sets a new password right after a recovery-key unlock (SPEC 6.3). Throws [CryptoException.WrongRecoveryKey]
     * if [recoveryKey] does not open this keyfile. The result holds the copies of the new KEK_pass and of KEK_rec
     * (SPEC 7.3); the caller closes it.
     */
    fun resetPassword(keyfile: Keyfile, recoveryKey: RecoveryKey, newPassword: Password): Rewrapped =
        withDek(unlockWithRecoveryKey(keyfile, recoveryKey)) { dek ->
            val recoveryKek = kdf.derive(recoveryKey.bytes, KdfContext.RECOVERY)
            try {
                rewrapPass(keyfile, dek, newPassword, recoveryKek)
            } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only
                recoveryKek.wipe()
                throw t
            }
        }

    /**
     * New recovery key: the old one stops working with this keyfile (old backups still open with it, SPEC 6.3).
     * Needs the current password, so a phone left unlocked (or unlocked by fingerprint) is not enough to mint a key
     * that opens everything. Throws [CryptoException.WrongPassword] for a wrong password. The caller closes the result.
     */
    fun rotateRecoveryKey(keyfile: Keyfile, password: Password): RotatedRecovery =
        withDek(unlockWithPassword(keyfile, password)) { dek ->
            val recoveryKey = RecoveryKey.generate(sodium)
            var rotated: RotatedRecovery? = null
            try {
                val (slot, kek) = wrapRecovery(dek, recoveryKey)
                rotated = RotatedRecovery(Keyfile(keyfile.kdf, keyfile.pass, slot, keyfile.bio), recoveryKey, kek)
                rotated
            } finally {
                if (rotated == null) recoveryKey.close()
            }
        }

    /** Attaches ([bio] non-null) or removes the fingerprint slot; the other slots are unchanged. */
    fun setBio(keyfile: Keyfile, bio: BioSlot?): Keyfile = keyfile.withBio(bio)

    private fun rewrapPass(
        keyfile: Keyfile,
        dek: ByteArray,
        newPassword: Password,
        recoveryKek: ByteArray?,
    ): Rewrapped {
        val (slot, copy) = wrapPass(dek, newPassword, keyfile.kdf)
        return Rewrapped(Keyfile(keyfile.kdf, slot, keyfile.recovery, keyfile.bio), copy, recoveryKek)
    }

    /** The new `pass` slot (fresh salt) and the copy of its KEK; the KEK is wiped if the slot cannot be built. */
    private fun wrapPass(dek: ByteArray, password: Password, params: KdfParams): Pair<PassSlot, PassKekCopy> {
        val salt = sodium.randomBytes(Argon2id.SALT_BYTES)
        val kek = argon.deriveKey(password, salt, params)
        return try {
            val slot = PassSlot(salt, wrapAndVerify(aead, sodium, kek, dek, KeyWrapAd.PASS))
            slot to PassKekCopy(kek, salt.copyOf(), params)
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only
            kek.wipe()
            throw t
        }
    }

    /** The new `recovery` slot and KEK_rec; the KEK is wiped if the slot cannot be built. */
    private fun wrapRecovery(dek: ByteArray, recoveryKey: RecoveryKey): Pair<RecoverySlot, ByteArray> {
        val kek = kdf.derive(recoveryKey.bytes, KdfContext.RECOVERY)
        return try {
            RecoverySlot(wrapAndVerify(aead, sodium, kek, dek, KeyWrapAd.RECOVERY)) to kek
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only
            kek.wipe()
            throw t
        }
    }
}

/** Wraps, then opens again with the same KEK: the new slot is known to open before it is ever written. */
private fun wrapAndVerify(aead: Aead, sodium: SodiumPrimitives, kek: ByteArray, dek: ByteArray, ad: String): Sealed {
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

/** Runs [block] with a DEK that this service derived itself, then wipes it. */
private inline fun <T> withDek(dek: ByteArray, block: (ByteArray) -> T): T =
    try {
        block(dek)
    } finally {
        dek.wipe()
    }
