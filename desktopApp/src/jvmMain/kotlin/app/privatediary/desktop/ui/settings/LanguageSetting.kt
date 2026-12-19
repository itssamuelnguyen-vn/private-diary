package app.privatediary.desktop.ui.settings

import app.privatediary.desktop.ui.LanguagePreferenceStore
import app.privatediary.desktop.ui.ScreenModel
import app.privatediary.desktop.ui.Strings
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The stored language ("vi"/"en"); [changed] once it differs from the one in use (restart needed); [failed] on I/O. */
data class LanguageUiState(
    val language: String = LanguagePreferenceStore.DEFAULT,
    val changed: Boolean = false,
    val failed: Boolean = false,
)

/**
 * Vietnamese or English for the desktop app (docs/design/android-ui.md, Ngôn ngữ D1): stored in `ui_language.json` at
 * once and used from the next start, since every string is read when the app starts. [store] is null in tests
 * that do not need it: the choice is then shown but not kept.
 */
class LanguageSetting(
    private val store: LanguagePreferenceStore?,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
) : ScreenModel(scope, io) {
    private val mutableState = MutableStateFlow(LanguageUiState(Strings.locale.language))
    val state: StateFlow<LanguageUiState> = mutableState.asStateFlow()

    /** Reads the stored choice when Settings opens. */
    fun load() {
        background({ store?.read() ?: Strings.locale.language }) { stored ->
            mutableState.value = LanguageUiState(stored, changed = stored != Strings.locale.language)
        }
    }

    fun select(tag: String) {
        mutableState.update { LanguageUiState(tag, changed = tag != Strings.locale.language) }
        val target = store ?: return
        background({
            try {
                target.write(tag)
                false
            } catch (expected: IOException) {
                true
            }
        }) { failed -> if (failed) mutableState.update { it.copy(failed = true) } }
    }
}
