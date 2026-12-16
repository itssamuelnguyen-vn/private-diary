package app.privatediary.data.photo

import app.privatediary.domain.FakePhotoStore
import app.privatediary.domain.NewPhoto
import app.privatediary.domain.PhotoException
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.CryptoException
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** SPEC 6.4, 6.7, review phase-3a #1, #2: a photo that cannot be shown is said to be; few are decoded at once. */
class PhotoImagesTest {
    private val session = SessionManager().apply {
        open(ByteArray(32) { 1 }, lockGeneration()) // TEST FIXTURE ONLY — not a real secret
    }
    private val store = FakePhotoStore(session).apply { liveEntries += "e1" }
    private val cache = PhotoCache<String>(session, maxBytes = 100, sizeOf = { 1 }) {}
    private val plaintexts = mutableListOf<ByteArray>()

    private fun addPhoto(id: String) = runBlocking {
        store.insert(NewPhoto(id, "e1", "image/jpeg", "f$id", ByteArray(32) { 2 }, 3, 1, 1, "00", 0), 100) {}
    }

    private fun images(
        read: () -> ByteArray = { byteArrayOf(1, 2, 3).also { plaintexts += it } },
        decode: () -> String = { "image" },
    ) = PhotoImages(store, { _, _, _ -> read() }, { _, _ -> decode() }, cache, Dispatchers.IO)

    @Test
    fun `a missing, altered or cut file and a file that is no picture are damaged`() = runBlocking<Unit> {
        addPhoto("p1")
        val failures = listOf(
            images(read = { throw IOException("missing") }),
            images(read = { throw CryptoException.AuthenticationFailed() }),
            images(read = { throw CryptoException.TruncatedStream() }),
            images(decode = { throw PhotoException.NotAnImage() }),
        )
        for (images in failures) assertEquals(PhotoImage.Damaged, images.load("p1", 320))
    }

    @Test
    fun `a photo removed meanwhile is gone, not damaged`() = runBlocking<Unit> {
        assertEquals(PhotoImage.Gone, images().load("nothing", 320))
    }

    @Test
    fun `running out of memory is not a crash, the plaintext is wiped and the next try can work`() = runBlocking<Unit> {
        addPhoto("p1")
        assertEquals(PhotoImage.Damaged, images(decode = { throw OutOfMemoryError("test") }).load("p1", 320))
        assertTrue(plaintexts.single().all { it == 0.toByte() }, "the plaintext was not wiped")
        assertIs<PhotoImage.Ready<String>>(images().load("p1", 320))
    }

    @Test
    fun `at most two photos are read and decoded at once`() = runBlocking<Unit> {
        repeat(12) { addPhoto("p$it") }
        val now = AtomicInteger()
        val most = AtomicInteger()
        val images = images(decode = {
            most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
            Thread.sleep(20)
            now.decrementAndGet()
            "image"
        })
        val loaded = (0 until 12).map { async { images.load("p$it", 320) } }.awaitAll()
        assertTrue(loaded.all { it is PhotoImage.Ready })
        assertTrue(most.get() <= 2, "${most.get()} photos decoded at once")
    }
}
