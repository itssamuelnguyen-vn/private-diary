package app.privatediary.desktop.security

/**
 * Where text copied from the app goes (SPEC 5.5, 9.2): marked so that it stays out of clipboard history and the
 * cloud clipboard, and removed again after [CLEAR_AFTER_MS] if it is still there. The UI routes every copy and cut
 * through this (`ui.SecureClipboard`); the app also calls [clearIfOurs] when it locks.
 */
interface SensitiveClipboard {
    /** Puts [text] on the clipboard; false if the clipboard could not be set (then nothing of ours is on it). */
    fun copy(text: String): Boolean

    /** Empties the clipboard if it still holds the last [copy]; anything copied since is left alone. */
    fun clearIfOurs()

    companion object {
        /** SPEC 5.5, 9.2: 60 seconds. */
        const val CLEAR_AFTER_MS: Long = 60_000L
    }
}
