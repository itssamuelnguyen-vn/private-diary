package app.privatediary.desktop.ui

import app.privatediary.desktop.security.DevCapture
import app.privatediary.desktop.security.windows.DesktopPlatform
import app.privatediary.desktop.security.windows.WindowsDisplayAffinity
import app.privatediary.desktop.security.windows.WindowsFileDialog
import app.privatediary.desktop.security.windows.WindowsFileDialog.Outcome
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

/**
 * The file dialogs (docs/design/desktop-ui.md section 8, SPEC 5.5): the Windows 11 dialog ([WindowsFileDialog]),
 * modal to the app window; if Windows cannot create it, AWT's `FileDialog` as before (only the HRESULT is reported,
 * never a path). Both show file names only, never diary content; neither is excluded from capture. Called from the
 * UI thread; they suspend while the dialog is open.
 */
object FileDialogs {
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    const val PACKAGE_EXTENSION: String = "pdpkg"

    /** Lets the user pick image files; empty when cancelled. Throws if the dialog fails once open. */
    suspend fun pickImages(owner: Frame?): List<Path> {
        val patterns = IMAGE_EXTENSIONS.joinToString(";") { "*.$it" }
        val native = if (DesktopPlatform.isWindows) {
            WindowsFileDialog.pickFiles(ownerHandle(owner), S.ADD_IMAGES.text, S.IMAGE_FILTER.text, patterns)
        } else {
            null
        }
        val picked = when (native) {
            is Outcome.Picked -> native.paths
            Outcome.Cancelled -> emptyList()
            is Outcome.Unavailable, null -> {
                native?.let { reportUnavailable(it) }
                withContext(Dispatchers.Swing) { awtPickImages(owner, patterns) }
            }
        }
        return picked.filter(::isImageName)
    }

    /** Asks where to save a package; null when cancelled. The name ends with `.pdpkg`. */
    suspend fun choosePackageTarget(owner: Frame?, now: LocalDateTime = LocalDateTime.now()): Path? {
        val name = defaultPackageName(now)
        val native = if (DesktopPlatform.isWindows) {
            WindowsFileDialog.chooseSaveTarget(
                ownerHandle(owner),
                S.EXPORT_CHOOSE_FILE.text,
                name,
                S.PACKAGE_FILTER.text,
                PACKAGE_EXTENSION,
            )
        } else {
            null
        }
        return when (native) {
            is Outcome.Picked -> native.paths.firstOrNull()?.let {
                it.resolveSibling(withPackageExtension(it.fileName.toString()))
            }
            Outcome.Cancelled -> null
            is Outcome.Unavailable, null -> {
                native?.let { reportUnavailable(it) }
                withContext(Dispatchers.Swing) { awtChooseTarget(owner, name) }
            }
        }
    }

    /** [name] ending in `.pdpkg` (added when missing). */
    fun withPackageExtension(name: String): String =
        if (name.endsWith(".$PACKAGE_EXTENSION", ignoreCase = true)) name else "$name.$PACKAGE_EXTENSION"

    /** `PrivateDiary-YYYYMMDD-HHmm.pdpkg` (SPEC 7.2 naming, the internal app name). */
    fun defaultPackageName(now: LocalDateTime): String =
        "PrivateDiary-" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".$PACKAGE_EXTENSION"

    fun isImageName(path: Path): Boolean =
        path.fileName?.toString()?.substringAfterLast('.', "")?.lowercase() in IMAGE_EXTENSIONS

    /** The app window's handle, read on the UI thread (JAWT); null leaves the dialog without an owner. */
    private suspend fun ownerHandle(owner: Frame?) =
        owner?.let { withContext(Dispatchers.Swing) { WindowsDisplayAffinity.hwndOf(it) } }

    /** Only the HRESULT, on stderr in a development run ([DevCapture.printLine]); never a path or a file name. */
    private fun reportUnavailable(outcome: Outcome.Unavailable) {
        DevCapture.printLine("IFileDialog unavailable: 0x%08X; using the AWT dialog".format(outcome.hresult))
    }

    private fun awtPickImages(owner: Frame?, patterns: String): List<Path> {
        val dialog = FileDialog(owner, S.ADD_IMAGES.text, FileDialog.LOAD)
        dialog.isMultipleMode = true
        dialog.file = patterns
        dialog.isVisible = true
        return dialog.files.orEmpty().map { it.toPath() }
    }

    private fun awtChooseTarget(owner: Frame?, name: String): Path? {
        val dialog = FileDialog(owner, S.EXPORT_CHOOSE_FILE.text, FileDialog.SAVE)
        dialog.file = name
        dialog.isVisible = true
        val dir = dialog.directory
        val chosen = dialog.file
        return if (dir == null || chosen == null) null else Path.of(dir, withPackageExtension(chosen))
    }
}
