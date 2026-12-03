package app.privatediary.ui.tags

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.R
import app.privatediary.data.TagStore
import app.privatediary.data.db.TagEntity
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ContentTextField
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.Screen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tag colours (ARGB); index 0 = default (NULL in the database). */
val TAG_COLORS: List<Int?> = listOf(
    null, 0xFFE57373.toInt(), 0xFFFFB74D.toInt(), 0xFFFFF176.toInt(), 0xFF81C784.toInt(),
    0xFF64B5F6.toInt(), 0xFF9575CD.toInt(), 0xFFA1887F.toInt(),
)

class TagsViewModel(private val store: TagStore, private val io: CoroutineDispatcher = Dispatchers.IO) : ViewModel() {
    var tags: List<TagEntity> by mutableStateOf(emptyList())
        private set

    init {
        reload()
    }

    private fun reload() {
        viewModelScope.launch { tags = withContext(io) { store.all() } }
    }

    /** [onResult] true when renamed, false when the name is taken. */
    fun rename(id: String, name: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(io) { store.rename(id, name) }
            onResult(ok)
            reload()
        }
    }

    fun setColor(id: String, color: Int?) = act { store.setColor(id, color) }

    fun merge(fromId: String, intoId: String) = act { store.merge(fromId, intoId) }

    fun delete(id: String) = act { store.delete(id) }

    private fun act(block: suspend () -> Unit) {
        viewModelScope.launch {
            withContext(io) { block() }
            reload()
        }
    }
}

private sealed interface TagDialog {
    data class Rename(val tag: TagEntity) : TagDialog

    data class Merge(val tag: TagEntity) : TagDialog

    data class Delete(val tag: TagEntity) : TagDialog
}

/** SPEC 4.10: rename, colour, merge two tags, delete a tag (the entries stay). */
@Composable
fun TagsScreen(vm: TagsViewModel, onBack: () -> Unit) {
    var dialog by remember { mutableStateOf<TagDialog?>(null) }
    Screen(stringResource(R.string.tags_title)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
        if (vm.tags.isEmpty()) Text(stringResource(R.string.tags_empty))
        vm.tags.forEach { tag ->
            Column(Modifier.fillMaxWidth().testTag(UiTags.TAG_ITEM_PREFIX + tag.id)) {
                Text(tag.name, style = MaterialTheme.typography.titleMedium)
                ColorRow(tag) { vm.setColor(tag.id, it) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { dialog = TagDialog.Rename(tag) },
                        modifier = Modifier.testTag(UiTags.TAG_RENAME_PREFIX + tag.id),
                    ) { Text(stringResource(R.string.tags_rename)) }
                    TextButton(
                        onClick = { dialog = TagDialog.Merge(tag) },
                        enabled = vm.tags.size > 1,
                        modifier = Modifier.testTag(UiTags.TAG_MERGE_PREFIX + tag.id),
                    ) { Text(stringResource(R.string.tags_merge)) }
                    TextButton(
                        onClick = { dialog = TagDialog.Delete(tag) },
                        modifier = Modifier.testTag(UiTags.TAG_DELETE_PREFIX + tag.id),
                    ) { Text(stringResource(R.string.tags_delete)) }
                }
            }
        }
    }
    when (val d = dialog) {
        is TagDialog.Rename -> RenameDialog(d.tag, vm) { dialog = null }
        is TagDialog.Merge -> MergeDialog(d.tag, vm.tags, onMerge = { vm.merge(d.tag.id, it) }) { dialog = null }
        is TagDialog.Delete -> ConfirmDialog(stringResource(R.string.tags_delete_confirm, d.tag.name), onConfirm = {
            vm.delete(d.tag.id)
        }) { dialog = null }
        null -> Unit
    }
}

@Composable
private fun ColorRow(tag: TagEntity, onColor: (Int?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        TAG_COLORS.forEachIndexed { i, argb ->
            val selected = tag.color == argb
            Box(
                Modifier
                    .size(if (selected) 28.dp else 22.dp)
                    .clip(CircleShape)
                    .background(argb?.let { Color(it) } ?: MaterialTheme.colorScheme.outlineVariant)
                    .clickable { onColor(argb) }
                    .testTag(UiTags.TAG_COLOR_PREFIX + tag.id + "_" + i),
            )
        }
    }
}

@Composable
private fun RenameDialog(tag: TagEntity, vm: TagsViewModel, onClose: () -> Unit) {
    val input = remember { TextFieldState().apply { setTextAndPlaceCursorAtEnd(tag.name) } }
    var taken by remember { mutableStateOf(false) }
    SecureAlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) vm.rename(tag.id, name) { ok -> if (ok) onClose() else taken = true }
                },
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(stringResource(R.string.tags_rename)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.tags_rename)) },
        text = {
            Column {
                ContentTextField(input, UiTags.DIALOG_INPUT, Modifier.fillMaxWidth(), singleLine = true)
                if (taken) ErrorText(stringResource(R.string.tags_name_taken), UiTags.DIALOG_ERROR)
            }
        },
    )
}

@Composable
private fun MergeDialog(tag: TagEntity, all: List<TagEntity>, onMerge: (String) -> Unit, onClose: () -> Unit) {
    var target by remember { mutableStateOf<String?>(null) }
    SecureAlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    target?.let(onMerge)
                    onClose()
                },
                enabled = target != null,
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(stringResource(R.string.tags_merge)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.tags_merge_into, tag.name)) },
        text = {
            Column {
                all.filter { it.id != tag.id }.forEach { other ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { target = other.id }
                            .testTag(UiTags.TAG_MERGE_TARGET_PREFIX + other.id),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = target == other.id, onClick = { target = other.id })
                        Text(other.name)
                    }
                }
            }
        },
    )
}

@Composable
fun ConfirmDialog(message: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm()
                    onClose()
                },
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
        text = { Text(message) },
    )
}
