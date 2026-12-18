package app.privatediary.desktop.security

/**
 * The clipboard on Windows when its owner window could not be made (review 7e-D L7): copying is refused rather than
 * done without the markers that keep it out of the clipboard history and the cloud clipboard. The UI warns.
 */
class RefusingClipboard : SensitiveClipboard {
    override fun copy(text: String): Boolean = false

    override fun clearIfOurs() = Unit
}
