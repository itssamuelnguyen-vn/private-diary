package app.privatediary.shared.sync

import com.southernstorm.noise.protocol.CipherStatePair
import com.southernstorm.noise.protocol.HandshakeState
import javax.crypto.BadPaddingException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Giai đoạn 0 (SPEC 11.1): chứng minh noise-java bắt tay `Noise_XX_25519_ChaChaPoly_BLAKE2b` thành công
 * giữa 2 instance trong bộ nhớ. Framing, state machine, ghim khoá, SAS thuộc Giai đoạn 6.
 * Khoá tĩnh và khoá tạm sinh ngẫu nhiên mỗi lần chạy (noise-java dùng SecureRandom).
 */
class NoiseXxHandshakeTest {

    @Test
    fun xxHandshakeCompletesAndTransportWorksBothWays() {
        val laptop = newState(HandshakeState.RESPONDER, PROLOGUE)
        val phone = newState(HandshakeState.INITIATOR, PROLOGUE)
        val laptopStatic = publicKeyOf(laptop)
        val phoneStatic = publicKeyOf(phone)

        // XX: -> e ; <- e, ee, s, es ; -> s, se
        transfer(from = phone, to = laptop)
        transfer(from = laptop, to = phone)
        transfer(from = phone, to = laptop)

        assertEquals(HandshakeState.SPLIT, phone.action)
        assertEquals(HandshakeState.SPLIT, laptop.action)

        // Hai bên có cùng handshake hash (dùng cho mã SAS ở Giai đoạn 6).
        assertContentEquals(phone.handshakeHash, laptop.handshakeHash)
        // Mỗi bên nhận đúng khoá tĩnh của bên kia (dùng cho ghim khoá ở Giai đoạn 6).
        assertContentEquals(laptopStatic, remoteKeyOf(phone))
        assertContentEquals(phoneStatic, remoteKeyOf(laptop))

        val phoneCs = phone.split()
        val laptopCs = laptop.split()
        assertRoundTrip(phoneCs, laptopCs, "HELLO từ điện thoại")
        assertRoundTrip(laptopCs, phoneCs, "OFFER từ laptop")
    }

    @Test
    fun differentProloguesFailHandshake() {
        val laptop = newState(HandshakeState.RESPONDER, PROLOGUE)
        val phone = newState(HandshakeState.INITIATOR, "PrivateDiary-sync-v0")

        transfer(from = phone, to = laptop)
        // Tin thứ hai mang khoá tĩnh đã mã hoá với khoá phụ thuộc prologue: bên kia phải từ chối.
        assertFailsWith<BadPaddingException> { transfer(from = laptop, to = phone) }
    }

    @Test
    fun tamperedTransportMessageIsRejected() {
        val (phoneCs, laptopCs) = completedPair()
        val plaintext = "ITEM".encodeToByteArray()
        val ct = ByteArray(plaintext.size + MAC_BYTES)
        val len = phoneCs.sender.encryptWithAd(null, plaintext, 0, ct, 0, plaintext.size)
        ct[0] = (ct[0].toInt() xor 1).toByte()
        assertFailsWith<BadPaddingException> {
            laptopCs.receiver.decryptWithAd(null, ct, 0, ByteArray(len), 0, len)
        }
    }

    private fun completedPair(): Pair<CipherStatePair, CipherStatePair> {
        val laptop = newState(HandshakeState.RESPONDER, PROLOGUE)
        val phone = newState(HandshakeState.INITIATOR, PROLOGUE)
        transfer(phone, laptop)
        transfer(laptop, phone)
        transfer(phone, laptop)
        return phone.split() to laptop.split()
    }

    private fun newState(role: Int, prologue: String): HandshakeState =
        HandshakeState(PROTOCOL, role).apply {
            localKeyPair.generateKeyPair()
            val p = prologue.encodeToByteArray()
            setPrologue(p, 0, p.size)
            start()
        }

    private fun transfer(from: HandshakeState, to: HandshakeState) {
        assertEquals(HandshakeState.WRITE_MESSAGE, from.action)
        assertEquals(HandshakeState.READ_MESSAGE, to.action)
        val buf = ByteArray(MAX_NOISE_MESSAGE)
        val len = from.writeMessage(buf, 0, ByteArray(0), 0, 0)
        to.readMessage(buf, 0, len, ByteArray(MAX_NOISE_MESSAGE), 0)
    }

    private fun publicKeyOf(state: HandshakeState): ByteArray =
        ByteArray(state.localKeyPair.publicKeyLength).also { state.localKeyPair.getPublicKey(it, 0) }

    private fun remoteKeyOf(state: HandshakeState): ByteArray =
        ByteArray(state.remotePublicKey.publicKeyLength).also { state.remotePublicKey.getPublicKey(it, 0) }

    private fun assertRoundTrip(sender: CipherStatePair, receiver: CipherStatePair, text: String) {
        val plaintext = text.encodeToByteArray()
        val ct = ByteArray(plaintext.size + MAC_BYTES)
        val ctLen = sender.sender.encryptWithAd(null, plaintext, 0, ct, 0, plaintext.size)
        val out = ByteArray(ctLen)
        val outLen = receiver.receiver.decryptWithAd(null, ct, 0, out, 0, ctLen)
        assertContentEquals(plaintext, out.copyOf(outLen))
    }

    private companion object {
        const val PROTOCOL = "Noise_XX_25519_ChaChaPoly_BLAKE2b"
        const val PROLOGUE = "PrivateDiary-sync-v1"
        const val MAX_NOISE_MESSAGE = 65535
        const val MAC_BYTES = 16
    }
}
