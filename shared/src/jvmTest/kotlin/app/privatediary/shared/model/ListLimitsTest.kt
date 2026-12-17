package app.privatediary.shared.model

import app.privatediary.shared.backup.BackupLimits
import app.privatediary.shared.transfer.PackageLimits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** SPEC 7.1, 5.4: the lists of a file are limited while they are read; the limits fit each other. */
class ListLimitsTest {
    private val json = Json { encodeDefaults = true }

    private fun line(tags: Int = 0, images: Int = 0, end: String = "}"): String {
        fun list(size: Int) = List(size) { "\"x\"" }.joinToString(",", "[", "]")
        return """{"id":"i","entry_date":"2026-12-17","tz_offset_min":0,"created_at":1,"updated_at":1,""" +
            """"origin":"android","tag_ids":${list(tags)},"attachment_ids":${list(images)}$end"""
    }

    @Test
    fun `an entry of a backup holds up to 10000 tags and images`() {
        val most = BackupEntry.MAX_LIST
        val entry = json.decodeFromString<BackupEntry>(line(most, most))
        assertEquals(10_000, entry.tagIds.size)
        assertEquals(entry, json.decodeFromString(json.encodeToString(entry)))

        fun refused(text: String) =
            assertFailsWith<TooManyElementsException> { json.decodeFromString<BackupEntry>(text) }.what
        val broken = " this is not JSON"
        assertEquals("tags of one entry", refused(line(tags = most + 1, end = broken)))
        assertEquals("images of one entry", refused(line(images = most + 1, end = broken)))
    }

    /** Otherwise the app could write a file that it refuses to read. */
    @Test
    fun `the manifest of the most photos fits its size limit whatever the values are`() {
        val id = "x".repeat(36)
        val hash = "f".repeat(64)
        val ofBackup = BackupAttachmentInfo(
            id, id, "image", "image/jpeg", 32L * 1024 * 1024, hash, 16_384, 16_384, Int.MAX_VALUE, Long.MAX_VALUE,
        )
        val ofPackage = PackageAttachmentInfo(
            id, id, "image", "image/jpeg", 32L * 1024 * 1024, hash, 16_384, 16_384, Int.MAX_VALUE, Long.MAX_VALUE,
        )
        val room = 10_000 // the other fields
        for ((row, count, limit) in listOf(
            Triple(json.encodeToString(ofBackup), BackupLimits.ATTACHMENTS, BackupLimits.MANIFEST_BYTES),
            Triple(json.encodeToString(ofPackage), PackageLimits.ATTACHMENTS, PackageLimits.MANIFEST_BYTES),
        )) {
            val most = (row.length + 1L) * count + room
            assertTrue(most <= limit, "${row.length} bytes a row: $most over $limit")
        }
    }
}
