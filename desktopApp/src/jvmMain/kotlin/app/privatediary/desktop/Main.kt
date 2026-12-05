package app.privatediary.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.privatediary.desktop.security.DevCapture
import app.privatediary.desktop.ui.AppController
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
import org.jetbrains.skia.Image

private const val ICON_RESOURCE = "icon.png"

/** Starts the desktop app (SPEC 5): platform services first ([AppServices]), then the screens of [AppController]. */
@OptIn(ExperimentalComposeUiApi::class) // LocalWindowExceptionHandlerFactory
fun main() {
    // No unexpected error may show Java's error dialog and quit (SPEC 5): every thread and every window report here.
    val errors = UnexpectedErrors()
    errors.installAsDefault()
    val services = AppServices.start()
    val scope = MainScope()
    val env = services.environment()
    val controller = AppController(env, scope, Dispatchers.IO)
    controller.start()
    val icon = loadIcon()

    application {
        val windowState = rememberWindowState(width = 1200.dp, height = 800.dp)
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
                onCloseRequest = quit,
                darkTitleBar = themeMode.isDark(systemDark),
                onPreviewKeyEvent = { handleShortcut(controller, it) },
            ) {
                (screen as? Screen.Main)?.let { FocusModeFullscreen(it.model, windowState) }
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

/** F11 (SPEC 5.2): focus mode is full screen; leaving it restores the window. */
@Composable
private fun FocusModeFullscreen(model: MainViewModel, windowState: WindowState) {
    val state by model.state.collectAsState()
    LaunchedEffect(state.focusMode) {
        windowState.placement = if (state.focusMode) WindowPlacement.Fullscreen else WindowPlacement.Floating
    }
}

/** Reads icon.png from the classpath and decodes it with Skia (no Compose resources library needed). */
private fun loadIcon(): Painter? {
    val bytes = Thread.currentThread().contextClassLoader
        ?.getResourceAsStream(ICON_RESOURCE)
        ?.use { it.readBytes() }
        ?: return null
    return BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap())
}
