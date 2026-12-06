package app.privatediary.desktop.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.tempDir
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * Light and dark (docs/design/desktop-ui.md section 1): one theme for every screen, switched at once by the user's
 * choice, and in "follow Windows" by Windows' own mode as soon as it changes.
 */
@OptIn(ExperimentalPathApi::class)
class ThemeTest {
    @get:Rule
    val rule = createComposeRule()

    private val dir = tempDir("pd-theme-ui-test")
    private val store = ThemePreferenceStore(dir.resolve(ThemePreferenceStore.FILE_NAME))

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    /** A box painted with the current `bg` token. */
    @Composable
    private fun Probe() {
        Box(Modifier.size(24.dp).background(AppTheme.colors.bg).testTag(PROBE))
    }

    private fun probeColor(): Color = rule.onNodeWithTag(PROBE).captureToImage().toPixelMap()[12, 12]

    @Test
    fun `the user's choice switches between light and dark at once`() {
        val controller = ThemeController(store, SystemTheme.Fixed(dark = false))
        rule.setContent { AppTheme(controller) { Probe() } }
        assertEquals(AppColors.Light.bg, probeColor())
        rule.runOnIdle { controller.select(ThemeMode.DARK) }
        assertEquals(AppColors.Dark.bg, probeColor())
        rule.runOnIdle { controller.select(ThemeMode.LIGHT) }
        assertEquals(AppColors.Light.bg, probeColor())
    }

    @Test
    fun `follow Windows changes as soon as Windows does`() {
        val windows = SystemTheme.Fixed(dark = false)
        val controller = ThemeController(store, windows)
        rule.setContent { AppTheme(controller) { Probe() } }
        assertEquals(AppColors.Light.bg, probeColor())
        rule.runOnIdle { windows.set(true) }
        assertEquals(AppColors.Dark.bg, probeColor())
        rule.runOnIdle { windows.set(false) }
        assertEquals(AppColors.Light.bg, probeColor())
    }

    @Test
    fun `a fixed choice ignores Windows`() {
        val windows = SystemTheme.Fixed(dark = true)
        store.write(ThemeMode.LIGHT)
        val controller = ThemeController(store, windows)
        rule.setContent { AppTheme(controller) { Probe() } }
        assertEquals(AppColors.Light.bg, probeColor())
        rule.runOnIdle { windows.set(false) }
        rule.runOnIdle { windows.set(true) }
        assertEquals(AppColors.Light.bg, probeColor())
    }

    @Test
    fun `the theme exposes both bundled typefaces`() {
        var type: AppType? = null
        rule.setContent {
            AppTheme(dark = false) {
                type = AppTheme.type
                BasicText("ặ ỡ ự Đ", style = AppTheme.type.entryBody)
            }
        }
        rule.waitForIdle()
        val t = checkNotNull(type)
        assertEquals(AppFonts.serif, t.entryBody.fontFamily)
        assertEquals(AppFonts.ui, t.body.fontFamily)
        assertTrue(t.entryBody.fontFamily != t.body.fontFamily)
    }

    private companion object {
        const val PROBE = "theme_probe"
    }
}
