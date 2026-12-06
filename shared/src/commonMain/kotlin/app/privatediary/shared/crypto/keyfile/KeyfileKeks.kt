package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.Aead
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Kdf
import app.privatediary.shared.crypto.KdfContext
import app.privatediary.shared.crypto.KeyWrapAd
import app.privatediary.shared.crypto.PassKekCopy
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.Sealed
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe

/**
 * The copies of KEK_pass and KEK_rec kept for backups (SPEC 7.3) against the CURRENT keyfile (review 4b-1 #1). The
 * keyfile (outside the database) and the copies (in settings_secure) cannot be updated together, so a copy may be
 * stale after a crash, a downgrade or a bug; a stale copy must never wrap a backup key, or the backup would open only
 * with an old password or recovery key. Each check is one AEAD opening of the keyfile slot with the copied KEK (no
 * Argon2id); the DEK it yields is wiped at once. Nothing here wipes or keeps the keys it is given.
 */
class KeyfileKeks(sodium: SodiumPrimitives = Sodium.primitives) {
    private val aead = Aead(sodium)
    private val kdf = Kdf(sodium)

    /**
     * True when [copy] has the keyfile's salt and Argon2id parameters and its KEK opens the `pass` slot. Throws
     * [IllegalStateException] if [copy] is closed.
     */
    fun passCopyMatches(keyfile: Keyfile, copy: PassKekCopy): Boolean {
        val kek = copy.kek
        val sameSlot = copy.salt.contentEquals(keyfile.pass.salt) && copy.params == keyfile.kdf
        return sameSlot && opens(kek, keyfile.pass.wrapped, KeyWrapAd.PASS)
    }

    /** True when KEK_rec [kek] opens the keyfile's `recovery` slot. */
    fun recoveryKekMatches(keyfile: Keyfile, kek: ByteArray): Boolean =
        opens(kek, keyfile.recovery.wrapped, KeyWrapAd.RECOVERY)

    /**
     * KEK_rec of [recoveryKey], only if it opens this keyfile (a device installed before phase 4b types its recovery
     * key once, SPEC 7.3). The caller wipes the result. Throws [CryptoException.WrongRecoveryKey] otherwise.
     */
    fun recoveryKek(keyfile: Keyfile, recoveryKey: RecoveryKey): ByteArray {
        val kek = kdf.derive(recoveryKey.bytes, KdfContext.RECOVERY)
        if (!recoveryKekMatches(keyfile, kek)) {
            kek.wipe()
            throw CryptoException.WrongRecoveryKey()
        }
        return kek
    }

    private fun opens(kek: ByteArray, slot: Sealed, ad: String): Boolean = try {
        aead.open(kek, slot, ad.encodeToByteArray()).wipe()
        true
    } catch (expected: CryptoException.AuthenticationFailed) {
        false
    } catch (expected: CryptoException.InvalidInput) {
        false
    }
}
