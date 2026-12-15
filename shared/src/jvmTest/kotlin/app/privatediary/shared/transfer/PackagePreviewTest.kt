package app.privatediary.shared.transfer

import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/**
 * SPEC 5.4: the confirmation list shown before an import comes from pass 1 (verify), only once the whole package
 * authenticated; pass 2 (read, after the user confirmed) must import exactly what that list showed.
 */
class PackagePreviewTest {
    private val pw = newPassword()

    @Test
    fun `lists every item from pass 1 with date, title and counts`() {
        val source = samplePackage(1_000)
        val verified = verifyPackage(writePackage(source, passwordWrap(pw)), passwordSecret(pw))
        verified.use {
            val preview = it.preview
            assertEquals(source.items.map { i -> i.itemId }, preview.map { p -> p.itemId })
            assertEquals(source.items.map { i -> i.entryDate }, preview.map { p -> p.entryDate })
            assertEquals(source.items.map { i -> i.title }, preview.map { p -> p.title })
            // Tags after merging; attachments of each item.
            assertEquals(listOf(2, 1), preview.map { p -> p.tagCount })
            assertEquals(listOf(2, 0), preview.map { p -> p.attachmentCount })
        }
    }

    @Test
    fun `reports the declared bytes of images and items, for the free-space check before an import`() {
        // Phase 5d, owner's addition B: the phone compares these with its free space before pass 2 writes anything.
        val source = samplePackage(1_000)
        verifyPackage(writePackage(source, passwordWrap(pw)), passwordSecret(pw)).use {
            assertEquals(source.attachments.keys.sumOf { a -> a.size }, it.summary.attachmentBytes)
            val text = source.items.sumOf { i -> (i.title + i.body).encodeToByteArray().size.toLong() }
            assertTrue(it.summary.itemBytes >= text, "item lines are at least their title and body")
        }
    }

    @Test
    fun `cuts a long title to 80 characters`() {
        val title = "Đà Lạt 🌄 ".repeat(20) // 9 code points per repeat, the emoji is 2 UTF-16 units
        val file = writePackage(MemoryPackage(listOf(item(title = title))), passwordWrap(pw))
        verifyPackage(file, passwordSecret(pw)).use {
            val shown = it.preview.single().title
            assertEquals(80, shown.codePointCount(0, shown.length))
            assertEquals(title.substring(0, title.offsetByCodePoints(0, 80)), shown)
        }
    }

    @Test
    fun `never prints a title in toString`() {
        val file = writePackage(MemoryPackage(listOf(item(title = "bí mật"))), passwordWrap(pw))
        verifyPackage(file, passwordSecret(pw)).use {
            val p = it.preview.single()
            assertEquals("PackageItemPreview(itemId=${p.itemId})", p.toString())
        }
    }

    @Test
    fun `refuses more items than the preview limit, on both sides`() {
        val items = listOf(item(), item(), item())
        val file = writePackage(MemoryPackage(items), passwordWrap(pw))
        val limits = PackageLimits(maxItems = 2)
        val read = assertFailsWith<PackageException.TooLarge> {
            verifyPackage(file, passwordSecret(pw), PackageReader(limits = limits))
        }
        assertEquals("item count", read.what)
        val written = assertFailsWith<PackageException.TooLarge> {
            ByteArrayOutputStream().use {
                PackageWriter(limits = limits).write(it, MemoryPackage(items), passwordWrap(pw))
            }
        }
        assertEquals("item count", written.what)
        assertEquals(10_000, PackageLimits.DEFAULT.maxItems)
    }

    /** Hands out the same "random" bytes on every run: two packages then share PK, salt and nonce, so their prefix. */
    private class ReplayingSodium(private val delegate: SodiumPrimitives = Sodium.primitives) :
        SodiumPrimitives by delegate {
        private var counter = 0

        override fun randomBytes(size: Int): ByteArray = ByteArray(size) { (counter++ * 31 + 7).toByte() }
    }

    @Test
    fun `refuses in pass 2 a different package that has the same prefix and key`() {
        // The sender knows PK, so it can make a second stream under the same header: pass 1 must bind pass 2.
        fun write(items: List<app.privatediary.shared.model.OutboxItem>) = ByteArrayOutputStream().also {
            PackageWriter(ReplayingSodium()).write(it, MemoryPackage(items), passwordWrap(pw))
        }.toByteArray()
        val shown = write(listOf(item(title = "harmless")))
        val swapped = write(listOf(item(title = "something else")))
        assertEquals(headerJsonOf(shown), headerJsonOf(swapped))
        assertNotEquals(shown.toList(), swapped.toList())

        val sink = RecordingPackageSink()
        verifyPackage(shown, passwordSecret(pw)).use { verified ->
            assertFailsWith<PackageException.ChangedBetweenPasses> {
                PackageReader().read(ByteArrayInputStream(swapped), verified.key, sink)
            }
        }
        assertEquals(0, sink.commits)
        assertEquals(1, sink.aborts)
    }

    @Test
    fun `gives no preview at all for a package cut short`() {
        val file = writePackage(samplePackage(1_000), passwordWrap(pw))
        assertFailsWith<PackageException.Corrupted> {
            verifyPackage(file.copyOf(file.size - 30), passwordSecret(pw))
        }
    }

    @Test
    fun `still imports the very package that was previewed`() {
        // Regression guard for the binding: the same file reads in pass 2.
        val source = samplePackage(1_000)
        val (summary, sink) = readPackage(writePackage(source, passwordWrap(pw)), passwordSecret(pw))
        assertEquals(2, summary.items)
        assertEquals(1, sink.commits)
        assertEquals(source.items.map { it.itemId }, sink.items.map { it.itemId })
    }
}
