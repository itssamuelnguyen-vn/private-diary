package app.privatediary.desktop.ui

import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The native Windows file dialogs (AWT `FileDialog`). They show file names only, never diary content, and are not
 * excluded from capture: JAWT cannot reach their window (WindowsDisplayAffinity skips them, SPEC 9.2).
 */
object FileDialogs {
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    const val PACKAGE_EXTENSION: String = "pdpkg"

    /** Lets the user pick image files; empty when cancelled. */
    fun pickImages(owner: Frame?): List<Path> {
        val dialog = FileDialog(owner, S.ADD_IMAGES.text, FileDialog.LOAD)
        dialog.isMultipleMode = true
        dialog.file = IMAGE_EXTENSIONS.joinToString(";") { "*.$it" }
        dialog.isVisible = true
        return dialog.files.orEmpty().map { it.toPath() }.filter(::isImageName)
    }

    /** Asks where to save a package; null when cancelled. The name ends with `.pdpkg`. */
    fun choosePackageTarget(owner: Frame?, now: LocalDateTime = LocalDateTime.now()): Path? {
        val dialog = FileDialog(owner, S.EXPORT_CHOOSE_FILE.text, FileDialog.SAVE)
        dialog.file = defaultPackageName(now)
        dialog.isVisible = true
        val dir = dialog.directory
        val name = dialog.file
        return if (dir == null || name == null) null else Path.of(dir, withPackageExtension(name))
    }

    /** [name] ending in `.pdpkg` (added when missing). */
    fun withPackageExtension(name: String): String =
        if (name.endsWith(".$PACKAGE_EXTENSION", ignoreCase = true)) name else "$name.$PACKAGE_EXTENSION"

    /** `PrivateDiary-YYYYMMDD-HHmm.pdpkg` (SPEC 7.2 naming, the internal app name). */
    fun defaultPackageName(now: LocalDateTime): String =
        "PrivateDiary-" + now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".$PACKAGE_EXTENSION"

    fun isImageName(path: Path): Boolean =
        path.fileName?.toString()?.substringAfterLast('.', "")?.lowercase() in IMAGE_EXTENSIONS
}
