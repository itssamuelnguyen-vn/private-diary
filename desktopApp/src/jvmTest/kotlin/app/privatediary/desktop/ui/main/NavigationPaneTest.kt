package app.privatediary.desktop.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * The export button of the navigation column (docs/design/desktop-ui.md section 5; owner's check 2026-12-06:
 * "Xuất gói sang điện thoại" was cut at every window size). The short label fits; the full name stays for screen
 * readers and in the tooltip.
 */
class NavigationPaneTest {
    @get:Rule
    val rule = createComposeRule()

    private val actions = NavigationActions(
        onNew = {},
        onFilter = {},
        onExport = {},
        onMarkSent = {},
        onSettings = {},
        onLock = {},
    )

    @Test
    fun `the export label fits the button of the full-width column, even with a two-digit badge`() {
        rule.setContent {
            AppTheme(dark = false) {
                // The room inside the button: the column minus its padding (14 each side) and the button's (12).
                Box(Modifier.requiredWidth(NAV_WIDTH - 28.dp - 24.dp)) { ExportLabel(readyCount = 99) }
            }
        }
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag(UiTags.EXPORT_LABEL, useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        val layout = results.single()
        assertEquals(S.EXPORT_TO_PHONE.text, layout.layoutInput.text.text)
        assertTrue(layout.lineCount == 1 && !layout.isLineEllipsized(0), "the export label was cut")
    }

    @Test
    fun `no badge when nothing is ready`() {
        // 7d-D K16c: the dimmed button showed a "0".
        rule.setContent { AppTheme(dark = false) { ExportLabel(readyCount = 0) } }
        assertTrue(rule.onAllNodes(androidx.compose.ui.test.hasText("0")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the export button keeps its full name for screen readers`() {
        rule.setContent {
            AppTheme(dark = false) {
                NavigationPane(
                    rail = false,
                    filter = OutboxFilter.ALL,
                    allCount = 3,
                    readyCount = 2,
                    canMarkSent = false,
                    actions = actions,
                )
            }
        }
        rule.onNodeWithTag(UiTags.EXPORT).assert(hasText(S.EXPORT_BUTTON.format(2)))
    }
}
