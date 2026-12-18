package app.privatediary.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.privatediary.desktop.security.DevCapture
import app.privatediary.desktop.ui.AppController
import app.privatediary.desktop.ui.AppIconImage
import app.privatediary.desktop.ui.AppRoot
import app.privatediary.desktop.ui.FileDialogs
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.Screen
import app.privatediary.desktop.ui.SecureClipboard
import app.privatediary.desktop.ui.SecureWindow
import app.privatediary.desktop.ui.UnexpectedErrors
import app.privatediary.desktop.ui.handleShortcut
import app.privatediary.desktop.ui.main.MainPlatform
import app.privatediary.desktop.ui.main.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.awt.Dimension
import kotlin.system.exitProcess

/** Smallest window (docs/design/desktop-ui.md section 5); AWT sizes are in scaled units, like dp. */
private const val MIN_WIDTH_DP = 960
private const val MIN_HEIGHT_DP = 600

/**
 * Ends the app at once when it must not run: a missing or blocked native library is named before anything else (SPEC
 * 5.6); nothing from the environment may undo the JVM flags of the installed app (SPEC 9.2, review 7e-D L9).
 */
private fun endUnlessStartable() {
    val missing = NativeLibraries.missing()
    if (missing.isNotEmpty()) {
        NativeLibraries.tell(missing)
        exitProcess(1)
    }
    val javaOptions = JavaOptionsCheck.offending()
    if (javaOptions.isNotEmpty()) {
        JavaOptionsCheck.tell(javaOptions)
        exitProcess(1)
    }
}

/** Starts the desktop app (SPEC 5): platform services first ([AppServices]), then the screens of [AppController]. */
@OptIn(ExperimentalComposeUiApi::class) // LocalWindowExceptionHandlerFactory
fun main() {
    // No unexpected error may show Java's error dialog and quit (SPEC 5): every thread and every window report here.
    val errors = UnexpectedErrors()
    errors.installAsDefault()
    endUnlessStartable()
    val services = AppServices.start()
    val scope = MainScope()
    val env = services.environment()
    val controller = AppController(env, scope, Dispatchers.IO)
    controller.start()
    val icon = AppIconImage.painter

    application {
        val windowState = rememberWindowState(width = 1200.dp, height = 800.dp)
        val placementBeforeFocus = remember { androidx.compose.runtime.mutableStateOf<WindowPlacement?>(null) }
        val screen by controller.screen.collectAsState()
        val themeMode by env.theme.mode.collectAsState()
        val systemDark by env.theme.system.dark.collectAsState()
        val quit = {
            controller.shutDown()
            services.close()
            scope.cancel()
            exitApplication()
        }
        CompositionLocalProvider(LocalWindowExceptionHandlerFactory provides errors.windowExceptionHandlerFactory()) {
            SecureWindow(
                title = S.APP_TITLE.text,
                state = windowState,
                icon = icon,
                onCloseRequest = { scope.launch { if (controller.closing.mayClose()) quit() } },
                darkTitleBar = themeMode.isDark(systemDark),
                onPreviewKeyEvent = { handleShortcut(controller, it) },
            ) {
                LaunchedEffect(window) { window.minimumSize = Dimension(MIN_WIDTH_DP, MIN_HEIGHT_DP) }
                (screen as? Screen.Main)?.let { FocusModeFullscreen(it.model, windowState, placementBeforeFocus) }
                val clipboard = remember { SecureClipboard(services.clipboard, Dispatchers.IO) }
                val platform = remember {
                    MainPlatform(
                        pickImages = { FileDialogs.pickImages(window) },
                        choosePackageTarget = { FileDialogs.choosePackageTarget(window) },
                    )
                }
                AppRoot(
                    controller,
                    clipboard,
                    platform,
                    onQuit = quit,
                    errors = errors,
                    devCaptureWarning = DevCapture.allowed,
                )
            }
        }
    }
}

/**
 * F11 (SPEC 5.2): focus mode is full screen; leaving it restores the placement the window had before ([saved], kept
 * across locks). A main screen that opens without focus mode leaves the window as it is (7d-D: every unlock used to
 * turn a maximized window back to floating).
 */
@Composable
private fun FocusModeFullscreen(
    model: MainViewModel,
    windowState: WindowState,
    saved: androidx.compose.runtime.MutableState<WindowPlacement?>,
) {
    val state by model.state.collectAsState()
    LaunchedEffect(state.focusMode) {
        val (placement, keep) = focusPlacement(state.focusMode, windowState.placement, saved.value)
        saved.value = keep
        windowState.placement = placement
    }
}

/**
 * The window placement for [focusMode], from the [current] one and the one [saved] before focus mode; returns it with
 * what to keep saved.
 */
internal fun focusPlacement(
    focusMode: Boolean,
    current: WindowPlacement,
    saved: WindowPlacement?,
): Pair<WindowPlacement, WindowPlacement?> = when {
    focusMode && current == WindowPlacement.Fullscreen -> current to saved
    focusMode -> WindowPlacement.Fullscreen to current
    current == WindowPlacement.Fullscreen -> (saved ?: WindowPlacement.Floating) to null
    else -> current to saved
}
