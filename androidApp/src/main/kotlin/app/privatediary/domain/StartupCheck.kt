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

enum class StartRoute { LOCK, ONBOARDING, KEY_MISSING, FINISH_WIPE }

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
 * Nothing here deletes the diary by itself: [wipeOrphanedData] runs only from the user's confirmed choice.
 *
 * The one exception (owner, 2026-12-16): the [WipeMarker] AND no keyfile mean that "delete all data" was cut short
 * after
 * the diary had become unreadable for good: [StartRoute.FINISH_WIPE] goes on. The marker with a keyfile means that it
 * was cut short before: the marker is removed, nothing is deleted, and the app starts as usual.
 */
class StartupCheck(
    private val keyfiles: KeyfileGateway,
    private val database: DiaryDatabaseFile,
    private val attachmentsDir: File,
    private val bioKeys: BiometricKeys,
    private val wipeMarker: WipeMarker,
) {
    fun route(): StartRoute = when {
        keyfiles.exists() -> StartRoute.LOCK
        wipeMarker.exists() -> StartRoute.FINISH_WIPE
        database.exists() -> StartRoute.KEY_MISSING
        else -> StartRoute.ONBOARDING
    }

    /**
     * The marker with a keyfile: "delete all data" was cut short before it deleted anything, so it is forgotten. Not
     * part of [route], which also runs when the Activity is recreated, maybe while a wipe is under way (review
     * phase-3e-1 #3).
     */
    fun forgetStaleWipe() {
        try {
            if (keyfiles.exists() && wipeMarker.exists()) wipeMarker.clear()
        } catch (ignored: IOException) {
            // Harmless while the keyfile is there; tried again when the app starts next.
        }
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
