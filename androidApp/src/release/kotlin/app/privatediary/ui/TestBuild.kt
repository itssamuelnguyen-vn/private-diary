package app.privatediary.ui

import androidx.compose.runtime.Composable

/**
 * Release build: not a test build, no banner (the debug and benchmark builds have the real one in `src/testBuilds`).
 */
internal object TestBuild {
    const val isTestBuild = false

    /** Nothing to show. */
    @Composable
    fun Banner() = Unit
}
