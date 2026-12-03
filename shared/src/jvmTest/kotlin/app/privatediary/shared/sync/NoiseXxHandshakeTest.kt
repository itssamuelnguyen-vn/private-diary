package app.privatediary.shared.sync

import com.southernstorm.noise.protocol.CipherStatePair
import com.southernstorm.noise.protocol.HandshakeState
import javax.crypto.BadPaddingException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Phase 0 (SPEC 11.1): proves noise-java completes a `Noise_XX_25519_ChaChaPoly_BLAKE2b` handshake
 * between 2 in-memory instances. Framing, state machine, key pinning and SAS belong to Phase 6.
 * Static and ephemeral keys are random on every run (noise-java uses SecureRandom).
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

        // Both sides share the same handshake hash (used for the SAS code in Phase 6).
        assertContentEquals(phone.handshakeHash, laptop.handshakeHash)
        // Each side receives the other's static key (used for key pinning in Phase 6).
        assertContentEquals(laptopStatic, remoteKeyOf(phone))
        assertContentEquals(phoneStatic, remoteKeyOf(laptop))

        val phoneCs = phone.split()
        val laptopCs = laptop.split()
        assertRoundTrip(phoneCs, laptopCs, "HELLO from the phone")
        assertRoundTrip(laptopCs, phoneCs, "OFFER from the laptop")
    }

    @Test
    fun differentProloguesFailHandshake() {
        val laptop = newState(HandshakeState.RESPONDER, PROLOGUE)
        val phone = newState(HandshakeState.INITIATOR, "PrivateDiary-sync-v0")

        transfer(from = phone, to = laptop)
        // The second message carries the static key encrypted under a prologue-dependent key: it must be rejected.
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
