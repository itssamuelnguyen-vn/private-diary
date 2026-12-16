package app.privatediary.shared.crypto.keyfile

import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.TEST_KDF
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.randomText
import app.privatediary.shared.crypto.sodium
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SPEC 6.2: atomic write; keyfile.json.prev is used only when keyfile.json is missing or unreadable,
 * never because of a wrong password.
 */
class KeyfileStoreTest {
    private val dir: File = createTempDirectory("pd-keyfile-test").toFile()
    private val store = KeyfileStore(dir)
    private val service = KeyfileService(sodium)
    private val main = File(dir, "keyfile.json")
    private val prev = File(dir, "keyfile.json.prev")
    private val tmp = File(dir, "keyfile.json.tmp")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun create(password: String) = Password.fromChars(password).use { service.create(it, TEST_KDF) }

    private fun unlock(kf: Keyfile, password: String): ByteArray =
        Password.fromChars(password).use { service.unlockWithPassword(kf, it) }

    private fun changePassword(kf: Keyfile, old: String, new: String): Keyfile =
        Password.fromChars(old).use { o -> Password.fromChars(new).use { n -> service.changePassword(kf, o, n) } }
            .use { it.keyfile }

    @Test
    fun noFileMeansNotFound() {
        assertFalse(store.exists())
        assertFailsWith<CryptoException.KeyfileNotFound> { store.read() }
    }

    @Test
    fun writeIsAtomicAndLeavesNoTmpOrPrev() {
        val pw = randomText()
        val created = create(pw)
        store.write(created.keyfile)
        assertTrue(main.exists())
        assertFalse(tmp.exists())
        assertFalse(prev.exists())
        assertContentEquals(KeyfileCodec.encode(created.keyfile), main.readBytes())
        val loaded = store.read()
        assertEquals(KeyfileSource.MAIN, loaded.source)
        assertContentEquals(created.dek, unlock(loaded.keyfile, pw))
    }

    @Test
    fun rewriteVerifiesNewFileThenDeletesPrev() {
        val oldPw = randomText()
        val newPw = randomText()
        val created = create(oldPw)
        store.write(created.keyfile)
        store.write(changePassword(created.keyfile, oldPw, newPw))
        assertFalse(prev.exists(), ".prev must be deleted once the new file is read back and matches")
        assertContentEquals(created.dek, unlock(store.read().keyfile, newPw))
    }

    @Test
    fun `delete removes every copy`() {
        store.write(create(randomText()).keyfile)
        prev.writeBytes(main.readBytes())
        tmp.writeBytes(byteArrayOf(1))
        store.delete()
        assertFalse(store.exists())
        assertEquals(emptyList(), dir.listFiles().orEmpty().toList())
        store.delete() // again: nothing to do
    }

    @Test
    fun `a delete that fails leaves the main file, which still opens`() {
        val pw = randomText()
        val created = create(pw)
        store.write(created.keyfile)
        // A directory that is not empty cannot be deleted: stands for a file the system refuses to delete.
        prev.mkdirs()
        File(prev, "x").writeText("x")
        assertFailsWith<CryptoException.KeyfileWriteFailed> { store.delete() }
        assertContentEquals(created.dek, unlock(store.read().keyfile, pw))
    }

    @Test
    fun crashBeforeRenameFallsBackToPrevAndPromotesItAfterUnlock() {
        val pw = randomText()
        val created = create(pw)
        // Simulate a crash between the two renames: only .prev and a half-written .tmp are left.
        prev.writeBytes(KeyfileCodec.encode(created.keyfile))
        tmp.writeBytes("""{"v":1,"kdf"""".encodeToByteArray())
        val loaded = store.read()
        assertEquals(KeyfileSource.PREVIOUS, loaded.source)
        assertContentEquals(created.dek, unlock(loaded.keyfile, pw))
        store.onUnlockSucceeded(loaded)
        assertTrue(main.exists())
        assertFalse(prev.exists())
        assertEquals(KeyfileSource.MAIN, store.read().source)
    }

    @Test
    fun unreadableMainFallsBackToPrev() {
        val created = create(randomText())
        val good = KeyfileCodec.encode(created.keyfile)
        val unreadable = listOf(
            "garbage".encodeToByteArray(),
            ByteArray(0),
            good.decodeToString().replace("\"ops\":${TEST_KDF.opsLimit}", "\"ops\":1").encodeToByteArray(),
            good.decodeToString().replace("\"v\":1", "\"v\":9").encodeToByteArray(),
            ByteArray(KeyfileCodec.MAX_BYTES + 1) { ' '.code.toByte() },
        )
        for (bytes in unreadable) {
            main.writeBytes(bytes)
            prev.writeBytes(good)
            assertEquals(KeyfileSource.PREVIOUS, store.read().source)
        }
    }

    @Test
    fun wrongPasswordOnReadableMainNeverUsesPrev() {
        val oldPw = randomText()
        val newPw = randomText()
        val old = create(oldPw)
        main.writeBytes(KeyfileCodec.encode(changePassword(old.keyfile, oldPw, newPw)))
        prev.writeBytes(KeyfileCodec.encode(old.keyfile))
        val loaded = store.read()
        assertEquals(KeyfileSource.MAIN, loaded.source)
        assertFailsWith<CryptoException.WrongPassword> { unlock(loaded.keyfile, oldPw) }
        // The store only hands out the main file; there is no API that tries a password against .prev.
        assertEquals(KeyfileSource.MAIN, store.read().source)
        assertContentEquals(old.dek, unlock(loaded.keyfile, newPw))
        store.onUnlockSucceeded(loaded)
        assertFalse(prev.exists())
    }

    @Test
    fun bothUnreadableIsMalformed() {
        main.writeBytes("x".encodeToByteArray())
        prev.writeBytes("y".encodeToByteArray())
        assertFailsWith<CryptoException.MalformedKeyfile> { store.read() }
    }

    @Test
    fun staleTmpIsIgnoredAndCleanedOnWrite() {
        val created = create(randomText())
        tmp.writeBytes("garbage".encodeToByteArray())
        store.write(created.keyfile)
        assertFalse(tmp.exists())
        assertEquals(KeyfileSource.MAIN, store.read().source)
    }
}
