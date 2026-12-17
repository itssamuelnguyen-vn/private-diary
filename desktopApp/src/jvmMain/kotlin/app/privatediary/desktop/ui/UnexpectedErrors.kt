package app.privatediary.desktop.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import app.privatediary.desktop.security.DevCapture
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import java.awt.Window
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Unexpected errors anywhere in the app (SPEC 5): never Java's error dialog, never an exit. Compose's default window
 * handler showed the error in a dialog and then closed the window, which quit the app (the "Thêm ảnh" crash,
 * 2026-12-05). Errors from the window ([windowExceptionHandlerFactory]) and from every other thread
 * ([installAsDefault]) come here instead; the window shows one line with the error's type until it is dismissed, and
 * the app runs on.
 *
 * Only the type and the stack frames are kept or printed (to stderr, in a development run only:
 * [DevCapture.printLine]), never a message: a library's message could hold a file name.
 */
class UnexpectedErrors {
    private val mutableLast = MutableStateFlow<String?>(null)

    /** Simple class name of the last unexpected error, or null. */
    val last: StateFlow<String?> = mutableLast.asStateFlow()

    fun report(error: Throwable) {
        mutableLast.value = error.javaClass.simpleName
        printFrames(error)
    }

    fun dismiss() {
        mutableLast.value = null
    }

    /** For `LocalWindowExceptionHandlerFactory`: report and keep the window open. */
    @OptIn(ExperimentalComposeUiApi::class)
    fun windowExceptionHandlerFactory(): WindowExceptionHandlerFactory = object : WindowExceptionHandlerFactory {
        override fun exceptionHandler(window: Window): WindowExceptionHandler = WindowExceptionHandler { report(it) }
    }

    /** Reports errors no one caught on any thread; closing puts the previous default handler back. */
    fun installAsDefault(): AutoCloseable {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> report(error) }
        return AutoCloseable { Thread.setDefaultUncaughtExceptionHandler(previous) }
    }

    private fun printFrames(error: Throwable) {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_CAUSES) {
            DevCapture.printLine(current.javaClass.name)
            current.stackTrace.forEach { DevCapture.printLine("\tat $it") }
            current = current.cause.takeIf { it !== current }
            depth++
        }
    }

    private companion object {
        const val MAX_CAUSES = 8
    }
}
