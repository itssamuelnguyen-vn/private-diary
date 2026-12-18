package app.privatediary.security

import androidx.compose.runtime.Composable

/**
 * Release and benchmark builds (source set `src/noCapture`, shared by both): screen capture is never allowed, there is
 * no marker file name to look for and no banner (SPEC 9.1). The debug build has the real switch in `src/debug`.
 */
internal object DebugCapture {
    /** Empty: there is no marker file in this build. */
    const val markerName = ""

    /** Nothing to show: capture is never allowed. */
    @Composable
    fun Banner() = Unit
}
