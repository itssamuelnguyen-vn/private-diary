package app.privatediary.shared.backup

import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.model.BackupAttachmentInfo
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** BackupSink.attachment: `data` is valid only until the call returns; afterwards its buffer is wiped. */
class BackupSinkContractTest {
    private val pw = randomPasswordText()
    private val source = sampleSource(1_000)
    private val file = writeBackup(source, passwordKeys(pw, RecoveryKey.generate()))

    /** Keeps the attachment streams to read them later (the mistake the contract forbids). */
    private class KeepingSink(private val inner: RecordingSink = RecordingSink()) : BackupSink by inner {
        val kept = mutableListOf<InputStream>()

        override fun attachment(info: BackupAttachmentInfo, data: InputStream) {
            kept += data
        }
    }

    @Test
    fun `refuses to read attachment data after attachment() returned`() {
        val sink = KeepingSink()
        verifyWith(file, pw).key.use { BackupReader().read(ByteArrayInputStream(file), it, sink) }
        assertEquals(2, sink.kept.size)
        for (stream in sink.kept) {
            assertFailsWith<IOException> { stream.read() }
            assertFailsWith<IOException> { stream.read(ByteArray(16)) }
        }
    }

    @Test
    fun `hands over the exact attachment bytes during the call`() {
        // Regression guard: reading inside attachment() still gets every byte.
        val sink = RecordingSink()
        verifyWith(file, pw).key.use { BackupReader().read(ByteArrayInputStream(file), it, sink) }
        for ((info, bytes) in source.attachments) assertContentEquals(bytes, sink.attachments.getValue(info.id))
    }
}
