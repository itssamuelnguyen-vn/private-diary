package app.privatediary

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.privatediary.security.DebugCapture
import app.privatediary.security.LocalScreenCaptureAllowed
import app.privatediary.security.ProvideSensitiveClipboard
import app.privatediary.security.SensitiveClipboard
import androidx.fragment.app.FragmentActivity
import app.privatediary.security.excludeFromAutofill
import app.privatediary.security.secureWindow
import app.privatediary.domain.PickerGate
import app.privatediary.ui.AppNavHost
import app.privatediary.ui.components.AppPickers
import app.privatediary.ui.components.LocalAppPickers
import app.privatediary.ui.components.SaveKind
import app.privatediary.ui.components.openPicker
import org.koin.core.context.GlobalContext
import app.privatediary.ui.theme.DiaryTheme
import app.privatediary.ui.theme.ThemeMode
import app.privatediary.ui.theme.ThemePreferenceStore
import org.koin.compose.koinInject

/**
 * The only Activity with screens ([ReceivePackageActivity] has none). A [FragmentActivity] because BiometricPrompt
 * needs one.
 *
 * [secureWindow] runs BEFORE `super.onCreate` and `setContent` (SPEC 9.1, requirement 5): FLAG_SECURE and the blank
 * recents thumbnail are in place before anything is drawn; autofill is off before any content exists. In the debug
 * build with the UI-audit marker (SPEC 9.1) FLAG_SECURE is left off and a red banner sits above every screen.
 */
class MainActivity : FragmentActivity() {
    private val pickerGate: PickerGate by lazy { GlobalContext.get().get() }
    private val clipboard: SensitiveClipboard by lazy { GlobalContext.get().get() }

    /**
     * SPEC 7.3: "choose where to save" is registered here, not in the backup screen, so its result arrives even after
     * an auto-lock dropped that screen; [PickerGate] then deletes the empty document it created.
     */
    private val saveDocument = SaveKind.entries.associateWith { kind ->
        registerForActivityResult(ActivityResultContracts.CreateDocument(kind.mime)) { uri ->
            pickerGate.onCreated(uri?.toString())
        }
    }

    private fun save(kind: SaveKind, name: String) =
        saveDocument.getValue(kind).openPicker(this, name) { pickerGate.onCreated(null) }

    override fun onCreate(savedInstanceState: Bundle?) {
        val captureAllowed = secureWindow()
        super.onCreate(savedInstanceState)
        excludeFromAutofill()
        enableEdgeToEdge()
        setContent {
            val themes = koinInject<ThemePreferenceStore>()
            val mode by themes.mode.collectAsState(initial = ThemeMode.SYSTEM)
            DiaryTheme(mode) {
                val pickers = remember { AppPickers(pickerGate, ::save) }
                CompositionLocalProvider(
                    LocalScreenCaptureAllowed provides captureAllowed,
                    LocalAppPickers provides pickers,
                ) {
                    ProvideSensitiveClipboard(clipboard) {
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

    /** Android lets the app read the clipboard only now: a clear that was due in the background is done (SPEC 9.1). */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) clipboard.onFocus()
    }
}
