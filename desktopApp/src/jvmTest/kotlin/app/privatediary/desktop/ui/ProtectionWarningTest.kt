package app.privatediary.desktop.ui

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import app.privatediary.desktop.security.ProtectionGap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlinx.coroutines.cancel
import org.junit.Rule

/** Review 7e-D L7: while a Windows protection is not on, every screen says so; normally there is no such line. */
class ProtectionWarningTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule)

    @AfterTest
    fun cleanUp() {
        app.scope.cancel()
        app.desktop.close()
    }

    @Test
    fun `no warning while every protection is on`() {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.PROTECTION_WARNING).assertDoesNotExist()
    }

    @Test
    fun `a protection that could not be turned on is named on the screen`() {
        app.desktop.env.protection.report(ProtectionGap.LOCK_EVENTS)
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.PROTECTION_WARNING)
            .assertTextEquals(S.PROTECTION_OFF.format(S.PROTECTION_LOCK_EVENTS.text))
    }
}
