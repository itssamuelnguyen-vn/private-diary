package app.privatediary.domain

import app.privatediary.shared.crypto.Argon2id
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.keyfile.BioSlot
import app.privatediary.shared.crypto.keyfile.Keyfile
import app.privatediary.shared.crypto.keyfile.KeyfileService
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import app.privatediary.shared.crypto.keyfile.LoadedKeyfile

/**
 * The key-tree operations of the reviewed crypto core (`shared/crypto`, phase 1a), behind an interface so the
 * ordering rules of this layer (failure counter before Argon2id) can be unit-tested with a fake KDF.
 */
interface KeyCrypto {
    fun unlockWithPassword(keyfile: Keyfile, password: Password): ByteArray

    /** The DEK and the copy of KEK_pass (SPEC 7.3) from one Argon2id run; the caller owns both. */
    fun openWithPassword(keyfile: Keyfile, password: Password): KeyfileService.Opened

    fun unlockWithRecoveryKey(keyfile: Keyfile, recoveryKey: RecoveryKey): ByteArray

    /** The new keyfile and the KEK copies for backups (SPEC 7.3); the caller closes the result. */
    fun resetPassword(keyfile: Keyfile, recoveryKey: RecoveryKey, newPassword: Password): KeyfileService.Rewrapped

    /** The new keyfile and the copy of the new KEK_pass (SPEC 7.3); the caller closes the result. */
    fun changePassword(keyfile: Keyfile, oldPassword: Password, newPassword: Password): KeyfileService.Rewrapped

    /**
     * SPEC 6.3 "new recovery key": the new key, the keyfile with its slot and KEK_rec; the caller closes the result.
     */
    fun rotateRecoveryKey(keyfile: Keyfile, password: Password): KeyfileService.RotatedRecovery

    fun create(password: Password, params: KdfParams): KeyfileService.Created

    fun setBio(keyfile: Keyfile, bio: BioSlot?): Keyfile

    /** SPEC 6.1: measure on this device; above 1.5 s use mem 32 MiB / ops 4. */
    fun calibrate(): KdfParams
}

class SodiumKeyCrypto(private val service: KeyfileService = KeyfileService()) : KeyCrypto {
    override fun unlockWithPassword(keyfile: Keyfile, password: Password) =
        service.unlockWithPassword(keyfile, password)

    override fun openWithPassword(keyfile: Keyfile, password: Password) = service.openWithPassword(keyfile, password)

    override fun unlockWithRecoveryKey(keyfile: Keyfile, recoveryKey: RecoveryKey) =
        service.unlockWithRecoveryKey(keyfile, recoveryKey)

    override fun resetPassword(keyfile: Keyfile, recoveryKey: RecoveryKey, newPassword: Password) =
        service.resetPassword(keyfile, recoveryKey, newPassword)

    override fun changePassword(keyfile: Keyfile, oldPassword: Password, newPassword: Password) =
        service.changePassword(keyfile, oldPassword, newPassword)

    override fun rotateRecoveryKey(keyfile: Keyfile, password: Password) = service.rotateRecoveryKey(keyfile, password)

    override fun create(password: Password, params: KdfParams) = service.create(password, params)

    override fun setBio(keyfile: Keyfile, bio: BioSlot?) = service.setBio(keyfile, bio)

    override fun calibrate(): KdfParams = Argon2id().calibrate()
}

/** keyfile.json in `noBackupFilesDir` (SPEC 6.2). */
interface KeyfileGateway {
    fun exists(): Boolean

    fun read(): LoadedKeyfile

    fun write(keyfile: Keyfile)

    fun onUnlockSucceeded(loaded: LoadedKeyfile)

    /** Deletes every copy (SPEC 4.15 "delete all data"); throws when the keyfile is still there. */
    fun delete()
}

class StoreKeyfileGateway(private val store: KeyfileStore) : KeyfileGateway {
    override fun exists() = store.exists()

    override fun read() = store.read()

    override fun write(keyfile: Keyfile) = store.write(keyfile)

    override fun onUnlockSucceeded(loaded: LoadedKeyfile) = store.onUnlockSucceeded(loaded)

    override fun delete() = store.delete()
}
