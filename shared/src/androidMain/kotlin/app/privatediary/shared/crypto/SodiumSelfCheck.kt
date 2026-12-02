package app.privatediary.shared.crypto

import com.goterl.lazysodium.LazySodiumAndroid
import com.goterl.lazysodium.SodiumAndroid
import com.goterl.lazysodium.interfaces.AEAD
import com.goterl.lazysodium.interfaces.PwHash
import com.sun.jna.NativeLong

/**
 * TẠM THỜI cho Giai đoạn 0 (SPEC 11.1): chứng minh lazysodium-android nạp và chạy được trên máy thật.
 * Không mã hoá dữ liệu nào của người dùng; khoá, nonce, salt, "mật khẩu" đều là byte ngẫu nhiên dùng một lần.
 * Xoá ở Giai đoạn 1 khi có CryptoProvider thật.
 */
object SodiumSelfCheck {

    /** Trả về null nếu đạt, hoặc tên bước bị lỗi (không chứa dữ liệu nào). */
    fun run(): String? {
        val sodium = SodiumAndroid()
        val ls = LazySodiumAndroid(sodium)
        if (sodium.sodium_init() < 0) return "sodium_init"

        val key = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_KEYBYTES)
        val nonce = ls.randomBytesBuf(AEAD.XCHACHA20POLY1305_IETF_NPUBBYTES)
        val msg = ls.randomBytesBuf(MSG_BYTES)
        val ad = AD.encodeToByteArray()
        val ct = ByteArray(msg.size + AEAD.XCHACHA20POLY1305_IETF_ABYTES)
        val out = ByteArray(msg.size)

        val encrypted = ls.cryptoAeadXChaCha20Poly1305IetfEncrypt(
            ct, LongArray(1), msg, msg.size.toLong(), ad, ad.size.toLong(), null, nonce, key,
        )
        val decrypted = encrypted && ls.cryptoAeadXChaCha20Poly1305IetfDecrypt(
            out, LongArray(1), null, ct, ct.size.toLong(), ad, ad.size.toLong(), nonce, key,
        )
        val sameBytes = decrypted && sodium.sodium_memcmp(msg, out, msg.size) == 0
        ct[0] = (ct[0].toInt() xor 1).toByte()
        val tamperRejected = !ls.cryptoAeadXChaCha20Poly1305IetfDecrypt(
            out, LongArray(1), null, ct, ct.size.toLong(), ad, ad.size.toLong(), nonce, key,
        )

        val derived = ByteArray(KEY_BYTES)
        val pwhashOk = ls.cryptoPwHash(
            derived, derived.size, ls.randomBytesBuf(KEY_BYTES), KEY_BYTES, ls.randomBytesBuf(PwHash.SALTBYTES),
            ARGON_OPS, NativeLong(ARGON_MEM), PwHash.Alg.PWHASH_ALG_ARGON2ID13,
        )

        listOf(key, msg, out, derived).forEach { it.fill(0) }
        return when {
            !sameBytes -> "xchacha20poly1305"
            !tamperRejected -> "xchacha20poly1305-tamper"
            !pwhashOk -> "argon2id"
            else -> null
        }
    }

    private const val AD = "pd-phase0-selfcheck"
    private const val MSG_BYTES = 256
    private const val KEY_BYTES = 32
    private const val ARGON_OPS = 2L
    private const val ARGON_MEM = 32L * 1024 * 1024
}
