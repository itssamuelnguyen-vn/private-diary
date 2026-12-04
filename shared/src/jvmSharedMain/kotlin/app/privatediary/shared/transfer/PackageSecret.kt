package app.privatediary.shared.transfer

import app.privatediary.shared.crypto.BoxKeyPair
import app.privatediary.shared.crypto.Password

/**
 * What opens a package with [PackageReader.verify]. It must match the header's wrap method, or
 * [PackageException.WrongSecretKind] is thrown before any key derivation. The caller keeps ownership: the reader
 * neither closes nor wipes it.
 */
sealed interface PackageSecret {
    /** The transfer password the desktop user chose for this package. */
    class TransferPassword(val password: Password) : PackageSecret {
        override fun toString() = "PackageSecret.TransferPassword(***)"
    }

    /** The phone's own X25519 key pair (`crypto_box_seal_open`). */
    class DeviceKey(val keyPair: BoxKeyPair) : PackageSecret {
        override fun toString() = "PackageSecret.DeviceKey(***)"
    }
}
