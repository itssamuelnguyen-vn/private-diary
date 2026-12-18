package app.privatediary.desktop.security

import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.password
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.keyfile.KeyfileSource
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SPEC 6.2 rules applied to desktop_keyfile.json (SPEC 6.5): atomic write; `.prev` only when the main file is
 * missing or unreadable, never after a wrong password.
 */
class DesktopKeyfileStoreTest {
    private val dir: File = tempDir().toFile()
    private val store = DesktopKeyfileStore(dir)
    private val keys = DesktopKeys(sodium, TEST_KDF)
    private val main = File(dir, "desktop_keyfile.json")
    private val prev = File(dir, "desktop_keyfile.json.prev")
    private val tmp = File(dir, "desktop_keyfile.json.tmp")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun create(pw: String) = password(pw).use { keys.create(it) }

    private fun unlock(kf: DesktopKeyfile, pw: String): ByteArray = password(pw).use { keys.unlock(kf, it) }

    private fun changePassword(kf: DesktopKeyfile, old: String, new: String): DesktopKeyfile =
        password(old).use { o -> password(new).use { n -> keys.changePassword(kf, o, n) } }

    @Test
    fun `no file means KeyfileNotFound`() {
        assertFalse(store.exists())
        assertFailsWith<CryptoException.KeyfileNotFound> { store.read() }
    }

    @Test
    fun `write leaves neither tmp nor prev`() {
        val pw = randomPasswordText()
        val created = create(pw)
        store.write(created.keyfile)
        assertTrue(main.exists())
        assertFalse(tmp.exists())
        assertFalse(prev.exists())
        assertContentEquals(DesktopKeyfileCodec.encode(created.keyfile), main.readBytes())
        val loaded = store.read()
        assertEquals(KeyfileSource.MAIN, loaded.source)
        assertContentEquals(created.dek, unlock(loaded.value, pw))
    }

    @Test
    fun `a rewrite deletes prev once the new file reads back`() {
        val oldPw = randomPasswordText()
        val newPw = randomPasswordText()
        val created = create(oldPw)
        store.write(created.keyfile)
        store.write(changePassword(created.keyfile, oldPw, newPw))
        assertFalse(prev.exists())
        assertContentEquals(created.dek, unlock(store.read().value, newPw))
        assertFailsWith<CryptoException.WrongPassword> { unlock(store.read().value, oldPw) }
    }

    @Test
    fun `a crash between the renames falls back to prev and promotes it after unlock`() {
        val pw = randomPasswordText()
        val created = create(pw)
        prev.writeBytes(DesktopKeyfileCodec.encode(created.keyfile))
        tmp.writeBytes("""{"v":1,"kdf"""".encodeToByteArray())
        val loaded = store.read()
        assertEquals(KeyfileSource.PREVIOUS, loaded.source)
        assertContentEquals(created.dek, unlock(loaded.value, pw))
        store.onUnlockSucceeded(loaded.source)
        assertTrue(main.exists())
        assertFalse(prev.exists())
        assertEquals(KeyfileSource.MAIN, store.read().source)
    }

    @Test
    fun `an unreadable main file falls back to prev`() {
        val good = DesktopKeyfileCodec.encode(create(randomPasswordText()).keyfile)
        val text = good.decodeToString()
        val unreadable = listOf(
            "garbage".encodeToByteArray(),
            ByteArray(0),
            good.copyOf(good.size / 2),
            text.replace("\"ops\":${TEST_KDF.opsLimit}", "\"ops\":1").encodeToByteArray(),
            text.replace("\"dpapi\":null", "\"dpapi\":{}").encodeToByteArray(),
            ByteArray(DesktopKeyfileCodec.MAX_BYTES + 1) { ' '.code.toByte() },
        )
        for (bytes in unreadable) {
            main.writeBytes(bytes)
            prev.writeBytes(good)
            assertEquals(KeyfileSource.PREVIOUS, store.read().source)
        }
    }

    @Test
    fun `a main file that cannot be read now is reported and prev is left alone`() {
        // Review 7e-D: a folder in place of the file reads as an I/O error, like a file another program holds.
        val pw = randomPasswordText()
        store.write(create(pw).keyfile)
        main.renameTo(prev)
        main.mkdirs()
        assertFailsWith<CryptoException.KeyfileUnavailable> { store.read() }
        assertTrue(prev.exists())
    }

    @Test
    fun `a keyfile from a newer app version never falls back to prev`() {
        val good = DesktopKeyfileCodec.encode(create(randomPasswordText()).keyfile)
        val newer = good.decodeToString().replace("\"v\":1", "\"v\":2").encodeToByteArray()
        main.writeBytes(newer)
        prev.writeBytes(good)
        assertFailsWith<KeyfileFromNewerAppException> { store.read() }
        assertContentEquals(newer, main.readBytes())
        assertContentEquals(good, prev.readBytes())
    }

    @Test
    fun `a newer main file without prev is reported as newer, not as missing`() {
        val good = DesktopKeyfileCodec.encode(create(randomPasswordText()).keyfile)
        main.writeBytes(good.decodeToString().replace("\"v\":1", "\"v\":7").encodeToByteArray())
        assertFailsWith<KeyfileFromNewerAppException> { store.read() }
    }

    @Test
    fun `a wrong password on a readable main file never uses prev`() {
        val oldPw = randomPasswordText()
        val newPw = randomPasswordText()
        val old = create(oldPw)
        main.writeBytes(DesktopKeyfileCodec.encode(changePassword(old.keyfile, oldPw, newPw)))
        prev.writeBytes(DesktopKeyfileCodec.encode(old.keyfile))
        val loaded = store.read()
        assertEquals(KeyfileSource.MAIN, loaded.source)
        assertFailsWith<CryptoException.WrongPassword> { unlock(loaded.value, oldPw) }
        assertEquals(KeyfileSource.MAIN, store.read().source)
        assertContentEquals(old.dek, unlock(loaded.value, newPw))
        store.onUnlockSucceeded(loaded.source)
        assertFalse(prev.exists())
    }

    @Test
    fun `both copies unreadable is MalformedKeyfile`() {
        main.writeBytes("x".encodeToByteArray())
        prev.writeBytes("y".encodeToByteArray())
        assertFailsWith<CryptoException.MalformedKeyfile> { store.read() }
    }
}
