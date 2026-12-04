package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Review 5b #4: the desktop passes a durable rename (Windows `MoveFileExW` with `MOVEFILE_WRITE_THROUGH`). Every
 * rename of [GuardedFileStore] must go through the given [FileRename]; without one, the atomic `Files.move` of
 * before is used (Android).
 */
class GuardedFileStoreRenameTest {
    private val dir: File = createTempDirectory("pd-guarded-rename").toFile()
    private val main = File(dir, "k.json")
    private val prev = File(dir, "k.json.prev")
    private val tmp = File(dir, "k.json.tmp")
    private val renames = mutableListOf<Pair<String, String>>()
    private var failNext = false
    private val recording = FileRename { from, to ->
        if (failNext) throw IOException("simulated rename failure")
        renames += from.name to to.name
        FileRename.ATOMIC.replace(from, to)
    }
    private val store = GuardedFileStore(dir, "k.json", MAX_BYTES, recording)

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun decode(bytes: ByteArray): String = bytes.decodeToString()

    @Test
    fun `the first write renames the temporary file through the given rename`() {
        store.write(byteArrayOf(1, 2, 3))
        assertEquals(listOf("k.json.tmp" to "k.json"), renames)
        assertContentEquals(byteArrayOf(1, 2, 3), main.readBytes())
    }

    @Test
    fun `a rewrite moves main to prev and tmp to main through the given rename`() {
        store.write(byteArrayOf(1))
        renames.clear()
        store.write(byteArrayOf(2))
        assertEquals(listOf("k.json" to "k.json.prev", "k.json.tmp" to "k.json"), renames)
        assertFalse(prev.exists())
        assertContentEquals(byteArrayOf(2), main.readBytes())
    }

    @Test
    fun `promoting prev after an unlock goes through the given rename`() {
        prev.writeBytes("old".encodeToByteArray())
        val read = store.read(::decode)
        assertEquals(KeyfileSource.PREVIOUS, read.source)
        store.onUnlockSucceeded(read.source)
        assertEquals(listOf("k.json.prev" to "k.json"), renames)
        assertEquals("old", main.readText())
    }

    @Test
    fun `a failing rename is a write failure and leaves the old main file`() {
        store.write(byteArrayOf(1))
        failNext = true
        assertFailsWith<CryptoException.KeyfileWriteFailed> { store.write(byteArrayOf(2)) }
        assertContentEquals(byteArrayOf(1), main.readBytes())
        assertTrue(tmp.exists())
    }

    @Test
    fun `without a rename the store keeps the atomic move of before`() {
        val plain = GuardedFileStore(dir, "p.json", MAX_BYTES)
        plain.write(byteArrayOf(7))
        plain.write(byteArrayOf(8))
        assertContentEquals(byteArrayOf(8), File(dir, "p.json").readBytes())
        assertFalse(File(dir, "p.json.prev").exists())
    }

    private companion object {
        const val MAX_BYTES = 1024
    }
}
