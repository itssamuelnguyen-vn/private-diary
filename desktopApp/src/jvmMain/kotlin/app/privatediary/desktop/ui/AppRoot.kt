package app.privatediary.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalClipboard
import app.privatediary.desktop.ui.lock.KeyMissingScreen
import app.privatediary.desktop.ui.lock.LockScreen
import app.privatediary.desktop.ui.lock.OneDriveWarningScreen
import app.privatediary.desktop.ui.lock.OutboxProblemScreen
import app.privatediary.desktop.ui.lock.StartupMessageScreen
import app.privatediary.desktop.ui.main.MainPlatform
import app.privatediary.desktop.ui.main.MainScreen
import app.privatediary.desktop.ui.main.shortcutOf
import app.privatediary.desktop.ui.onboarding.SetupScreen

/**
 * The whole UI inside the window: the theme, the app clipboard ([clipboard]: every copy is sensitive, SPEC 9.2) and
 * the current [Screen] of [controller].
 */
@Composable
fun AppRoot(controller: AppController, clipboard: SecureClipboard, platform: MainPlatform, onQuit: () -> Unit) {
    val screen by controller.screen.collectAsState()
    DesktopTheme {
        CompositionLocalProvider(LocalClipboard provides clipboard) {
            ScreenContent(screen, controller, platform, onQuit)
        }
    }
}

/** Window-level key handler (SPEC 5.2): runs a shortcut of the main screen, whatever has the focus. */
fun handleShortcut(controller: AppController, event: KeyEvent): Boolean {
    val main = (controller.screen.value as? Screen.Main)?.model
    val shortcut = shortcutOf(event)
    return main != null && shortcut != null && main.onShortcut(shortcut)
}

@Composable
private fun ScreenContent(screen: Screen, controller: AppController, platform: MainPlatform, onQuit: () -> Unit) {
    when (screen) {
        is Screen.OneDriveWarning -> OneDriveWarningScreen(screen.folder, controller::confirmOneDrive, onQuit)
        Screen.NoDataDirectory -> StartupMessageScreen(S.CANNOT_START_TITLE.text, S.NO_DATA_DIRECTORY.text, onQuit)
        Screen.AlreadyRunning -> StartupMessageScreen(S.CANNOT_START_TITLE.text, S.ALREADY_RUNNING.text, onQuit)
        Screen.CannotStart -> StartupMessageScreen(S.CANNOT_START_TITLE.text, S.CANNOT_START.text, onQuit)
        is Screen.KeyfileProblem -> StartupMessageScreen(
            S.CANNOT_START_TITLE.text,
            if (screen.newerVersion) S.KEYFILE_NEWER.text else S.KEYFILE_DAMAGED.text,
            onQuit,
        )
        is Screen.Setup -> {
            val state by screen.model.state.collectAsState()
            SetupScreen(state, screen.model::setDeviceName, screen.model::setRememberOnWindows, screen.model::create)
        }
        is Screen.Lock -> {
            val state by screen.model.state.collectAsState()
            LockScreen(
                state,
                screen.model::remainingLockoutMs,
                screen.model::unlock,
                screen.model::unlockWithWindowsAccount,
                screen.model::disableWindowsAccount,
            )
        }
        is Screen.KeyMissing -> {
            val failed by screen.model.failed.collectAsState()
            KeyMissingScreen(failed, screen.model::delete, onQuit)
        }
        is Screen.OutboxProblem -> {
            val state by screen.model.state.collectAsState()
            OutboxProblemScreen(
                state,
                screen.model::setDeviceName,
                screen.model::createEmptyOutbox,
                screen.model::lockAgain,
            )
        }
        is Screen.Main -> MainScreen(screen.model, platform)
    }
}
