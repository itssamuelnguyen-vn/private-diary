package app.privatediary.shared.crypto

import com.goterl.lazysodium.SodiumJava
import com.goterl.lazysodium.interfaces.PwHash
import com.goterl.lazysodium.interfaces.SecretStream.State
import com.goterl.lazysodium.utils.LibraryLoader
import com.sun.jna.NativeLong
import java.io.File

internal actual fun platformSodium(): SodiumPrimitives = LazySodiumJavaPrimitives()

/**
 * The system property with the path of libsodium in the installed desktop app (SPEC 5.6). Set by its shortcut only:
 * the library is then loaded from the app's own folder, not from a copy made in %TEMP% at every start.
 */
internal const val SODIUM_LIBRARY = "privatediary.sodium.library"

/**
 * The library file [property] names; null without the property (development, tests). A path that is not absolute or
 * has no file there is an error: the app must never go on with a libsodium from somewhere else.
 */
internal fun installedSodium(property: String?): String? {
    if (property == null) return null
    val file = File(property)
    check(file.isAbsolute && file.isFile) { "libsodium is missing from the app folder" }
    return file.path
}

/** Never one of the system (lazysodium's default looks there first): the app's own file, or the one in its jar. */
private fun openSodium(): SodiumJava =
    installedSodium(System.getProperty(SODIUM_LIBRARY))?.let(::SodiumJava)
        ?: SodiumJava(LibraryLoader.Mode.BUNDLED_ONLY)

/**
 * libsodium binding through lazysodium-java. It only forwards arguments to the matching native function (SPEC 6.1);
 * the copy in androidMain is identical line for line except for the `SodiumJava` class.
 */
// TooManyFunctions: one function per libsodium function by design (SPEC 6.1); grows with the SPEC 6.1 list.
@Suppress("TooManyFunctions")
internal class LazySodiumJavaPrimitives : SodiumPrimitives {
    private val sodium = openSodium()

    init {
        check(sodium.sodium_init() >= 0) { "sodium_init failed" }
    }

    override fun randomBytes(size: Int): ByteArray {
        val out = ByteArray(size)
        if (size > 0) sodium.randombytes_buf(out, size)
        return out
    }

