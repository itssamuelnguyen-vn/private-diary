package app.privatediary.shared.transfer

import app.privatediary.shared.model.PackageAttachmentInfo
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** PackageSink.attachment: `data` is valid only until the call returns; afterwards its buffer is wiped. */
class PackageSinkContractTest {
    private val pw = newPassword()
    private val file = writePackage(samplePackage(1_000), passwordWrap(pw))

    /** Keeps the attachment streams to read them later (the mistake the contract forbids). */
    private class KeepingSink(private val inner: RecordingPackageSink = RecordingPackageSink()) : PackageSink by inner {
        val kept = mutableListOf<InputStream>()

        override fun attachment(info: PackageAttachmentInfo, data: InputStream) {
            kept += data
        }
    }

    @Test
    fun `refuses to read attachment data after attachment() returned`() {
        val sink = KeepingSink()
        verifyPackage(file, passwordSecret(pw)).key.use { PackageReader().read(ByteArrayInputStream(file), it, sink) }
        assertEquals(2, sink.kept.size)
        for (stream in sink.kept) {
            assertFailsWith<IOException> { stream.read() }
            assertFailsWith<IOException> { stream.read(ByteArray(16)) }
        }
    }
}
