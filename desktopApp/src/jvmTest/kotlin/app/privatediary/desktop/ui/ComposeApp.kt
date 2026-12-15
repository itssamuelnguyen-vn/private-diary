package app.privatediary.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import app.privatediary.desktop.ui.main.MainPlatform
import java.nio.file.Path
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.swing.Swing

/** Real app screens on a temporary data directory, driven like the window does (window-level shortcuts). */
internal class ComposeApp(
    val rule: ComposeContentTestRule,
    val desktop: TestDesktop = TestDesktop(),
    var packageTarget: Path? = null,
    var pickedImages: List<Path> = emptyList(),
    private val errors: UnexpectedErrors = UnexpectedErrors(),
    private val devCaptureWarning: Boolean = false,
) {
    /** When set, the image picker throws it, as the native dialog did ("Can't get drawing surface lock"). */
    var pickImagesError: Throwable? = null

    /** When set, the "save as" dialog stays open until it completes (the user picks a file later). */
    var packageTargetPending: CompletableDeferred<Path?>? = null

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    val controller = AppController(desktop.env, scope, Dispatchers.IO)
    var quitCalls = 0

    fun start() {
        controller.start()
        val clipboard = SecureClipboard(desktop.clipboard, Dispatchers.IO)
        val platform = MainPlatform(
            pickImages = { pickImagesError?.let { throw it } ?: pickedImages },
            choosePackageTarget = { packageTargetPending?.await() ?: packageTarget },
        )
        rule.setContent {
            Box(Modifier.fillMaxSize().onPreviewKeyEvent { handleShortcut(controller, it) }) {
                AppRoot(
                    controller,
                    clipboard,
                    platform,
                    onQuit = { quitCalls++ },
                    errors = errors,
                    devCaptureWarning = devCaptureWarning,
                )
            }
        }
    }

    /** Waits (real time, background work included) until a node with [tag] is shown. */
    fun waitFor(tag: String, timeoutMs: Long = WAIT_MS) {
        rule.waitUntil(timeoutMs) { rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }
    }

    fun waitUntil(timeoutMs: Long = WAIT_MS, condition: () -> Boolean) = rule.waitUntil(timeoutMs, condition)

    companion object {
        const val WAIT_MS = 10_000L
    }
}

/** The text an editable field gives to accessibility (for a password field: one bullet per character, [masked]). */
internal fun SemanticsNodeInteraction.editableText(): String =
    fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

/**
 * What a password field shows to accessibility: one bullet per typed character, never the text (SPEC 9.1). Tests of
 * password fields compare with this instead of the typed text.
 */
internal fun masked(typed: String): String = "\u2022".repeat(typed.length)
