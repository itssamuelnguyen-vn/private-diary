package app.privatediary.shared.transfer

import app.privatediary.shared.crypto.CountingSodium
import app.privatediary.shared.crypto.CryptoException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** SPEC 5.4: wrong transfer password, a package for another phone, a secret of the wrong kind. */
class PackageCredentialTest {
    private val pw = newPassword()
    private val source = samplePackage(1_000)

    @Test
    fun `rejects a wrong transfer password`() {
        val file = writePackage(source, passwordWrap(pw))
        assertFailsWith<PackageException.WrongPassword> { verifyPackage(file, passwordSecret(newPassword())) }
    }

    @Test
    fun `rejects phone B's key for a package sealed to phone A`() {
        newPhone().use { a ->
            newPhone().use { b ->
                val file = writePackage(source, PackageWrap.ToDevice(a.publicKey))
                assertFailsWith<PackageException.NotForThisDevice> { verifyPackage(file, PackageSecret.DeviceKey(b)) }
                verifyPackage(file, PackageSecret.DeviceKey(a)).key.close()
            }
        }
    }

    @Test
    fun `rejects a secret of the other kind before any key derivation`() {
        newPhone().use { phone ->
            val forPhone = writePackage(source, PackageWrap.ToDevice(phone.publicKey))
            val counting = CountingSodium()
            assertFailsWith<PackageException.WrongSecretKind> {
                verifyPackage(forPhone, passwordSecret(pw), PackageReader(counting))
            }
            assertEquals(0, counting.argon2Calls, "no Argon2id for a package that has no password")
            val withPassword = writePackage(source, passwordWrap(pw))
            assertFailsWith<PackageException.WrongSecretKind> {
                verifyPackage(withPassword, PackageSecret.DeviceKey(phone))
            }
        }
    }

    @Test
    fun `refuses to seal to a public key libsodium rejects`() {
        // All zeros is a low-order point: crypto_box_seal refuses it, and no package is written.
        assertFailsWith<CryptoException.InvalidInput> { writePackage(source, PackageWrap.ToDevice(ByteArray(32))) }
        assertFailsWith<CryptoException.InvalidInput> { writePackage(source, PackageWrap.ToDevice(ByteArray(31))) }
    }
}
