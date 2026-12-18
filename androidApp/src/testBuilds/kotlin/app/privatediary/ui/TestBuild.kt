package app.privatediary.ui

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

/**
 * DEBUG AND BENCHMARK BUILDS ONLY (source set `src/testBuilds`; the release build has a stand-in in `src/release`).
 *
 * Owner, 2026-12-18: a test build says so on every screen, lock screen and setup included, because tests may wipe its
 * data. Amber, unlike the red banner of [app.privatediary.security.DebugCapture]; both can show at once.
 */
internal object TestBuild {
    const val isTestBuild = true

    /** A fixed colour in both themes, like the screen-capture banner. */
    private val BANNER_AMBER = Color(0xFFF2A900)

    /** The banner at the top of every screen. Pads itself below the status bar. */
    @Composable
    fun Banner() {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(BANNER_AMBER)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag(UiTags.TEST_BUILD_BANNER),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.test_build_banner), color = Color.Black, fontWeight = FontWeight.SemiBold)
        }
    }
}
