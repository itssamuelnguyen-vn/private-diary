package app.privatediary.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.privatediary.security.DebugCapture

/**
 * Every screen of the app, under the banners of the builds that are not the release: the amber "test build" banner of
 * the debug and benchmark builds ([TestBuild], owner 2026-12-18) and, below it, the red banner of the debug build while
 * screen capture is allowed ([DebugCapture], SPEC 9.1). The release build shows [content] alone.
 */
@Composable
internal fun AppFrame(captureAllowed: Boolean, content: @Composable () -> Unit) {
    if (!TestBuild.isTestBuild && !captureAllowed) {
        content()
        return
    }
    Column(Modifier.fillMaxSize()) {
        TestBuild.Banner()
        // The top banner already sits below the status bar: nothing under it pads for it again.
        Column(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) {
            if (captureAllowed) DebugCapture.Banner()
            Box(Modifier.weight(1f)) { content() }
        }
    }
}
