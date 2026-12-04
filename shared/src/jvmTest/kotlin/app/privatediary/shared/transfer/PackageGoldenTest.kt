package app.privatediary.shared.transfer

import app.privatediary.shared.crypto.BoxKeyPair
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.backup.refuseExisting
import app.privatediary.shared.backup.writeNew
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Golden files (SPEC 5.4, 7.2, 10.1): `fixtures/pdpkg-v1-pass.pdpkg` and `fixtures/pdpkg-v1-device.pdpkg` were
 * written ONCE by format version 1 and are committed. Every later version of the app must still read them.
 *
 * Regenerate only on purpose (it is a compatibility promise): `gradlew.bat :shared:jvmTest
 * -PregeneratePackageGolden --tests *PackageGoldenTest*`.
 */
class PackageGoldenTest {
    @Test
    fun `reads the version 1 password golden file`() {
        assertGolden(PASS_RESOURCE, PackageSecret.TransferPassword(Password.fromChars(PASSWORD)))
    }

    @Test
    fun `reads the version 1 device golden file`() {
        phone().use { assertGolden(DEVICE_RESOURCE, PackageSecret.DeviceKey(it)) }
    }

    private fun assertGolden(resource: String, secret: PackageSecret) {
        val file = assertNotNull(javaClass.getResourceAsStream(resource), "missing $resource").use { it.readBytes() }
        val (summary, sink) = readPackage(file, secret)
        val expected = goldenSource()
        assertEquals(2, summary.items)
        assertEquals(1, summary.attachments)
        assertEquals("2024-02-29", summary.firstDate)
        assertEquals("2026-12-04", summary.lastDate)
        assertEquals(CREATED, summary.createdAt)
        assertEquals(GOLDEN_DEVICE, summary.deviceId)
        assertEquals(expected.items, sink.items)
        assertEquals(expected.manifest(), sink.manifest)
        assertContentEquals(IMAGE, sink.attachments.getValue(ATTACHMENT_ID))
        assertEquals(1, sink.commits)
    }

    /**
     * Writes both fixtures; runs only with `-PregeneratePackageGolden` (Gradle passes the output folder). NEVER
     * overwrites: if either file exists, it fails and writes nothing (delete the old file by hand, on purpose).
     */
    @Test
    fun `regenerates the golden files only when asked and never overwrites`() {
        val dir = System.getProperty("pdpkg.golden.dir") ?: return
        val pass = File(dir, PASS_RESOURCE.substringAfterLast('/'))
        val device = File(dir, DEVICE_RESOURCE.substringAfterLast('/'))
        refuseExisting(pass, device)
        File(dir).mkdirs()
        writeNew(pass) {
            val wrap = PackageWrap.TransferPassword(Password.fromChars(PASSWORD), PKG_KDF)
            PackageWriter().write(it, goldenSource(), wrap)
        }
        writeNew(device) { PackageWriter().write(it, goldenSource(), PackageWrap.ToDevice(hex(PHONE_PUBLIC_KEY))) }
    }

    private companion object {
        const val PASS_RESOURCE = "/fixtures/pdpkg-v1-pass.pdpkg"
        const val DEVICE_RESOURCE = "/fixtures/pdpkg-v1-device.pdpkg"
        const val CREATED = 1_764_820_000_000L
        const val GOLDEN_DEVICE = "golden-fixture-laptop"

        /** PUBLIC TEST FIXTURE (SPEC 6.7 exception): the transfer password of the golden file, not a real secret. */
        // TEST FIXTURE ONLY — not a real secret
        const val PASSWORD = "golden-fixture: mật khẩu chuyển giao"

        /**
         * PUBLIC TEST FIXTURE, ONLY FOR THIS TEST: an X25519 key pair standing for a paired phone. The secret key is
         * the bytes 0x40..0x5f; the public key was derived from it once (X25519 base point multiplication). Never a
         * real device's key, never used outside this golden test.
         */
        // TEST FIXTURE ONLY — not a real secret
        const val PHONE_SECRET_KEY = "404142434445464748494a4b4c4d4e4f505152535455565758595a5b5c5d5e5f"
        // TEST FIXTURE ONLY — not a real secret
        const val PHONE_PUBLIC_KEY = "79a631eede1bf9c98f12032cdeadd0e7a079398fc786b88cc846ec89af85a51a"

        fun phone() = BoxKeyPair(hex(PHONE_PUBLIC_KEY), hex(PHONE_SECRET_KEY))

        fun hex(text: String) = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

        const val ATTACHMENT_ID = "0193a000-0000-7000-8000-0000000000f1"
        val IMAGE = "PUBLIC FIXTURE: not an image".encodeToByteArray()

        fun goldenSource(): MemoryPackage {
            val first = OutboxItem(
                itemId = "0193a000-0000-7000-8000-0000000000d1", entryDate = "2026-12-04", tzOffsetMin = 420,
                createdAt = 1_764_810_000_000L, updatedAt = 1_764_810_100_000L, title = "Viết trên laptop",
                body = "Hôm nay **trời đẹp**.\n\n- [ ] đi chợ", mood = 4, isFavorite = true,
                tags = listOf("Gia đình", "Công việc"), attachmentIds = listOf(ATTACHMENT_ID),
            )
            val second = OutboxItem(
                itemId = "0193a000-0000-7000-8000-0000000000d2", entryDate = "2024-02-29", tzOffsetMin = -300,
                createdAt = 1_709_200_000_000L, updatedAt = 1_709_200_000_000L, body = "Ngày nhuận",
            )
            val info = attachmentInfo(first.itemId, IMAGE, id = ATTACHMENT_ID).copy(createdAt = CREATED)
            return MemoryPackage(
                items = listOf(first, second),
                attachments = linkedMapOf(info to IMAGE),
                deviceId = GOLDEN_DEVICE,
                createdAt = CREATED,
            )
        }
    }
}
