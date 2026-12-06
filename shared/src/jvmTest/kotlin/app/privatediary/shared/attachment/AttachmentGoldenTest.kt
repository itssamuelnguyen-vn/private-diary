package app.privatediary.shared.attachment

import app.privatediary.shared.backup.refuseExisting
import app.privatediary.shared.backup.writeNew
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.sodium
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Golden file (SPEC 6.4): `fixtures/attachment-v1.pdat` was written ONCE by attachment file version 1 and is
 * committed. Every later version of the app must still read it: images already on a phone stay readable.
 *
 * Regenerate only on purpose (it is a compatibility promise; it never overwrites):
 * `gradlew.bat :shared:jvmTest -PregenerateCryptoGolden --tests *AttachmentGoldenTest*`.
 */
class AttachmentGoldenTest {
    @Test
    fun `attachment file version 1 stays readable`() {
        val file = assertNotNull(javaClass.getResourceAsStream(RESOURCE), "missing $RESOURCE").use { it.readBytes() }
        assertContentEquals(image(), AttachmentCipher(sodium).decrypt(fileKey(), ATTACHMENT_ID, file))
    }

    /** Pins the committed bytes: a regenerated file (new random header) fails here, so it shows in the diff. */
    @Test
    fun `the golden file is the one committed`() {
        val file = assertNotNull(javaClass.getResourceAsStream(RESOURCE), "missing $RESOURCE").use { it.readBytes() }
        assertEquals(SHA256, Sha256(sodium).hash(file).toHex())
    }

    /** Writes the fixture; runs only with `-PregenerateCryptoGolden` (Gradle passes the directory). */
    @Test
    fun regenerate() {
        val dir = System.getProperty("crypto.golden.dir") ?: return
        val file = File(dir, FILE_NAME)
        refuseExisting(file)
        val encrypted = AttachmentCipher(sodium).encrypt(fileKey(), ATTACHMENT_ID, image())
        writeNew(file) { it.write(encrypted) }
    }

    private companion object {
        const val FILE_NAME = "attachment-v1.pdat"
        const val RESOURCE = "/fixtures/$FILE_NAME"
        const val ATTACHMENT_ID = "0193a000-0000-7000-8000-00000000a7c1"
        const val SHA256 = "7b4f19ea1fee62e35e5c629139159d562202b69b154b7a08144630a6ee66c116"

        fun ByteArray.toHex() = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

        /** PUBLIC TEST FIXTURE (SPEC 6.7 exception): the file key of the golden file is the bytes 0x40..0x5F. */
        // TEST FIXTURE ONLY — not a real secret
        fun fileKey() = ByteArray(AttachmentCipher.KEY_BYTES) { (0x40 + it).toByte() }

        /** Two chunks: 70 000 bytes of a fixed pattern (not an image; the format does not look inside). */
        fun image() = ByteArray(70_000) { ((it * 31 + 7) % 251).toByte() }
    }
}
