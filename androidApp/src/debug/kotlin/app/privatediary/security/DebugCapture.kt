package app.privatediary.security

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.UiTags

/**
 * DEBUG BUILD ONLY (this source set is not compiled into release or benchmark; see `src/noCapture`).
 *
 * Lets the UI audit take `adb exec-out screencap` pictures: when the marker file exists in `no_backup/`, the window is
 * created without FLAG_SECURE and every screen shows a red banner saying so. The marker can only be written by
 * `tool\adb_guard.ps1 shell run-as app.privatediary.debug touch no_backup/debug-allow-screencapture`: `run-as`
 * works only for a debuggable app, and no other app can write into this app's private folder. Off by default (no file).
 */
internal object DebugCapture {
    /** A fixed debug-only colour: the warning looks the same in both themes, like the desktop `devBanner`. */
    private val BANNER_RED = Color(0xFFB3261E)

    /**
     * Name of the marker file in `noBackupFilesDir`; empty in release and benchmark. Read once in `onCreate`: restart
     * the app after adding or removing the file.
     */
    const val markerName = "debug-allow-screencapture"

    /** The red banner shown on every screen while screen capture is allowed. Pads itself below the status bar. */
    @Composable
    fun Banner() {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(BANNER_RED)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag(UiTags.DEBUG_CAPTURE_BANNER),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.debug_capture_banner),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
