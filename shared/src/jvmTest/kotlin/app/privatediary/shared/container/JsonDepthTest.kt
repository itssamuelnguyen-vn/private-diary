package app.privatediary.shared.container

import app.privatediary.shared.backup.BackupErrors
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.transfer.PackageErrors
import app.privatediary.shared.transfer.PackageException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json

/** SPEC 5.4, 7.1: nested JSON is refused before it is decoded. */
class JsonDepthTest {
    private fun check(json: String) = JsonDepth.check(json.encodeToByteArray(), BackupErrors)

    private fun refused(json: String) =
        assertEquals("nesting", assertFailsWith<BackupException.TooLarge> { check(json) }.what)

    @Test
    fun `takes 16 levels and refuses the 17th, of arrays and objects alike`() {
        assertEquals(16, JsonDepth.MAX)
        check("[".repeat(16) + "]".repeat(16))
        check("""{"a":[""".repeat(8) + "]}".repeat(8))
        refused("[".repeat(17) + "]".repeat(17))
        refused("""{"a":[""".repeat(8) + "[")
        assertFailsWith<PackageException.TooLarge> {
            JsonDepth.check("[".repeat(17).encodeToByteArray(), PackageErrors)
        }
    }

    @Test
    fun `many lists beside each other are not deep`() {
        check("[" + "[[],{}],".repeat(100_000) + "[]]")
    }

    @Test
    fun `brackets inside strings do not count, whatever is escaped around them`() {
        val brackets = "[{".repeat(100)
        val backslash = "\\"
        check("""["$brackets","$backslash"$brackets","đ$brackets"]""")
        // An escaped backslash ends before the quote, which then closes the string: the rest is outside.
        refused("""["$backslash$backslash"$brackets""")
        refused("""["a",$brackets""")
    }

    @Test
    fun `closing more than was opened gives no room for more`() {
        refused("]".repeat(1_000) + "[".repeat(17))
    }

    @Test
    fun `refuses a file of brackets at once`() {
        refused("[".repeat(16 * 1024 * 1024))
    }

    /** What the reader skips as unknown is checked too, and what it knows still decodes. */
    @Test
    fun `an entry with an unknown nested key still decodes`() {
        val line = """{"id":"i","entry_date":"2026-12-17","tz_offset_min":0,"created_at":1,"updated_at":1,""" +
            """"origin":"android","later":{"a":[{"b":[1,2]}]}}"""
        check(line)
        assertEquals("i", Json { ignoreUnknownKeys = true }.decodeFromString<BackupEntry>(line).id)
    }
}
