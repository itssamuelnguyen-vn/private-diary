package app.privatediary.domain

import app.privatediary.security.SessionManager
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test

/**
 * SPEC 4.4, 3.4, 6.4, 6.6 (phase 3a): photos are read into RAM, re-encoded and encrypted before anything reaches the
 * disk; at most 20 per entry, enforced in the transaction; a lock or a cancellation stops the work, deletes a file
 * that has no committed row and wipes the plaintext; a lock leaves one notice, in RAM only.
 */
class AddPhotosTest {
    private val session = SessionManager()
    private val store = FakePhotoStore(session)
    private val files = FakeFiles()

    /** What the picker returned, by URI: the "document" bytes. */
    private val documents = mutableMapOf<String, ByteArray>()
    private val readBuffers = mutableListOf<ByteArray>()
    private val encoded = mutableListOf<ByteArray>()
    private var codecHook: () -> Unit = {}
    private var nextId = 0

    private val source = PhotoSource { uri, maxBytes, check ->
        check()
        val bytes = documents[uri] ?: throw PhotoException.Unreadable()
        if (bytes.size > maxBytes) throw PhotoException.TooLarge()
        bytes.copyOf().also { readBuffers += it }
    }

    /** "Decodes" by prefixing the input; "TRANSPARENT" input becomes a WebP; "BROKEN" is not an image. */
    private val codec = PhotoCodec { input ->
        codecHook()
        val text = input.decodeToString()
        if (text == "BROKEN") throw PhotoException.NotAnImage()
        val format = if (text == "TRANSPARENT") PhotoFormat.WEBP else PhotoFormat.JPEG
        NormalizedPhoto("re-encoded:$text".encodeToByteArray(), format, 2560, 1920).also { encoded += it.bytes }
    }

    private val photos = AddPhotos(
        session, store, files, codec, source,
        sha256Hex = { "sha-of-" + it.decodeToString() },
        newId = { "p" + nextId++ },
        clock = { 1_800_000_000_000L },
        io = Dispatchers.Unconfined,
    )

