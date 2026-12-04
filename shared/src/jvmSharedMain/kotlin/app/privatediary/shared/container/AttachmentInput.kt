package app.privatediary.shared.container

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

/**
 * The plaintext of one attachment as handed to a sink. It is valid only while the sink's `attachment()` runs: the
 * reader wipes the bytes right after, and [expire] makes any later read fail loudly instead of returning zeros.
 */
internal class AttachmentInput(bytes: ByteArray) : InputStream() {
    private val data = ByteArrayInputStream(bytes)
    private var expired = false

    override fun read(): Int {
        ensureValid()
        return data.read()
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        ensureValid()
        return data.read(b, off, len)
    }

    override fun available(): Int = if (expired) 0 else data.available()

    /** Called by the reader once the sink returned. */
    fun expire() {
        expired = true
    }

    private fun ensureValid() {
        if (expired) throw IOException("Attachment data read after the sink returned; its buffer is wiped")
    }
}