    override fun aeadEncrypt(message: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray {
        val out = ByteArray(message.size + Aead.TAG_BYTES)
        val rc = sodium.crypto_aead_xchacha20poly1305_ietf_encrypt(
            out, LongArray(1), message, message.size.toLong(), ad, ad.size.toLong(), null, nonce, key,
        )
        check(rc == 0) { "crypto_aead_xchacha20poly1305_ietf_encrypt failed" }
        return out
    }

    override fun aeadDecrypt(ciphertext: ByteArray, ad: ByteArray, nonce: ByteArray, key: ByteArray): ByteArray? {
        if (ciphertext.size < Aead.TAG_BYTES) return null
        val out = ByteArray(ciphertext.size - Aead.TAG_BYTES)
        val ok = sodium.crypto_aead_xchacha20poly1305_ietf_decrypt(
            out, LongArray(1), null, ciphertext, ciphertext.size.toLong(), ad, ad.size.toLong(), nonce, key,
        ) == 0
        if (!ok) out.wipe()
        return out.takeIf { ok }
    }

    override fun argon2id(
        outputBytes: Int,
        password: ByteArray,
        salt: ByteArray,
        opsLimit: Long,
        memLimitBytes: Long,
    ): ByteArray {
        val out = ByteArray(outputBytes)
        val rc = sodium.crypto_pwhash(
            out, out.size.toLong(), password, password.size.toLong(), salt, opsLimit, NativeLong(memLimitBytes),
            PwHash.Alg.PWHASH_ALG_ARGON2ID13.value,
        )
        if (rc != 0) {
            out.wipe()
            throw CryptoException.KdfFailed()
        }
        return out
    }

    override fun kdfDerive(outputBytes: Int, subkeyId: Long, context: ByteArray, key: ByteArray): ByteArray {
        val out = ByteArray(outputBytes)
        check(sodium.crypto_kdf_derive_from_key(out, out.size, subkeyId, context, key) == 0) {
            "crypto_kdf_derive_from_key failed"
        }
        return out
    }

    override fun blake2b(outputBytes: Int, input: ByteArray): ByteArray {
        val out = ByteArray(outputBytes)
        check(sodium.crypto_generichash(out, out.size, input, input.size.toLong(), null, 0) == 0) {
            "crypto_generichash failed"
        }
        return out
    }

    override fun secretStreamInitPush(key: ByteArray, header: ByteArray): SecretStreamState {
        val state = State()
        check(sodium.crypto_secretstream_xchacha20poly1305_init_push(state, header, key) == 0) {
            "crypto_secretstream_xchacha20poly1305_init_push failed"
        }
        return LazyState(state)
    }

    override fun secretStreamPush(
        state: SecretStreamState,
        message: ByteArray,
        ad: ByteArray?,
        tag: Byte,
    ): ByteArray {
        val out = ByteArray(message.size + SecretStream.ABYTES)
        val rc = sodium.crypto_secretstream_xchacha20poly1305_push(
            (state as LazyState).state, out, LongArray(1), message, message.size.toLong(), ad,
            ad?.size?.toLong() ?: 0L, tag,
        )
        check(rc == 0) { "crypto_secretstream_xchacha20poly1305_push failed" }
        return out
    }

    override fun secretStreamInitPull(header: ByteArray, key: ByteArray): SecretStreamState? {
        val state = LazyState(State())
        val ok = sodium.crypto_secretstream_xchacha20poly1305_init_pull(state.state, header, key) == 0
        if (!ok) state.close()
        return state.takeIf { ok }
    }

    override fun secretStreamPull(
        state: SecretStreamState,
        ciphertext: ByteArray,
        ad: ByteArray?,
    ): SecretStreamPulled? {
        if (ciphertext.size < SecretStream.ABYTES) return null
        val out = ByteArray(ciphertext.size - SecretStream.ABYTES)
        val tag = ByteArray(1)
        val ok = sodium.crypto_secretstream_xchacha20poly1305_pull(
            (state as LazyState).state, out, LongArray(1), tag, ciphertext, ciphertext.size.toLong(), ad,
            ad?.size?.toLong() ?: 0L,
        ) == 0
        if (!ok) out.wipe()
        return if (ok) SecretStreamPulled(out, tag[0]) else null
    }

    override fun memcmp(a: ByteArray, b: ByteArray): Boolean {
        require(a.size == b.size) { "sodium_memcmp needs two arrays of the same length" }
        return a.isEmpty() || sodium.sodium_memcmp(a, b, a.size) == 0
    }

    override fun boxKeypair(publicKey: ByteArray, secretKey: ByteArray) {
        check(sodium.crypto_box_keypair(publicKey, secretKey) == 0) { "crypto_box_keypair failed" }
    }

    override fun boxSeal(message: ByteArray, recipientPublicKey: ByteArray): ByteArray? {
        val out = ByteArray(message.size + SealedBox.SEAL_BYTES)
        val ok = sodium.crypto_box_seal(out, message, message.size.toLong(), recipientPublicKey) == 0
        return out.takeIf { ok }
    }

    override fun boxSealOpen(ciphertext: ByteArray, publicKey: ByteArray, secretKey: ByteArray): ByteArray? {
        if (ciphertext.size < SealedBox.SEAL_BYTES) return null
        val out = ByteArray(ciphertext.size - SealedBox.SEAL_BYTES)
        val ok = sodium.crypto_box_seal_open(out, ciphertext, ciphertext.size.toLong(), publicKey, secretKey) == 0
        if (!ok) out.wipe()
        return out.takeIf { ok }
    }

    override fun sha256(input: ByteArray): ByteArray {
        val out = ByteArray(Sha256.BYTES)
        check(sodium.crypto_hash_sha256(out, input, input.size.toLong()) == 0) { "crypto_hash_sha256 failed" }
        return out
    }

    /** secretstream state (a JNA struct holding the key): [close] zeroes both the Java copy and native memory. */
    private class LazyState(val state: State) : SecretStreamState {
        override fun close() {
            state.k.fill(0)
            state.nonce.fill(0)
            state._pad.fill(0)
            state.write()
        }
    }
}
