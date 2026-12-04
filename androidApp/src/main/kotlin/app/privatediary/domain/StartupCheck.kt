package app.privatediary.domain

import app.privatediary.security.BiometricKeys
import java.io.File
import java.io.IOException
import java.security.KeyStoreException
import java.security.ProviderException
import java.text.Normalizer
import java.util.Locale

/** The diary database file, as the startup and onboarding flows see it (SPEC 4.1, 6.2). */
interface DiaryDatabaseFile {
    fun exists(): Boolean

    /** Creates the empty database of the open session. Blocking: call off the main thread. */
    fun createEmpty()

    /** Deletes the database file and its journal files. The database must be closed. */
    fun delete()
}

enum class StartRoute { LOCK, ONBOARDING, KEY_MISSING }

/**
 * Which screen the app starts on, from what is on disk (SPEC 4.1, 6.2). A keyfile is `keyfile.json` or
 * `keyfile.json.prev` (the latter opens the diary when the former is lost).
 *
 * | keyfile | database | start                                                                              |
 * |---------|----------|------------------------------------------------------------------------------------|
 * | yes     | yes      | lock screen                                                                        |
 * | no      | no       | onboarding                                                                         |
 * | no      | yes      | [StartRoute.KEY_MISSING]: explain; delete only after the user types XOÁ           |
 * | yes     | no       | lock screen; after the unlock, "diary data not found" (AppNavHost), no silent create |
 *
 * Nothing here deletes anything by itself: [wipeOrphanedData] runs only from the user's confirmed choice.
 */
class StartupCheck(
    private val keyfiles: KeyfileGateway,
    private val database: DiaryDatabaseFile,
    private val attachmentsDir: File,
    private val bioKeys: BiometricKeys,
) {
    fun route(): StartRoute = when {
        keyfiles.exists() -> StartRoute.LOCK
        database.exists() -> StartRoute.KEY_MISSING
        else -> StartRoute.ONBOARDING
    }

    /**
     * "Delete old data, start over" (SPEC 4.1): the database, the attachments folder and the old KEK_bio, so
     * onboarding starts clean. Refused while a keyfile exists: that diary can still be opened. Blocking.
     */
    fun wipeOrphanedData() {
        check(!keyfiles.exists()) { "A keyfile exists: the diary can still be opened" }
        database.delete()
        if (attachmentsDir.exists() && !attachmentsDir.deleteRecursively()) {
            throw IOException("Attachments folder not deleted")
        }
        // A key that cannot be deleted is harmless: no keyfile refers to it any more, and enabling the fingerprint
        // later replaces it (KeystoreKeys.createKey deletes the alias first). It never stops the fresh start.
        try {
            bioKeys.deleteKey()
        } catch (ignored: KeyStoreException) {
        } catch (ignored: ProviderException) {
        }
    }

    companion object {
        /** "XOÁ" and "XÓA": both placements of the accent are correct Vietnamese spelling. NFC. */
        private val WIPE_WORDS = setOf("XO\u00C1", "X\u00D3A")

        /**
         * True if [typed] is the confirmation word, in any case. Normalized to NFC first: Telex keyboards may send
         * the decomposed form (letter + combining accent).
         */
        fun isWipeConfirmation(typed: String): Boolean =
            Normalizer.normalize(typed.trim(), Normalizer.Form.NFC).uppercase(Locale.ROOT) in WIPE_WORDS
    }
}
