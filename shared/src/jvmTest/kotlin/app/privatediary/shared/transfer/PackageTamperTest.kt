package app.privatediary.shared.transfer

import app.privatediary.shared.backup.chunksOf
import app.privatediary.shared.backup.withChunks
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** SPEC 5.4, 7.2: any modified, truncated, reordered, duplicated or extended package is rejected. */
class PackageTamperTest {
    private val pw = newPassword()
    private val file = writePackage(samplePackage(150_000), passwordWrap(pw))
    private val chunks = chunksOf(file)

    private fun assertRejected(bytes: ByteArray, secret: PackageSecret = passwordSecret(pw)) {
        assertFailsWith<PackageException.Corrupted> { verifyPackage(bytes, secret) }
    }

    @Test
    fun `spans several chunks in the tamper fixture`() = assertTrue(chunks.size >= 3, "chunks: ${chunks.size}")

    @Test
    fun `rejects a modified header JSON`() {
        // Still valid JSON with the same fields, but the prefix is the AD of the first chunk.
        assertRejected(withHeaderJson(file) { it.replaceFirst("{", "{ ") })
        newPhone().use { phone ->
            val device = writePackage(samplePackage(1_000), PackageWrap.ToDevice(phone.publicKey))
            assertRejected(withHeaderJson(device) { it.replaceFirst("{", "{ ") }, PackageSecret.DeviceKey(phone))
        }
    }

    @Test
    fun `rejects one modified byte in a chunk`() =
        assertRejected(file.copyOf().also { it[it.size - 100] = (it[it.size - 100] + 1).toByte() })

    @Test
    fun `rejects a package without its final chunk`() = assertRejected(withChunks(file, chunks.dropLast(1)))

    @Test
    fun `rejects a package truncated inside a chunk`() = assertRejected(file.copyOf(file.size - 5))

    @Test
    fun `rejects swapped chunks`() = assertRejected(withChunks(file, listOf(chunks[1], chunks[0]) + chunks.drop(2)))

    @Test
    fun `rejects a duplicated chunk`() = assertRejected(withChunks(file, listOf(chunks[0], chunks[0]) + chunks.drop(1)))

    @Test
    fun `rejects bytes after the final chunk`() {
        assertRejected(file + byteArrayOf(0))
        assertRejected(file + chunks.last())
    }

    @Test
    fun `aborts and never commits when the second pass reads a tampered file`() {
        val key = verifyPackage(file, passwordSecret(pw)).key
        val sink = RecordingPackageSink()
        assertFailsWith<PackageException.Corrupted> {
            PackageReader().read(ByteArrayInputStream(withChunks(file, chunks.dropLast(1))), key, sink)
        }
        assertEquals(0, sink.commits)
        assertEquals(1, sink.aborts)
    }

    @Test
    fun `rejects another file at the second pass`() {
        val key = verifyPackage(file, passwordSecret(pw)).key
        val other = writePackage(samplePackage(1_000), passwordWrap(pw))
        val sink = RecordingPackageSink()
        assertFailsWith<PackageException.ChangedBetweenPasses> {
            PackageReader().read(ByteArrayInputStream(other), key, sink)
        }
        assertEquals(0, sink.commits)
        assertEquals(1, sink.aborts)
    }

    @Test
    fun `rejects bytes after the final chunk in the second pass too`() {
        // Regression guard: pass 2 re-checks the end of the file, not only pass 1.
        val sink = RecordingPackageSink()
        verifyPackage(file, passwordSecret(pw)).use { verified ->
            assertFailsWith<PackageException.Corrupted> {
                PackageReader().read(ByteArrayInputStream(file + byteArrayOf(0)), verified.key, sink)
            }
        }
        assertEquals(0, sink.commits)
        assertEquals(1, sink.aborts)
    }
}
