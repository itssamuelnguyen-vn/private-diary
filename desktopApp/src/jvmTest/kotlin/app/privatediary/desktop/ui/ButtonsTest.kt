package app.privatediary.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import app.privatediary.desktop.ui.theme.AppColors
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/**
 * The main button's two fills (docs/design/desktop-ui.md sections 2 and 7): `accent`, or `danger` for a dialog whose
 * action cannot be undone, in both themes.
 */
class ButtonsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun fills(dark: Boolean): Pair<Color, Color> {
        rule.setContent {
            AppTheme(dark = dark) {
                Column {
                    PrimaryButton("Lưu", {}, "plain")
                    PrimaryButton("Huỷ bản nháp", {}, "danger", danger = true)
                }
            }
        }
        return rule.onNodeWithTag("plain").fillColor() to rule.onNodeWithTag("danger").fillColor()
    }

    @Test
    fun `light theme - accent for a main button, danger for an irreversible one`() {
        assertEquals(AppColors.Light.accent to AppColors.Light.danger, fills(dark = false))
    }

    @Test
    fun `dark theme - accent for a main button, danger for an irreversible one`() {
        assertEquals(AppColors.Dark.accent to AppColors.Dark.danger, fills(dark = true))
    }
}
