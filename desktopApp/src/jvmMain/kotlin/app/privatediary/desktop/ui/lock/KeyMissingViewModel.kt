package app.privatediary.desktop.ui.lock

import app.privatediary.desktop.security.DesktopVault
import app.privatediary.desktop.ui.ScreenModel
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Key not found" (SPEC 6.5 table, like 4.1): an outbox without any keyfile can never be opened. It is deleted only
 * after the user types `XOÁ` or `XÓA` (any case; NFC first, since Telex may type combining marks), then setup runs.
 */
class KeyMissingViewModel(
    private val vault: DesktopVault,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
    private val onDeleted: () -> Unit,
) : ScreenModel(scope, io) {
    private val mutableFailed = MutableStateFlow(false)

    /** True when the delete failed (disk error); the outbox is then still there. */
    val failed: StateFlow<Boolean> = mutableFailed.asStateFlow()

    fun delete(confirmation: String) {
        if (!isConfirmation(confirmation)) return
        background({
            try {
                vault.deleteOrphanedOutbox()
                true
            } catch (expected: IOException) {
                false
            }
        }) { ok -> if (ok) onDeleted() else mutableFailed.value = true }
    }

    companion object {
        private val WORDS = setOf("XOÁ", "XÓA")

        fun isConfirmation(text: String): Boolean =
            Normalizer.normalize(text.trim(), Normalizer.Form.NFC).uppercase(Locale.ROOT) in WORDS
    }
}
