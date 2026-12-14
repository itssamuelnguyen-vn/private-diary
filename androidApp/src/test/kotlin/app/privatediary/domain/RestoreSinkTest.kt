package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SPEC 7.5 step 4 (phase 4b-3, decision G): Thay thế replaces every entry, tag, template and image; Gộp matches
 * entries by id and keeps the newer `updated_at` (the local one when equal), reuses a local tag of the same name
 * (TagNames.key), keeps local templates and settings. Old image files are only listed for deletion: they go after the
 * commit, never inside the transaction.
 */
class RestoreSinkTest {
    private val store = FakeRestoreStore()
    private val files = FakeAttachmentStore()

    private fun sink(mode: RestoreMode, checkpoint: () -> Unit = {}) = RestoreSink(store, files, mode, checkpoint)

    private fun local(e: BackupEntry, vararg tagIds: String, fileName: String? = null) {
        store.insertEntry(e)
        tagIds.forEach { store.link(e.id, it) }
        fileName?.let { store.insertAttachment(image("a-" + e.id, e.id), it, ByteArray(32)) }
    }

    @Test
    fun `replace leaves only the backup and lists every old image file for after the commit`() {
        store.insertTag(BackupTag("t-old", "Cũ"))
        store.insertTemplateIfMissing(BackupTemplate("tp-old", "mẫu", "x", 0))
        local(entry("e-old"), "t-old", fileName = "old-file")
        store.settings["kek_pass_copy"] = "kept"
        val backup = FakeBackup(
            tags = listOf(BackupTag("t1", "Gia đình")),
            templates = listOf(BackupTemplate("tp1", "Mẫu", "body", 0)),
            entries = listOf(entry("e1", tagIds = listOf("t1"), att = listOf("a1"))),
            images = mapOf(image("a1", "e1") to byteArrayOf(1, 2, 3)),
        )
        val s = sink(RestoreMode.REPLACE)
        backup.playInto(s)
        assertEquals(setOf("e1"), store.entries.keys)
        assertEquals(setOf("t1"), store.tags.keys)
        assertEquals(setOf("tp1"), store.templates.keys)
        assertEquals(setOf("e1" to "t1"), store.links)
        assertEquals(listOf("a1"), store.attachments.keys.toList())
        assertEquals(listOf("old-file"), s.oldFiles, "deleted only after the commit")
        assertEquals(1, s.newFiles.size)
        assertEquals("kept", store.settings["kek_pass_copy"], "settings_secure is not part of the diary")
        val expected = RestoreReport(added = 1, replaced = 0, keptLocal = 0, attachments = 1, settingsSkipped = 0)
        assertEquals(expected, s.report())
    }

    @Test
    fun `an image shorter than its declared size is refused and nothing of it is kept`() {
        val s = sink(RestoreMode.REPLACE)
        FakeBackup(entries = listOf(entry("e1", att = listOf("a1")))).playInto(s)
        assertFailsWith<IOException> { s.attachment(image("a1", "e1"), ByteArrayInputStream(byteArrayOf(1))) }
        assertTrue(store.attachments.isEmpty())
        assertTrue(s.newFiles.isEmpty())
    }

    @Test
    fun `merge adds new entries, takes newer ones, and keeps the local one when it is newer or as new`() {
        store.insertTag(BackupTag("t-local", "Riêng"))
        local(entry("same-old", updatedAt = 5), "t-local", fileName = "replaced-file")
        local(entry("local-newer", updatedAt = 50), fileName = "kept-file")
        local(entry("tie", updatedAt = 10))
        local(entry("only-local"))
        val backup = FakeBackup(
            entries = listOf(
                entry("new", att = listOf("a-new")),
                entry("same-old", updatedAt = 9, att = listOf("a-same")),
                entry("local-newer", updatedAt = 40, att = listOf("a-skip")),
                entry("tie", updatedAt = 10),
            ),
            images = mapOf(
                image("a-new", "new") to byteArrayOf(1),
                image("a-same", "same-old") to byteArrayOf(2),
                image("a-skip", "local-newer") to byteArrayOf(3),
            ),
        )
        val s = sink(RestoreMode.MERGE)
        backup.playInto(s)
        assertEquals(setOf("same-old", "local-newer", "tie", "only-local", "new"), store.entries.keys)
        assertEquals(9L, store.entries.getValue("same-old").updatedAt)
        assertEquals(50L, store.entries.getValue("local-newer").updatedAt)
        assertFalse("same-old" to "t-local" in store.links, "the winner's tags are the backup's")
        assertEquals(setOf("a-local-newer", "a-new", "a-same"), store.attachments.keys)
        assertEquals(listOf("replaced-file"), s.oldFiles)
        assertEquals(2, files.files.size, "no file for an image of an entry that was kept local")
        val expected = RestoreReport(added = 1, replaced = 1, keptLocal = 2, attachments = 2, settingsSkipped = 0)
        assertEquals(expected, s.report())
    }

