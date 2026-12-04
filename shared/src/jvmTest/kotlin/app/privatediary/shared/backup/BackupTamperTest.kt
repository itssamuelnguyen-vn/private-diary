package app.privatediary.shared.backup

import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.crypto.fromChars
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** SPEC 7.2, 10.1: any modified, truncated, reordered, duplicated or extended file is rejected. */
class BackupTamperTest {
    private val pw = randomPasswordText()
    private val file = writeBackup(sampleSource(150_000), passwordKeys(pw, RecoveryKey.generate()))
    private val chunks = chunksOf(file)

    private fun verify(bytes: ByteArray) =
        BackupReader().verify(ByteArrayInputStream(bytes), BackupSecret.WithPassword(Password.fromChars(pw)))

    private fun assertRejected(bytes: ByteArray) {
        assertFailsWith<BackupException.Corrupted> { verify(bytes) }
    }

    @Test
    fun theFileHasSeveralChunks() = assertTrue(chunks.size >= 3, "chunks: ${chunks.size}")

    @Test
    fun oneByteOfTheHeaderJson() {
        // A digit of created_at: still valid JSON, but the header is the AD of the first chunk.
        val at = file.copyOfRange(10, streamStart(file)).decodeToString().indexOf("\"created_at\":") + 14
        val digit = file[10 + at]
        val other = (if (digit == '1'.code.toByte()) '2' else '1').code.toByte()
        val tampered = file.copyOf().also { it[10 + at] = other }
        assertRejected(tampered)
    }

    @Test
    fun oneByteOfAChunk() = assertRejected(file.copyOf().also { it[it.size - 100] = (it[it.size - 100] + 1).toByte() })

    @Test
    fun lastChunkDropped() = assertRejected(withChunks(file, chunks.dropLast(1)))

    @Test
    fun chunksSwapped() = assertRejected(withChunks(file, listOf(chunks[1], chunks[0]) + chunks.drop(2)))

    @Test
    fun chunkDuplicated() = assertRejected(withChunks(file, listOf(chunks[0], chunks[0]) + chunks.drop(1)))

    @Test
    fun bytesAfterTheFinalChunk() {
        assertRejected(file + byteArrayOf(0))
        assertRejected(file + chunks.last())
    }

    @Test
    fun aTamperedFileAtTheSecondPassAbortsAndNeverCommits() {
        val key = verify(file).key
        val sink = RecordingSink()
        assertFailsWith<BackupException.Corrupted> {
            BackupReader().read(ByteArrayInputStream(withChunks(file, chunks.dropLast(1))), key, sink)
        }
        assertEquals(0, sink.commits)
        assertEquals(1, sink.aborts)
    }

    @Test
    fun anotherFileAtTheSecondPass() {
        val key = verify(file).key
        val other = writeBackup(sampleSource(1_000), passwordKeys(pw, RecoveryKey.generate()))
        val sink = RecordingSink()
        assertFailsWith<BackupException.ChangedBetweenPasses> {
            BackupReader().read(ByteArrayInputStream(other), key, sink)
        }
        assertEquals(0, sink.commits)
    }

    @Test
    fun bytesAfterTheFinalChunkAreRejectedInTheSecondPassToo() {
        // Regression guard: pass 2 re-checks the end of the file, not only pass 1.
        val sink = RecordingSink()
        verify(file).use { verified ->
            assertFailsWith<BackupException.Corrupted> {
                BackupReader().read(ByteArrayInputStream(file + byteArrayOf(0)), verified.key, sink)
            }
        }
        assertEquals(0, sink.commits)
        assertEquals(1, sink.aborts)
    }
}
