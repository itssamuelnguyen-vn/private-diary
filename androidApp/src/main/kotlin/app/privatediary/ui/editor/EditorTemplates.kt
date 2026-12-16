package app.privatediary.ui.editor

import android.database.SQLException
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import app.privatediary.data.TemplateStore
import app.privatediary.data.db.TemplateEntity
import app.privatediary.security.SessionLockedException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The templates a new entry can take (SPEC 4.4), part of [EditorViewModel] and gone with it. [list] stays empty for an
 * entry that already exists.
 */
class EditorTemplates(
    private val scope: CoroutineScope,
    private val store: TemplateStore?,
    private val io: CoroutineDispatcher,
) {
    var list: List<TemplateEntity> by mutableStateOf(emptyList())
        private set

    fun load() {
        if (store == null) return
        scope.launch {
            list = try {
                withContext(io) { store.all() }
            } catch (expected: SessionLockedException) {
                emptyList() // locked meanwhile: the editor is being removed
            } catch (expected: SQLException) {
                emptyList() // an extra: the entry can be written without it
            }
        }
    }

    /** Puts the text of [template] where the cursor is in [body], in place of a selection; one step to undo. */
    fun insert(template: TemplateEntity, body: TextFieldState) = body.edit {
        val start = selection.min
        replace(start, selection.max, template.body)
        selection = TextRange(start + template.body.length)
    }

    fun clear() {
        list = emptyList()
    }
}
