package app.privatediary.security

import app.privatediary.shared.crypto.keyfile.BioSlot
import javax.crypto.Cipher

/** KEK_bio operations (SPEC 6.3), behind an interface so the fingerprint flows can be tested on the JVM. */
interface BiometricKeys {
    fun createKey(): Boolean

    fun deleteKey()

    fun encryptCipher(): Cipher

    fun decryptCipher(slot: BioSlot): Cipher

    fun wrapDek(cipher: Cipher, dek: ByteArray): BioSlot

    fun unwrapDek(cipher: Cipher, slot: BioSlot): ByteArray
}
