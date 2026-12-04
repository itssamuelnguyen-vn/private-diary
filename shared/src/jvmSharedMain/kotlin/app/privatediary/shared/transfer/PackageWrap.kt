package app.privatediary.shared.transfer

import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password

/** What [PackageWriter] wraps the package key PK with (SPEC 5.4). The caller keeps ownership of the secrets. */
sealed interface PackageWrap {
    /**
     * Argon2id over [password] (already NFC, see `Password.fromChars`) with [params] and a NEW random salt for every
     * package. The desktop uses SPEC 6.1 desktop parameters; memory above 256 MiB is refused (SPEC 5.4,
     * [PackageException.UnsafeKdfParams]) because the phone must be able to open the package.
     */
    class TransferPassword(val password: Password, val params: KdfParams) : PackageWrap {
        override fun toString() = "PackageWrap.TransferPassword(***)"
    }

    /**
     * `crypto_box_seal(PK, devicePublicKey)`: only the phone holding the matching secret key opens it, no password
     * typed. [devicePublicKey] is 32 bytes. The sender is not authenticated (SPEC 5.4, known limitation).
     */
    class ToDevice(val devicePublicKey: ByteArray) : PackageWrap {
        override fun toString() = "PackageWrap.ToDevice(***)"
    }
}
