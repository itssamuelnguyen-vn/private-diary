package app.privatediary.desktop.security

import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Dek
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.keyfile.PassSlot
import app.privatediary.shared.crypto.secretEquals
import app.privatediary.shared.crypto.wipe

/**
 * Desktop key tree (SPEC 6.5): one random DEK_desktop, wrapped with KEK_pass = Argon2id(password NFC, salt 16 B,
 * [params]). There is no recovery key on the desktop: a forgotten desktop password loses the unsent drafts.
 *
 * Every KEK is wiped right after use. A returned DEK belongs to the caller (the session), which wipes it. Each new
 * slot is test-opened with its own new KEK before it is returned.
 */
class DesktopKeys(
    private val sodium: SodiumPrimitives = Sodium.primitives,
    private val params: KdfParams = DEFAULT_PARAMS,
) {
    private val aead = Aead(sodium)
    private val argon = Argon2id(sodium)

    /** First-time setup result; the caller owns [dek]. */
    class Created(val keyfile: DesktopKeyfile, val dek: ByteArray) {
        override fun toString(): String = "DesktopKeys.Created(***)"
    }

    /** A new DEK wrapped with [password] under the parameters of this instance. */
    fun create(password: Password): Created {
        val dek = sodium.randomBytes(Dek.SIZE_BYTES)
        var created: Created? = null
        try {
            created = Created(DesktopKeyfile(params, wrapPass(dek, password, params)), dek)
            return created
        } finally {
            if (created == null) dek.wipe()
        }
    }

    /**
     * Returns the DEK (the caller wipes it). Throws [CryptoException.WrongPassword] for a wrong password or a modified
     * slot.
     */
    fun unlock(keyfile: DesktopKeyfile, password: Password): ByteArray {
        val kek = argon.deriveKey(password, keyfile.pass.salt, keyfile.kdf)
        return try {
            aead.open(kek, keyfile.pass.wrapped, DesktopKeyWrapAd.PASS.encodeToByteArray())
        } catch (e: CryptoException.AuthenticationFailed) {
            throw CryptoException.WrongPassword(e)
        } finally {
            kek.wipe()
        }
    }

    /**
     * New salt, same DEK and KDF parameters; the Windows account slot is kept (it wraps the same DEK). Throws
     * [CryptoException.WrongPassword] if [oldPassword] is wrong.
     */
    fun changePassword(keyfile: DesktopKeyfile, oldPassword: Password, newPassword: Password): DesktopKeyfile {
        val dek = unlock(keyfile, oldPassword)
        return try {
            DesktopKeyfile(keyfile.kdf, wrapPass(dek, newPassword, keyfile.kdf), keyfile.dpapi)
        } finally {
            dek.wipe()
        }
    }

    /**
     * The Windows account slot for [dek] (SPEC 6.5): a new random KEK_dpapi, protected by [accountKey] (DPAPI), wraps
     * [dek] under AD [DesktopKeyWrapAd.DPAPI]; the slot is test-opened before it is returned and KEK_dpapi is wiped.
     * Throws [WindowsAccountKeyException] when Windows refuses.
     */
    fun wrapForWindowsAccount(dek: ByteArray, accountKey: WindowsAccountKey): DpapiSlot {
        val kek = sodium.randomBytes(Dek.SIZE_BYTES)
        return try {
            val wrapped = wrapAndVerify(kek, dek, DesktopKeyWrapAd.DPAPI)
            DpapiSlot(accountKey.protect(kek), wrapped)
        } finally {
            kek.wipe()
        }
    }

    /**
     * The DEK from the Windows account slot of [keyfile] (the caller wipes it). Runs no KDF. Throws
     * [WindowsAccountKeyException] when Windows refuses to unprotect the blob, and
     * [CryptoException.AuthenticationFailed] when there is no slot or the slot does not open.
     */
    fun unlockWithWindowsAccount(keyfile: DesktopKeyfile, accountKey: WindowsAccountKey): ByteArray {
        val slot = keyfile.dpapi ?: throw CryptoException.AuthenticationFailed()
        val kek = accountKey.unprotect(slot.blob)
        return try {
            if (kek.size != Dek.SIZE_BYTES) throw CryptoException.AuthenticationFailed()
            aead.open(kek, slot.wrapped, DesktopKeyWrapAd.DPAPI.encodeToByteArray())
        } finally {
            kek.wipe()
        }
    }

    private fun wrapPass(dek: ByteArray, password: Password, kdf: KdfParams): PassSlot {
        val salt = sodium.randomBytes(Argon2id.SALT_BYTES)
        val kek = argon.deriveKey(password, salt, kdf)
        return try {
            PassSlot(salt, wrapAndVerify(kek, dek, DesktopKeyWrapAd.PASS))
        } finally {
            kek.wipe()
        }
    }

    private fun wrapAndVerify(kek: ByteArray, dek: ByteArray, adText: String): Sealed {
        if (dek.size != Dek.SIZE_BYTES) throw CryptoException.InvalidInput("Wrong DEK size")
        val ad = adText.encodeToByteArray()
        val sealed = aead.seal(kek, dek, ad)
        val check = aead.open(kek, sealed, ad)
        try {
            if (!secretEquals(check, dek, sodium)) throw CryptoException.AuthenticationFailed()
        } finally {
            check.wipe()
        }
        return sealed
    }

    companion object {
        /** SPEC 6.1 desktop parameters: mem 256 MiB, ops 3. */
        val DEFAULT_PARAMS: KdfParams = KdfParams.DESKTOP
    }
}