    private fun unlock() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }

    private fun pick(vararg contents: String): List<String> = contents.mapIndexed { i, text ->
        "content://picker/$i".also { documents[it] = text.encodeToByteArray() }
    }

    private fun setUp(existing: Int = 0) {
        unlock()
        store.liveEntries += "e1"
        store.prefill("e1", existing)
    }

    @Test
    fun `a photo is stored re-encoded and encrypted, with its row`() = runBlocking {
        setUp()
        val result = photos.add("e1", pick("cat"))
        assertEquals(AddPhotos.Result.Done(added = 1, notImages = 0, tooLarge = 0, overLimit = 0), result)
        val row = store.rows.getValue("p0")
        assertEquals("e1", row.entryId)
        assertEquals("image/jpeg", row.mime)
        assertEquals(2560, row.width)
        assertEquals(1920, row.height)
        assertEquals("re-encoded:cat".length.toLong(), row.sizeBytes)
        assertEquals("sha-of-re-encoded:cat", row.sha256)
        assertEquals(1_800_000_000_000L, row.createdAt)
        // The file holds the re-encoded image, never the picked bytes.
        assertContentEquals("re-encoded:cat".encodeToByteArray(), files.plaintexts.getValue(row.fileName))
        assertContentEquals(ByteArray(32) { 7 }, store.keys.getValue("p0"))
    }

    @Test
    fun `a photo with transparency is stored as WebP`() = runBlocking {
        setUp()
        photos.add("e1", pick("TRANSPARENT"))
        assertEquals("image/webp", store.rows.getValue("p0").mime)
    }

    @Test
    fun `a photo that does not fit in memory is too large, and the next one is still added`() = runBlocking {
        setUp()
        var first = true
        codecHook = {
            if (first) {
                first = false
                throw OutOfMemoryError("test")
            }
        }
        val result = photos.add("e1", pick("huge", "small"))
        assertEquals(AddPhotos.Result.Done(added = 1, notImages = 0, tooLarge = 1, overLimit = 0), result)
        assertTrue(readBuffers.all { buffer -> buffer.all { it == 0.toByte() } }, "a picked photo was not wiped")
    }

    @Test
    fun `the 21st photo is refused`() = runBlocking {
        setUp(existing = 19)
        val result = photos.add("e1", pick("a", "b", "c"))
        assertEquals(AddPhotos.Result.Done(added = 1, notImages = 0, tooLarge = 0, overLimit = 2), result)
        assertEquals(20, store.count("e1"))
        assertEquals(1, files.plaintexts.size, "a file was written for a refused photo")
    }

    @Test
    fun `the limit is enforced in the transaction, and the file of a refused photo is deleted`() = runBlocking {
        setUp(existing = 19)
        // Another writer adds the 20th photo between the count and the insert.
        val late = NewPhoto("late", "e1", "image/jpeg", "fl", ByteArray(32), 1, 1, 1, "00", 0)
        files.afterWrite = { store.rows["late"] = late }
        val result = photos.add("e1", pick("a"))
        assertEquals(AddPhotos.Result.Done(added = 0, notImages = 0, tooLarge = 0, overLimit = 1), result)
        assertTrue(files.plaintexts.isEmpty(), "the file of the refused photo stayed")
        assertEquals(20, store.count("e1"))
    }

    @Test
    fun `a lock after the file is written but before the row deletes the file and leaves one notice`() =
        runBlocking {
            setUp()
            files.afterWrite = { session.lock() }
            val result = photos.add("e1", pick("a", "b"))
            assertEquals(AddPhotos.Result.Stopped(added = 0), result)
            assertTrue(store.rows.isEmpty(), "a row was inserted after the lock")
            assertEquals(listOf("file0"), files.deleted)
            assertTrue(files.plaintexts.isEmpty(), "the file without a row stayed")
            assertTrue(photos.takeNotice())
            assertFalse(photos.takeNotice(), "the notice is shown only once")
        }

    @Test
    fun `photos committed before the lock stay`() = runBlocking {
        setUp()
        var writes = 0
        files.afterWrite = { if (++writes == 2) session.lock() }
        val result = photos.add("e1", pick("a", "b", "c"))
        assertEquals(AddPhotos.Result.Stopped(added = 1), result)
        assertEquals(listOf("p0"), store.rows.keys.toList())
        assertEquals(setOf("file0"), files.plaintexts.keys)
    }

    @Test
    fun `a lock while decoding stops before anything is written`() = runBlocking {
        setUp()
        codecHook = { session.lock() }
        assertEquals(AddPhotos.Result.Stopped(added = 0), photos.add("e1", pick("a")))
        assertTrue(files.plaintexts.isEmpty())
        assertTrue(files.deleted.isEmpty())
        assertTrue(photos.takeNotice())
    }

    @Test
    fun `a cancellation deletes the file without a row and rethrows`() {
        setUp()
        val job = Job()
        files.afterWrite = { job.cancel() }
        assertFailsWith<CancellationException> {
            runBlocking { withContext(job) { photos.add("e1", pick("a")) } }
        }
        assertTrue(store.rows.isEmpty())
        assertTrue(files.plaintexts.isEmpty(), "the file without a row stayed")
        assertFalse(photos.takeNotice(), "leaving the editor is not a lock")
    }

    @Test
    fun `the plaintext buffers are wiped`() = runBlocking {
        setUp()
        photos.add("e1", pick("secret photo"))
        assertEquals(1, readBuffers.size)
        assertTrue(readBuffers.single().all { it == 0.toByte() }, "the picked bytes were not wiped")
        assertTrue(encoded.single().all { it == 0.toByte() }, "the re-encoded bytes were not wiped")
    }

    @Test
    fun `the plaintext is wiped when a lock stops the work`() = runBlocking {
        setUp()
        files.afterWrite = { session.lock() }
        photos.add("e1", pick("secret photo"))
        assertTrue(readBuffers.single().all { it == 0.toByte() })
        assertTrue(encoded.single().all { it == 0.toByte() })
    }

    @Test
    fun `unreadable and too large photos are skipped and counted`() = runBlocking {
        setUp()
        val uris = pick("a", "BROKEN") + "content://picker/missing" +
            "content://picker/huge".also { documents[it] = ByteArray(PhotoSizing.MAX_INPUT_BYTES + 1) }
        val result = photos.add("e1", uris)
        assertEquals(AddPhotos.Result.Done(added = 1, notImages = 2, tooLarge = 1, overLimit = 0), result)
    }

    @Test
    fun `an entry moved to the trash meanwhile gets no photo and keeps no file`() = runBlocking {
        setUp()
        store.liveEntries.clear()
        assertEquals(AddPhotos.Result.EntryGone(added = 0), photos.add("e1", pick("a")))
        assertTrue(files.plaintexts.isEmpty())
    }

    @Test
    fun `a photo that cannot be stored stops the work and leaves nothing behind`() = runBlocking {
        setUp()
        var writes = 0
        files.afterWrite = { if (++writes == 2) throw java.io.IOException("disk full") }
        val result = photos.add("e1", pick("a", "b", "c"))
        assertEquals(AddPhotos.Result.Failed(added = 1), result)
        assertEquals(listOf("p0"), store.rows.keys.toList())
        assertEquals(setOf("file0"), files.plaintexts.keys)
        assertFalse(photos.takeNotice(), "a write error is not a lock")
    }

    @Test
    fun `nothing is read while locked`() = runBlocking {
        setUp()
        session.lock()
        assertEquals(AddPhotos.Result.Stopped(added = 0), photos.add("e1", pick("a")))
        assertTrue(readBuffers.isEmpty())
    }
}
