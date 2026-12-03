package app.privatediary

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import app.privatediary.security.excludeFromAutofill
import app.privatediary.security.secureWindow
import app.privatediary.ui.AppNavHost
import app.privatediary.ui.theme.DiaryTheme

/**
 * The only Activity. A [FragmentActivity] because BiometricPrompt needs one.
 *
 * [secureWindow] runs BEFORE `super.onCreate` and `setContent` (SPEC 9.1, requirement 5): FLAG_SECURE and the blank
 * recents thumbnail are in place before anything is drawn; autofill is off before any content exists.
 */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        secureWindow()
        super.onCreate(savedInstanceState)
        excludeFromAutofill()
        enableEdgeToEdge()
        setContent {
            DiaryTheme {
                AppNavHost()
            }
        }
    }
}
