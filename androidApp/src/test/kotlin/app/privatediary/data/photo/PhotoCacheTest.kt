package app.privatediary.data.photo

import app.privatediary.domain.FakePhotoStore
import app.privatediary.domain.NewPhoto
import app.privatediary.security.SessionManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * SPEC 6.6, 9.1 (phase 3a, no Coil): decoded photos live only in a RAM cache that is emptied when the app locks; a
 * decode that finishes after a lock is never served nor kept; the plaintext of the file is wiped after the decode.
 */
class PhotoCacheTest {
    private class Img(val name: String, val size: Long = 10) {
        var released = false
    }

    private val session = SessionManager()
    private val released = mutableListOf<Img>()
    private val cache = PhotoCache<Img>(session, maxBytes = 100, sizeOf = { it.size }) { list ->
        list.forEach { it.released = true }
        released += list
    }

    private fun unlock() {
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }

    @Test
    fun `an image is served from the cache in the same session`() {
        unlock()
        val g = cache.generation()
        val img = Img("a")
        assertTrue(cache.put(g, "p1", 320, img))
        assertSame(img, cache.get(g, "p1", 320))
        assertNull(cache.get(g, "p1", 2560), "another size is another entry")
    }

    @Test
    fun `clearing on lock releases every image`() {
        unlock()
        val g = cache.generation()
        val a = Img("a")
        val b = Img("b")
        cache.put(g, "p1", 320, a)
        cache.put(g, "p2", 320, b)
        session.addLockListener(cache::clear)
        session.lock()
        assertEquals(0, cache.size())
        assertTrue(a.released && b.released, "an image stayed in RAM after the lock")
        unlock()
        assertNull(cache.get(cache.generation(), "p1", 320))
    }

    @Test
    fun `a decode that finishes after a lock is released and not kept`() {
        unlock()
        val g = cache.generation()
        session.lock()
        unlock() // even unlocked again at once: it belongs to the earlier session
        val late = Img("late")
        assertFalse(cache.put(g, "p1", 320, late))
        assertTrue(late.released)
        assertEquals(0, cache.size())
    }

    @Test
    fun `nothing is kept while locked`() {
        val img = Img("a")
        assertFalse(cache.put(cache.generation(), "p1", 320, img))
        assertTrue(img.released)
    }

    @Test
    fun `the least recently used image goes past the size limit, without being released`() {
        unlock()
        val g = cache.generation()
        val old = Img("old", 60)
        cache.put(g, "p1", 320, old)
        cache.put(g, "p2", 320, Img("new", 60))
        assertNull(cache.get(g, "p1", 320))
        assertFalse(old.released, "an image pushed out may still be on screen: it is only dropped")
    }

    @Test
    fun `the loader never returns an image decoded after a lock, and wipes the plaintext`() = runBlocking {
        unlock()
        val store = FakePhotoStore(session)
        store.liveEntries += "e1"
        store.insert(NewPhoto("p1", "e1", "image/jpeg", "f1", ByteArray(32) { 2 }, 3, 1, 1, "00", 0), 20) {}
        val plaintexts = mutableListOf<ByteArray>()
        var lockWhileDecoding = false
        val images = PhotoImages(
            store,
            readFile = { _, _, _ -> byteArrayOf(1, 2, 3).also { plaintexts += it } },
            decode = { _, _ -> Img("decoded").also { if (lockWhileDecoding) session.lock() } },
            cache = cache,
            io = Dispatchers.Unconfined,
        )
        assertEquals("decoded", images.load("p1", 320)?.name)
        assertTrue(plaintexts.single().all { it == 0.toByte() }, "the decrypted file was not wiped")

        cache.clear()
        lockWhileDecoding = true
        assertNull(images.load("p1", 320), "an image decoded across a lock was returned")
        assertEquals(0, cache.size())
    }

    @Test
    fun `the loader returns nothing while locked`() = runBlocking {
        val images = PhotoImages(
            FakePhotoStore(session),
            readFile = { _, _, _ -> error("no file is read while locked") },
            decode = { _, _ -> Img("x") },
            cache = cache,
            io = Dispatchers.Unconfined,
        )
        assertNull(images.load("p1", 320))
    }
}
