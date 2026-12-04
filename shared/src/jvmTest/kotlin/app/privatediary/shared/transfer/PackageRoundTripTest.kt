package app.privatediary.shared.transfer

import app.privatediary.shared.backup.streamStart
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.SecretStream
import app.privatediary.shared.crypto.fromChars
import java.io.ByteArrayInputStream
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** SPEC 5.4: create → open with the transfer password or with the paired phone's key; same data, same bytes. */
class PackageRoundTripTest {
    private fun assertSameContent(source: MemoryPackage, summary: PackageSummary, sink: RecordingPackageSink) {
        assertEquals(source.items, sink.items)
        assertEquals(source.manifest(), sink.manifest)
        assertEquals(source.attachments.keys.map { it.id }, sink.attachments.keys.toList())
        for ((info, data) in source.attachments) assertContentEquals(data, sink.attachments.getValue(info.id))
        assertEquals(1, sink.commits)
        assertEquals(0, sink.aborts)
        assertEquals(source.items.size, summary.items)
        assertEquals(source.attachments.size, summary.attachments)
        assertEquals(source.createdAt, summary.createdAt)
        assertEquals(source.deviceId, summary.deviceId)
    }

    @Test
    fun `opens with the transfer password`() {
        val pw = newPassword()
        val source = samplePackage()
        val file = writePackage(source, passwordWrap(pw))
        val (summary, sink) = readPackage(file, passwordSecret(pw))
        assertSameContent(source, summary, sink)
        assertEquals("2026-11-02", summary.firstDate)
        assertEquals("2026-12-04", summary.lastDate)
    }

    @Test
    fun `opens with the paired phone's key`() {
        newPhone().use { phone ->
            val source = samplePackage()
            val file = writePackage(source, PackageWrap.ToDevice(phone.publicKey))
            val (summary, sink) = readPackage(file, PackageSecret.DeviceKey(phone))
            assertSameContent(source, summary, sink)
        }
    }

    @Test
    fun `opens with the transfer password typed composed or decomposed`() {
        // SPEC 6.1: NFC before UTF-8. "m\u1EADt kh\u1EA9u" typed precomposed or as letter + combining marks.
        val composed = "m\u1EADt kh\u1EA9u " + newPassword()
        val decomposed = java.text.Normalizer.normalize(composed, java.text.Normalizer.Form.NFD)
        assertNotEquals(composed, decomposed)
        val file = writePackage(samplePackage(1_000), passwordWrap(composed))
        verifyPackage(file, passwordSecret(decomposed)).key.close()
    }

    @Test
    fun `writes and reads an empty package`() {
        val pw = newPassword()
        val source = MemoryPackage(items = emptyList())
        val (summary, sink) = readPackage(writePackage(source, passwordWrap(pw)), passwordSecret(pw))
        assertSameContent(source, summary, sink)
        assertEquals(null, summary.firstDate)
        assertEquals(null, summary.lastDate)
    }

    @Test
    fun `keeps Vietnamese tag names character for character`() {
        val pw = newPassword()
        val tags = listOf(
            "Gia \u0111\u00ECnh", // Gia đình, precomposed
            "C\u00F4ng vi\u1EC7c", // Công việc
            "\u0110\u00E0 L\u1EA1t", // Đà Lạt
            "Vie\u0302\u0323t Nam", // Việt Nam typed as letter + combining marks: kept as it is
            "T\u1EBFt \uD83C\uDF8A", // Tết with an emoji (outside the BMP)
        )
        val source = MemoryPackage(items = listOf(item(tags = tags)))
        val (_, sink) = readPackage(writePackage(source, passwordWrap(pw)), passwordSecret(pw))
        val read = sink.items.single().tags
        assertEquals(tags, read)
        for ((a, b) in tags.zip(read)) assertContentEquals(a.toCharArray(), b.toCharArray())
    }

    @Test
    fun `keeps counts, dates, device and public key out of the header`() {
        val pw = newPassword()
        val source = samplePackage(1_000)
        newPhone().use { phone ->
            val files = mapOf(
                setOf("wrap", "kdf", "wrap_pass") to writePackage(source, passwordWrap(pw)),
                setOf("wrap", "wrap_device") to writePackage(source, PackageWrap.ToDevice(phone.publicKey)),
            )
            for ((keys, file) in files) {
                val header = headerJsonOf(file)
                assertEquals(keys, Json.parseToJsonElement(header).jsonObject.keys)
                for (leak in listOf(DEVICE_ID, CREATED_AT.toString(), "2026", "items", "count")) {
                    assertFalse(header.contains(leak), "header leaks '$leak'")
                }
                assertFalse(header.contains(Base64.getEncoder().encodeToString(phone.publicKey)), "public key")
            }
        }
    }

    @Test
    fun `uses a new salt and a new key for every package`() {
        val pw = newPassword()
        val source = samplePackage(1_000)
        val a = writePackage(source, passwordWrap(pw))
        val b = writePackage(source, passwordWrap(pw))
        val salt = Regex(""""salt":"([^"]+)"""")
        assertNotEquals(salt.find(headerJsonOf(a))!!.value, salt.find(headerJsonOf(b))!!.value)
        val ssHeader = { f: ByteArray -> f.copyOfRange(streamStart(f), streamStart(f) + SecretStream.HEADER_BYTES) }
        assertFalse(ssHeader(a).contentEquals(ssHeader(b)))
    }

    @Test
    fun `reads the wrap method from the header alone`() {
        val pw = newPassword()
        newPhone().use { phone ->
            val pass = writePackage(samplePackage(1_000), passwordWrap(pw))
            val device = writePackage(samplePackage(1_000), PackageWrap.ToDevice(phone.publicKey))
            assertEquals(WrapMethod.PASSWORD, PackageReader().wrapMethod(ByteArrayInputStream(pass)))
            assertEquals(WrapMethod.DEVICE, PackageReader().wrapMethod(ByteArrayInputStream(device)))
        }
    }

    @Test
    fun `merges duplicate tags on read keeping the first spelling`() {
        // Trimmed, and the same name in another case (or another Unicode form) is merged: the first spelling stays.
        val pw = newPassword()
        val source = MemoryPackage(
            items = listOf(
                item(
                    tags = listOf("  Gia \u0111\u00ECnh ", "gia \u0110\u00CCNH", "Vie\u0302\u0323t", "vi\u1EC7t", "x"),
                ),
            ),
        )
        val (_, sink) = readPackage(writePackage(source, passwordWrap(pw)), passwordSecret(pw))
        assertEquals(listOf("Gia \u0111\u00ECnh", "Vie\u0302\u0323t", "x"), sink.items.single().tags)
    }

    @Test
    fun `does not consume the caller's password`() {
        // The caller owns the Password (it may retry or wipe it); verify does not close it.
        val pw = newPassword()
        val file = writePackage(samplePackage(1_000), passwordWrap(pw))
        val password = Password.fromChars(pw)
        verifyPackage(file, PackageSecret.TransferPassword(password)).key.close()
        verifyPackage(file, PackageSecret.TransferPassword(password)).key.close()
    }
}
