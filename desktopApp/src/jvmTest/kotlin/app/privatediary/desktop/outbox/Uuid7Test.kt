package app.privatediary.desktop.outbox

import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.password
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageCounts
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.transfer.PackageReader
import app.privatediary.shared.transfer.PackageSecret
import app.privatediary.shared.transfer.PackageSource
import app.privatediary.shared.transfer.PackageWrap
import app.privatediary.shared.transfer.PackageWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** SPEC 3.1: UUIDv7 ids made on the desktop; they become `entries.id` on the phone. */
class Uuid7Test {
    private val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test
    fun `ids are lower-case version 7 RFC 9562 UUIDs`() {
        repeat(1000) { assertTrue(uuid.matches(Uuid7.generate()), "malformed id") }
    }

    @Test
    fun `ids carry the millisecond timestamp first and sort by it`() {
        val early = Uuid7.generate(nowMs = 1_700_000_000_000L)
        val late = Uuid7.generate(nowMs = 1_700_000_000_001L)
        assertTrue(early < late)
        assertEquals("018bcfe5-6800", early.substring(0, 13))
    }

    @Test
    fun `ids do not repeat`() {
        val ids = List(10_000) { Uuid7.generate() }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `desktop ids pass the item id check of the pdpkg reader`() {
        val items = List(200) { i ->
            OutboxItem(
                itemId = Uuid7.generate(), entryDate = "2026-12-04", tzOffsetMin = 420,
                createdAt = 1_800_000_000_000L + i, updatedAt = 1_800_000_000_000L + i,
            )
        }
        val writer = PackageWriter(sodium)
        items.forEach { writer.checkItem(it) }
        val source = object : PackageSource {
            override fun manifest() = PackageManifest(
                appVersion = "test", createdAt = 1_800_000_000_000L, deviceId = Uuid7.generate(),
                counts = PackageCounts(items.size, 0), attachments = emptyList(),
            )

            override fun items() = items.asSequence()

            override fun openAttachment(id: String): InputStream = error("no attachments")
        }
        val pw = randomPasswordText()
        val out = ByteArrayOutputStream()
        password(pw).use { writer.write(out, source, PackageWrap.TransferPassword(it, TEST_KDF)) }
        val verified = password(pw).use {
            PackageReader(sodium).verify(ByteArrayInputStream(out.toByteArray()), PackageSecret.TransferPassword(it))
        }
        verified.use { assertEquals(items.map { it.itemId }, it.preview.map { p -> p.itemId }) }
    }
}
