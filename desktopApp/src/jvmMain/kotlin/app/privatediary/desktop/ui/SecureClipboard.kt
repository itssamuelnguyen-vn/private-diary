package app.privatediary.desktop.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.asAwtTransferable
import app.privatediary.desktop.security.SensitiveClipboard
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * The Compose clipboard of the app (provided as `LocalClipboard`): every copy and cut from a text field or a
 * selection goes to [sensitive] (out of the clipboard history and the cloud clipboard, cleared after 60 s; SPEC 5.5,
 * 9.2). Pasting reads the normal system clipboard.
 */
@OptIn(ExperimentalComposeUiApi::class) // ClipEntry.asAwtTransferable: the only way to read a desktop clip entry.
class SecureClipboard(
    private val sensitive: SensitiveClipboard,
    private val io: CoroutineContext,
) : Clipboard {
    private val system get() = Toolkit.getDefaultToolkit().systemClipboard
    private val mutableCopyFailed = MutableStateFlow(false)

    /** The last copy could not be made (review 7e-D L6): nothing of it is on the clipboard; the screen says so. */
    val copyFailed: StateFlow<Boolean> = mutableCopyFailed.asStateFlow()

    fun dismissCopyFailed() {
        mutableCopyFailed.value = false
    }

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val text = clipEntry?.asAwtTransferable?.let(::textOf)
        withContext(io) {
            if (text == null) sensitive.clearIfOurs() else mutableCopyFailed.value = !sensitive.copy(text)
        }
    }

    override suspend fun getClipEntry(): ClipEntry? = withContext(io) {
        try {
            system.getContents(null)?.let(::ClipEntry)
        } catch (expected: IllegalStateException) {
            null // Clipboard busy in another app: nothing to paste now.
        }
    }

    @Deprecated("Deprecated in Compose's Clipboard; kept because the interface still requires it.")
    override val nativeClipboard: java.awt.datatransfer.Clipboard get() = system

    private fun textOf(transferable: java.awt.datatransfer.Transferable): String? = try {
        transferable.getTransferData(DataFlavor.stringFlavor) as? String
    } catch (expected: UnsupportedFlavorException) {
        null
    } catch (expected: IOException) {
        null
    }
}
