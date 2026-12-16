package app.privatediary.domain

import app.privatediary.security.FakeBiometricKeys
import app.privatediary.shared.crypto.CryptoException
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import java.io.File
import java.nio.file.Files
import java.security.KeyStoreException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SPEC 4.1 / 6.2: keyfile (keyfile.json or keyfile.json.prev) × database file at startup. */
class StartupCheckTest {
    private val dir: File = Files.createTempDirectory("startup").toFile()
    private val attachments = File(dir, "att")
    private val database = FakeDatabaseFile()
    private val bio = FakeBiometricKeys()
    private val check =
        StartupCheck(StoreKeyfileGateway(KeyfileStore(dir)), database, attachments, bio, WipeMarker(dir))

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun keyfile(name: String = "keyfile.json") = File(dir, name).writeText("{}")

    @Test
    fun keyfileAndDatabaseGoToTheLockScreen() {
        keyfile()
        database.present = true
        assertEquals(StartRoute.LOCK, check.route())
    }

    @Test
    fun neitherKeyfileNorDatabaseGoesToOnboarding() {
        assertEquals(StartRoute.ONBOARDING, check.route())
    }

    @Test
    fun databaseWithoutKeyfileExplainsAndDeletesNothing() {
        database.present = true
        attachments.mkdirs()
        File(attachments, "a.bin").writeText("x")
        assertEquals(StartRoute.KEY_MISSING, check.route())
        assertTrue(database.present, "the startup check never deletes anything")
        assertTrue(File(attachments, "a.bin").exists())
        assertEquals(0, bio.deletes)
    }

    @Test
    fun keyfileWithoutDatabaseGoesToTheLockScreen() {
        // The missing database is reported after the unlock (AppNavHost), not before.
        keyfile()
        assertEquals(StartRoute.LOCK, check.route())
    }

    @Test
    fun onlyThePreviousKeyfileCountsAsAKeyfile() {
        // SPEC 6.2: keyfile.json.prev is used when keyfile.json is missing, so the diary can still be opened.
        keyfile("keyfile.json.prev")
        database.present = true
        assertEquals(StartRoute.LOCK, check.route())
    }

    @Test
    fun wipeDeletesTheDatabaseTheAttachmentsAndTheFingerprintKey() {
        database.present = true
        File(attachments, "sub").mkdirs()
        File(attachments, "a.bin").writeText("x")
        File(attachments, "sub/b.bin").writeText("y")
        val other = File(dir, "unrelated.txt").apply { writeText("keep") }

        check.wipeOrphanedData()

        assertFalse(database.present)
        assertFalse(attachments.exists())
        assertEquals(1, bio.deletes)
        assertTrue(other.exists(), "only the diary data is deleted")
        assertEquals(StartRoute.ONBOARDING, check.route())
    }

    @Test
    fun wipeWorksWithoutAttachmentsOrFingerprintKey() {
        database.present = true
        bio.deleteError = KeyStoreException("no such key")
        check.wipeOrphanedData()
        assertFalse(database.present)
        assertEquals(StartRoute.ONBOARDING, check.route())
    }

    @Test
    fun `the marker without a keyfile goes on deleting, with or without a database`() {
        WipeMarker(dir).set()
        for (present in listOf(true, false)) {
            database.present = present
            check.forgetStaleWipe()
            assertEquals(StartRoute.FINISH_WIPE, check.route())
        }
        assertTrue(WipeMarker(dir).exists(), "only a finished wipe removes the marker")
    }

    @Test
    fun `the marker with a keyfile is removed, nothing is deleted, and the app starts locked`() {
        for (name in listOf("keyfile.json", "keyfile.json.prev")) {
            keyfile(name)
            database.present = true
            File(attachments, "a.bin").apply { parentFile?.mkdirs() }.writeText("x")
            WipeMarker(dir).set()
            assertEquals(StartRoute.LOCK, check.route())
            assertTrue(WipeMarker(dir).exists(), "route() also runs while a wipe is under way")
            check.forgetStaleWipe()
            assertFalse(WipeMarker(dir).exists())
            assertTrue(database.present)
            assertTrue(File(attachments, "a.bin").exists())
            assertEquals(0, bio.deletes)
            File(dir, name).delete()
            // Nothing is left that could delete later, should the keyfile be lost for another reason.
            assertEquals(StartRoute.KEY_MISSING, check.route())
        }
    }

    @Test
    fun wipeIsRefusedWhileAKeyfileExists() {
        for (name in listOf("keyfile.json", "keyfile.json.prev")) {
            keyfile(name)
            database.present = true
            File(attachments, "a.bin").apply { parentFile?.mkdirs() }.writeText("x")
            assertFailsWith<IllegalStateException> { check.wipeOrphanedData() }
            assertTrue(database.present, "a diary that can still be opened is never deleted")
            assertTrue(File(attachments, "a.bin").exists())
            assertEquals(0, bio.deletes)
            File(dir, name).delete()
        }
    }

    @Test
    fun `a change of the keyfile that was under way cannot bring it back after the deletion`() {
        val keys = StoreKeyfileGateway(KeyfileStore(dir))
        keys.create(dummyKeyfile())
        val read = keys.read().keyfile // e.g. the lock screen removes a broken fingerprint slot
        keys.delete()
        assertFailsWith<CryptoException.KeyfileWriteFailed> { keys.write(read) }
        assertFalse(keys.exists())
        keys.create(dummyKeyfile()) // the next diary
        keys.write(read)
    }

    @Test
    fun bothSpellingsOfTheConfirmationWordAreAccepted() {
        val accepted = listOf(
            "XO\u00C1", // XOÁ, precomposed (NFC)
            "X\u00D3A", // XÓA, precomposed
            "xo\u00E1",
            "x\u00F3a",
            "Xo\u00E1",
            "  XO\u00C1 ", // keyboards often add a trailing space
            "XOA\u0301", // XOÁ, decomposed (NFD): Telex can produce this
            "XO\u0301A", // XÓA, decomposed
            "xoa\u0301",
            "xo\u0301a",
        )
        for (typed in accepted) assertTrue(StartupCheck.isWipeConfirmation(typed), "accepted: ${typed.codes()}")
    }

    @Test
    fun anythingElseIsRefused() {
        val refused = listOf(
            "", " ", "XOA", "xoa", "DELETE",
            "XO\u00C0", // XOÀ: another accent
            "XOA\u0300", // the same, decomposed
            "XO\u00C1A", "XO\u00C1!", "X O \u00C1",
        )
        for (typed in refused) assertFalse(StartupCheck.isWipeConfirmation(typed), "refused: ${typed.codes()}")
    }

    private fun String.codes() = map { "U+%04X".format(it.code) }
}

internal class FakeDatabaseFile : DiaryDatabaseFile {
    var present = false
    var creates = 0
    var createError: Exception? = null

    /** Runs inside [createEmpty], e.g. to check what was already on disk at that moment. */
    var onCreate: () -> Unit = {}

    override fun exists() = present

    override fun createEmpty() {
        onCreate()
        createError?.let { throw it }
        creates++
        present = true
    }

    override fun delete() {
        present = false
    }
}
