package app.privatediary.domain

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

/**
 * SPEC 5.4 (phase 5d): an import only adds; the phone sets origin, version and word count; tags match by
 * TagNames.key; images get a new id and file key, and their plaintext is wiped once stored.
 */
class PackageImportSinkTest {
    private val store = FakeRestoreStore()
    private val files = FakeAttachmentStore()
    private var ids = 0
    private val sink = PackageImportSink(store, files, checkpoint = {}, newId = { "new-${ids++}" })

    private fun play(pkg: FakePackage) = pkg.playInto(sink, null) {}

    @Test
    fun `an item is added as written on the laptop, with what the phone sets`() {
        play(FakePackage(listOf(pkgItem("i1", title = "Đi biển"))))
        val e = store.entries.getValue("i1")
        assertEquals("desktop", e.origin)
        assertNull(e.originDevice, "the manifest's device_id is not authenticated")
        assertEquals(1, e.version)
        assertEquals(5, e.wordCount, "title and body: Đi biển + một hai ba")
        assertEquals(false, e.isDeleted)
        assertEquals(listOf(4, 5, 6), listOf(e.mood, e.createdAt.toInt(), e.updatedAt.toInt()))
        assertEquals(ImportReport(1, 0, 0, 0), sink.report())
    }

    @Test
    fun `an item already on the phone, also in the trash, is never overwritten nor its images added`() {
        val local = entry("i1", updatedAt = 1)
        store.insertEntry(local)
        store.insertEntry(entry("i2").copy(isDeleted = true, deletedAt = 1))
        val pkg = FakePackage(
            listOf(pkgItem("i1", att = listOf("a1")), pkgItem("i2"), pkgItem("i3")),
            mapOf(pkgImage("a1", "i1") to byteArrayOf(1, 2, 3)),
        )
        play(pkg)
        assertEquals(local, store.entries.getValue("i1"), "the local entry stays as it was")
        assertTrue(store.entries.getValue("i2").isDeleted)
        assertTrue(store.attachments.isEmpty() && files.files.isEmpty())
        assertEquals(ImportReport(1, 2, 0, 0), sink.report())
    }

    @Test
    fun `tags match by TagNames key, keep the local spelling, and a new one is made once`() {
        store.insertTag(app.privatediary.shared.model.BackupTag("local-dl", "Đà Lạt"))
        play(
            FakePackage(
                listOf(
                    pkgItem("i1", tags = listOf("đà lạt", "Biển")), // NFC lower case
                    pkgItem("i2", tags = listOf("Đa\u0300 La\u0323t", "biển")), // NFD, other case
                ),
            ),
        )
        assertEquals(mapOf("local-dl" to "Đà Lạt", "new-0" to "Biển"), store.tags)
        assertEquals(
            setOf("i1" to "local-dl", "i1" to "new-0", "i2" to "local-dl", "i2" to "new-0"),
            store.links.toSet(),
        )
        assertEquals(1, sink.report().tagsCreated)
    }

    @Test
    fun `the first of two local tags with the same key wins`() {
        store.insertTag(app.privatediary.shared.model.BackupTag("t1", "Nhà"))
        store.insertTag(app.privatediary.shared.model.BackupTag("t2", "nhà"))
        play(FakePackage(listOf(pkgItem("i1", tags = listOf("NHÀ")))))
        assertEquals(setOf("i1" to "t1"), store.links.toSet())
    }

    @Test
    fun `an image gets a new id and file key, and its plaintext and key are wiped once stored`() {
        store.insertEntry(entry("other"))
        store.insertAttachment(image("a1", "other"), "old-file", ByteArray(32))
        val image = mapOf(pkgImage("a1", "i1") to byteArrayOf(1, 2, 3))
        play(FakePackage(listOf(pkgItem("i1", att = listOf("a1"))), image))
        val row = store.attachments.values.single { it.entryId == "i1" }
        assertEquals("new-0", row.id, "the sender's id, already on the phone, must not abort the import")
        assertEquals(listOf<Byte>(1, 2, 3), files.files.getValue(row.fileName))
        assertTrue(files.givenPlaintexts.single().all { it == 0.toByte() }, "plaintext wiped")
        assertTrue(files.givenKeys.single().all { it == 0.toByte() }, "file key wiped")
        assertEquals(listOf(row.fileName), sink.newFiles)
        assertEquals(1, sink.report().attachments)
    }
}
