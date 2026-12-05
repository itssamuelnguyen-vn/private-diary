package app.privatediary.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
 * the current [Screen] of [controller]. An error reported to [errors] shows as one line above the screen until it is
 * dismissed; the app runs on. [devCaptureWarning]: a development run lets screenshots see the window (DevCapture); a
 * warning line stays above every screen.
 */
@Composable
fun AppRoot(
    controller: AppController,
    clipboard: SecureClipboard,
    platform: MainPlatform,
    onQuit: () -> Unit,
    errors: UnexpectedErrors? = null,
    devCaptureWarning: Boolean = false,
) {
    val screen by controller.screen.collectAsState()
    DesktopTheme {
        CompositionLocalProvider(LocalClipboard provides clipboard) {
            Column(Modifier.fillMaxSize()) {
                errors?.let { UnexpectedErrorLine(it) }
                if (devCaptureWarning) DevCaptureWarning()
                Box(Modifier.weight(1f)) { ScreenContent(screen, controller, platform, onQuit) }
            }
        }
    }
}

@Composable
private fun UnexpectedErrorLine(errors: UnexpectedErrors) {
    val last by errors.last.collectAsState()
    val type = last ?: return
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 12.dp)
            .testTag(UiTags.UNEXPECTED_ERROR),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(S.UNEXPECTED_ERROR.format(type), color = MaterialTheme.colorScheme.onErrorContainer)
        TextButton(onClick = errors::dismiss, modifier = Modifier.testTag(UiTags.UNEXPECTED_ERROR_DISMISS)) {
            Text(S.CLOSE.text)
        }
    }
}

/** SPEC 9.2: development run with capture exclusion off. */
@Composable
private fun DevCaptureWarning() {
    Text(
        S.DEV_CAPTURE_WARNING.text,
        color = MaterialTheme.colorScheme.onError,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.error)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(UiTags.DEV_CAPTURE_WARNING),
    )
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
