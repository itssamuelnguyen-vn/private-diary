package app.privatediary.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json

/** SPEC 5.4: the lists of one item are limited while they are read, not once they are in memory. */
class OutboxItemTest {
    private val most = List(OutboxItem.MAX_RAW_LIST) { "x" }

    private fun line(tags: List<String> = emptyList(), images: List<String> = emptyList(), end: String = "}") =
        """{"item_id":"i","entry_date":"2026-12-17","tz_offset_min":420,"created_at":1,"updated_at":2,""" +
            """"tags":${json(tags)},"attachment_ids":${json(images)}$end"""

    private fun json(list: List<String>) = list.joinToString(",", "[", "]") { "\"$it\"" }

    @Test
    fun `reads lists of up to 1000 and writes them back unchanged`() {
        val item = Json.decodeFromString<OutboxItem>(line(most, most))
        assertEquals(most, item.tags)
        assertEquals(most, item.attachmentIds)
        assertEquals(item, Json.decodeFromString(Json.encodeToString(item)))
        assertEquals(emptyList(), Json.decodeFromString<OutboxItem>(line()).tags)
    }

    @Test
    fun `stops at the first one too many, before the rest of the line`() {
        val over = most + "x"
        val broken = " this is not JSON"
        fun refused(text: String) =
            assertFailsWith<TooManyElementsException> { Json.decodeFromString<OutboxItem>(text) }
        assertEquals(OutboxItem.TAGS, refused(line(tags = over, end = broken)).what)
        assertEquals(OutboxItem.ATTACHMENTS, refused(line(images = over, end = broken)).what)
    }
}
