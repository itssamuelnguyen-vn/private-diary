package app.privatediary

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import app.privatediary.security.DebugCapture
import app.privatediary.security.LocalScreenCaptureAllowed
import androidx.fragment.app.FragmentActivity
import app.privatediary.security.excludeFromAutofill
import app.privatediary.security.secureWindow
import app.privatediary.ui.AppNavHost
import app.privatediary.ui.theme.DiaryTheme
import app.privatediary.ui.theme.ThemeMode
import app.privatediary.ui.theme.ThemePreferenceStore
import org.koin.compose.koinInject

/**
 * The only Activity. A [FragmentActivity] because BiometricPrompt needs one.
 *
 * [secureWindow] runs BEFORE `super.onCreate` and `setContent` (SPEC 9.1, requirement 5): FLAG_SECURE and the blank
 * recents thumbnail are in place before anything is drawn; autofill is off before any content exists. In the debug
 * build with the UI-audit marker (SPEC 9.1) FLAG_SECURE is left off and a red banner sits above every screen.
 */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val captureAllowed = secureWindow()
        super.onCreate(savedInstanceState)
        excludeFromAutofill()
        enableEdgeToEdge()
        setContent {
            val themes = koinInject<ThemePreferenceStore>()
            val mode by themes.mode.collectAsState(initial = ThemeMode.SYSTEM)
            DiaryTheme(mode) {
                CompositionLocalProvider(LocalScreenCaptureAllowed provides captureAllowed) {
                    if (captureAllowed) {
                        Column(Modifier.fillMaxSize()) {
                            DebugCapture.Banner()
                            Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) { AppNavHost() }
                        }
                    } else {
                        AppNavHost()
                    }
                }
            }
        }
    }
}
