package app.privatediary.shared.container

import app.privatediary.shared.backup.BackupErrors
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupWriter
import app.privatediary.shared.backup.passwordKeys
import app.privatediary.shared.backup.randomPasswordText
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.SecretStreamState
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.transfer.PackageWriter
import app.privatediary.shared.transfer.newPassword
import app.privatediary.shared.transfer.passwordWrap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** SPEC 6.6: key material and plaintext are wiped as soon as they are no longer used, failures included. */
class MemoryHygieneTest {
    /** Records every secretstream state it hands out, to check that each one was closed (wiped). */
    private class TrackingSodium(private val delegate: SodiumPrimitives = Sodium.primitives) :
        SodiumPrimitives by delegate {
        val states = mutableListOf<TrackedState>()

        override fun secretStreamInitPush(key: ByteArray, header: ByteArray): SecretStreamState =
            TrackedState(delegate.secretStreamInitPush(key, header)).also { states += it }

        override fun secretStreamPush(
            state: SecretStreamState,
            message: ByteArray,
            ad: ByteArray?,
            tag: Byte,
        ): ByteArray = delegate.secretStreamPush((state as TrackedState).real, message, ad, tag)
    }

    private class TrackedState(val real: SecretStreamState) : SecretStreamState {
        var closed = false

        override fun close() {
            closed = true
            real.close()
        }
    }

    private class PayloadFailed : RuntimeException()

    @Test
    fun `wipes the backup stream state when the payload fails`() {
        val sodium = TrackingSodium()
        val keys = passwordKeys(randomPasswordText(), RecoveryKey.generate())
        assertFailsWith<PayloadFailed> {
            BackupWriter(sodium).writePayload(ByteArrayOutputStream(), keys, 1) {
                it.write(ByteArray(1_000) { 7 })
                throw PayloadFailed()
            }
        }
        assertEquals(1, sodium.states.size)
        assertTrue(sodium.states.single().closed, "secretstream state left in memory")
    }

    @Test
    fun `wipes the package stream state when the payload fails`() {
        val sodium = TrackingSodium()
        assertFailsWith<PayloadFailed> {
            PackageWriter(sodium).writePayload(ByteArrayOutputStream(), passwordWrap(newPassword())) {
                it.write(ByteArray(1_000) { 7 })
                throw PayloadFailed()
            }
        }
        assertTrue(sodium.states.single().closed, "secretstream state left in memory")
    }

    /** Gives [first] bytes of 7s into the caller's block, then fails; remembers every block it was given. */
    private class FailingAfter(private val first: Int, private val error: () -> Throwable) : InputStream() {
        val blocks = mutableListOf<ByteArray>()
        private var calls = 0

        override fun read(): Int = throw UnsupportedOperationException()

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            blocks += b
            if (calls++ > 0) throw error()
            b.fill(7, off, off + first)
            return first
        }
    }

    @Test
    fun `readBounded wipes a partly filled block when the input fails`() {
        val input = FailingAfter(100) { IOException("disk") }
        assertFailsWith<IOException> { readBounded(input, 1_000_000, "attachment", BackupErrors) }
        assertTrue(input.blocks.all { block -> block.all { it == 0.toByte() } }, "plaintext left in a block")
    }

    @Test
    fun `readBounded wipes a partly filled block when the total budget is exceeded`() {
        val input = FailingAfter(100) { IOException("never reached") }
        val budget = TotalBudget(50, BackupErrors)
        assertFailsWith<BackupException.TooLarge> {
            readBounded(input, 1_000_000, "attachment", BackupErrors, budget)
        }
        assertTrue(input.blocks.all { block -> block.all { it == 0.toByte() } }, "plaintext left in a block")
    }
}