    @Test
    fun `merge reuses a local tag with the same name and keeps local templates`() {
        store.insertTag(BackupTag("t-local", "Gia Đình "))
        store.insertTag(BackupTag("t-same-id", "Tên ở máy"))
        store.insertTemplateIfMissing(BackupTemplate("tp", "Mẫu ở máy", "x", 0))
        val backup = FakeBackup(
            tags = listOf(
                BackupTag("t-backup", "gia đình"),
                BackupTag("t-same-id", "Tên trong backup"),
                BackupTag("t-new", "Mới"),
            ),
            templates = listOf(
                BackupTemplate("tp", "Mẫu trong backup", "y", 0),
                BackupTemplate("tp2", "Khác", "z", 1),
            ),
            entries = listOf(entry("e", tagIds = listOf("t-backup", "t-same-id", "t-new"))),
        )
        backup.playInto(sink(RestoreMode.MERGE))
        assertEquals(setOf("t-local", "t-same-id", "t-new"), store.tags.keys)
        assertEquals("Tên ở máy", store.tags.getValue("t-same-id"))
        assertEquals(setOf("e" to "t-local", "e" to "t-same-id", "e" to "t-new"), store.links)
        assertEquals("Mẫu ở máy", store.templates.getValue("tp").name)
        assertTrue("tp2" in store.templates)
    }

    @Test
    fun `display settings are not applied yet, only counted`() {
        val s = sink(RestoreMode.MERGE)
        FakeBackup(settings = BackupSettings(mapOf("theme" to "dark", "language" to "vi"))).playInto(s)
        assertEquals(2, s.report().settingsSkipped)
    }

    @Test
    fun `an image's plaintext and its new file key are wiped once stored`() {
        val s = sink(RestoreMode.MERGE)
        val backup = FakeBackup(
            entries = listOf(entry("e", att = listOf("a"))),
            images = mapOf(image("a", "e") to byteArrayOf(4, 5, 6)),
        )
        backup.playInto(s)
        assertEquals(listOf<Byte>(4, 5, 6), files.files.values.single(), "the file got the image")
        assertEquals(List(32) { 7.toByte() }, store.attachments.getValue("a").fileKey, "the row got the key")
        assertTrue(files.givenPlaintexts.single().all { it == 0.toByte() })
        assertTrue(files.givenKeys.single().all { it == 0.toByte() })
    }

    @Test
    fun `a lock stops the restore before the next write`() {
        var locked = false
        val s = sink(RestoreMode.REPLACE) { if (locked) throw SessionLockedException() }
        val backup = FakeBackup(entries = listOf(entry("e1"), entry("e2")))
        assertFailsWith<SessionLockedException> {
            backup.playInto(s) { step -> if (step == 3) locked = true } // begin, settings, e1, then e2
        }
        assertEquals(setOf("e1"), store.entries.keys, "nothing written after the lock")
    }

    @Test
    fun `a backup made with database schema 1 restores into schema 2`() {
        // Safety addition 3 of the 4b plan: schema 2 only added an index; the content is the same.
        val backup = FakeBackup(entries = listOf(entry("e1")), schemaVersion = 1)
        backup.playInto(sink(RestoreMode.REPLACE))
        assertEquals(setOf("e1"), store.entries.keys)
    }
}
