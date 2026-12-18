package app.privatediary.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalClipboard
import app.privatediary.desktop.security.ProtectionGap
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.lock.KeyMissingScreen
import app.privatediary.desktop.ui.lock.LockScreen
import app.privatediary.desktop.ui.lock.OneDriveWarningScreen
import app.privatediary.desktop.ui.lock.OutboxProblemScreen
import app.privatediary.desktop.ui.lock.StartupMessageScreen
import app.privatediary.desktop.ui.main.MainPlatform
import app.privatediary.desktop.ui.main.MainScreen
import app.privatediary.desktop.ui.main.shortcutOf
import app.privatediary.desktop.ui.onboarding.SetupScreen
import app.privatediary.desktop.ui.theme.AppTheme
import kotlinx.coroutines.launch

/**
 * The whole UI inside the window: the theme, the app clipboard ([clipboard]: every copy is sensitive, SPEC 9.2) and
 * the current [Screen] of [controller]. An error reported to [errors] shows as a notice strip (at the bottom)
 * until it is dismissed; the app runs on. [devCaptureWarning]: a development run lets screenshots see the window
 * (DevCapture); a warning line stays above every screen. Every key the screens see feeds the [KeyTracker] that
 * dialogs consult (docs/design/desktop-ui.md section 7: Enter held on a screen never confirms the dialog it opens).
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
    val keys = remember { KeyTracker() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    // Keys released while another window has the focus (a native file dialog) are never seen here.
    LaunchedEffect(windowFocused) { if (!windowFocused) keys.clear() }
    AppTheme(controller.theme) {
        CompositionLocalProvider(LocalClipboard provides clipboard, LocalKeyTracker provides keys) {
            Column(
                Modifier.fillMaxSize().onPreviewKeyEvent {
                    keys.onEvent(it)
                    false
                },
            ) {
                if (devCaptureWarning) DevCaptureWarning()
                val gaps by controller.protectionGaps.collectAsState()
                if (gaps.isNotEmpty()) ProtectionWarning(gaps)
                Box(Modifier.weight(1f)) {
                    ScreenContent(screen, controller, platform, onQuit, errors)
                    // The main screen shows notices in its writing area; every other screen at the bottom.
                    if (screen !is Screen.Main && errors != null) {
                        UnexpectedErrorNotice(errors, Modifier.align(Alignment.BottomCenter).padding(24.dp))
                    }
                    val copyFailed by clipboard.copyFailed.collectAsState()
                    if (copyFailed) {
                        NoticeBar(
                            text = S.COPY_FAILED.text,
                            textTag = UiTags.COPY_FAILED,
                            closeTag = UiTags.COPY_FAILED_DISMISS,
                            onClose = clipboard::dismissCopyFailed,
                            autoHide = true,
                            modifier = Modifier.align(Alignment.TopCenter).padding(24.dp),
                        )
                    }
                }
            }
            CloseQuestion(controller.closing, onQuit)
        }
    }
}

/** Irreversible: the text is nowhere else. Enter never closes, the focus starts on "Huỷ". */
@Composable
private fun CloseQuestion(closing: CloseGuard, onQuit: () -> Unit) {
    val asking by closing.asking.collectAsState()
    val losesText by closing.losesText.collectAsState()
    val pending by closing.pending.collectAsState()
    if (!asking) return
    val description = listOfNotNull(
        S.CLOSE_UNSAVED_BODY.text.takeIf { losesText },
        pending?.takeIf { it.steps > 0 }?.let { S.CLOSE_PENDING_STEPS.format(it.steps) },
        pending?.packages?.takeIf { it.isNotEmpty() }?.let { files ->
            S.CLOSE_PENDING_PACKAGES.format(files.joinToString("\n"))
        },
    ).joinToString("\n\n")
    val cancelFocus = remember { FocusRequester() }
    SecureDialog(
        tag = UiTags.CLOSE_DIALOG,
        icon = AppIcons.Alert,
        title = if (losesText) S.CLOSE_UNSAVED_TITLE.text else S.CLOSE_PENDING_TITLE.text,
        description = description,
        onCancel = closing::stay,
        onConfirm = onQuit,
        confirmEnabled = true,
        irreversible = true,
        cancelFocus = cancelFocus,
        footer = {
            SecondaryButton(
                S.CANCEL.text,
                closing::stay,
                UiTags.CANCEL,
                modifier = Modifier.focusRequester(cancelFocus),
            )
            val confirm = if (losesText) S.CLOSE_UNSAVED.text else S.CLOSE_ANYWAY.text
            PrimaryButton(confirm, onQuit, UiTags.CLOSE_CONFIRM, danger = true)
        },
    )
}

/** The last unexpected error (SPEC 5.5): the error's type only, until the user closes it. */
@Composable
fun UnexpectedErrorNotice(errors: UnexpectedErrors, modifier: Modifier = Modifier) {
    val last by errors.last.collectAsState()
    val type = last ?: return
    NoticeBar(
        text = S.UNEXPECTED_ERROR.format(type),
        textTag = UiTags.UNEXPECTED_ERROR,
        closeTag = UiTags.UNEXPECTED_ERROR_DISMISS,
        onClose = errors::dismiss,
        autoHide = false,
        modifier = modifier,
    )
}

/** SPEC 9.2: development run with capture exclusion off. */
@Composable
private fun ProtectionWarning(gaps: Set<ProtectionGap>) {
    val names = gaps.sortedBy { it.ordinal }.joinToString(", ") { gap ->
        when (gap) {
            ProtectionGap.CAPTURE -> S.PROTECTION_CAPTURE.text
            ProtectionGap.LOCK_EVENTS -> S.PROTECTION_LOCK_EVENTS.text
            ProtectionGap.CLIPBOARD -> S.PROTECTION_CLIPBOARD.text
        }
    }
    Text(
        S.PROTECTION_OFF.format(names),
        color = AppTheme.colors.onDevBanner,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .fillMaxWidth()
            .background(AppTheme.colors.devBanner)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(UiTags.PROTECTION_WARNING),
    )
}

@Composable
private fun DevCaptureWarning() {
    Text(
        S.DEV_CAPTURE_WARNING.text,
        color = AppTheme.colors.onDevBanner,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .fillMaxWidth()
            .background(AppTheme.colors.devBanner)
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
private fun ScreenContent(
    screen: Screen,
    controller: AppController,
    platform: MainPlatform,
    onQuit: () -> Unit,
    errors: UnexpectedErrors?,
) {
    val scope = rememberCoroutineScope()
    when (screen) {
        is Screen.OneDriveWarning -> OneDriveWarningScreen(screen.folder, controller::confirmOneDrive, onQuit)
        Screen.NoDataDirectory -> StartupMessageScreen(S.CANNOT_START_TITLE.text, S.NO_DATA_DIRECTORY.text, onQuit)
        Screen.AlreadyRunning -> StartupMessageScreen(S.CANNOT_START_TITLE.text, S.ALREADY_RUNNING.text, onQuit)
        Screen.CannotStart -> StartupMessageScreen(S.CANNOT_START_TITLE.text, S.CANNOT_START.text, onQuit)
        is Screen.KeyfileProblem -> StartupMessageScreen(
            S.CANNOT_START_TITLE.text,
            if (screen.newerVersion) S.KEYFILE_NEWER.text else S.KEYFILE_DAMAGED.text,
            // The one start-up screen that can come after a lock, so with text the lock could not save.
            { scope.launch { if (controller.closing.mayClose()) onQuit() } },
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
        is Screen.Main -> MainScreen(screen.model, platform, errors)
    }
}
