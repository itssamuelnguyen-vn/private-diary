package app.privatediary.ui.tags

import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.components.EmptyState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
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
import app.privatediary.R
import app.privatediary.data.TagStore
import app.privatediary.data.db.TagEntity
import app.privatediary.security.SecureAlertDialog
import app.privatediary.shared.container.TagNames
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ActionFailed
import app.privatediary.ui.components.ContentTextField
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.launchUnlocked
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tag colours (ARGB); index 0 = default (NULL in the database). */
val TAG_COLORS: List<Int?> = listOf(
    null, 0xFFE57373.toInt(), 0xFFFFB74D.toInt(), 0xFFFFF176.toInt(), 0xFF81C784.toInt(),
    0xFF64B5F6.toInt(), 0xFF9575CD.toInt(), 0xFFA1887F.toInt(),
)

class TagsViewModel(private val store: TagStore, private val io: CoroutineDispatcher = Dispatchers.IO) : ViewModel() {
    var tags: List<TagEntity> by mutableStateOf(emptyList())
        private set

    /** The last thing asked for failed; nothing else changed. */
    var failed by mutableStateOf(false)
        private set

    init {
        reload()
    }

    private fun reload() {
        launchUnlocked({ failed = true }) {
            tags = withContext(io) { store.all() }
            failed = false
        }
    }

    /** [onResult] true when renamed, false when the name is taken. */
    fun rename(id: String, name: String, onResult: (Boolean) -> Unit) {
        launchUnlocked({ failed = true }) {
            val ok = withContext(io) { store.rename(id, name) }
            onResult(ok)
            reload()
        }
    }

    fun setColor(id: String, color: Int?) = act { store.setColor(id, color) }

    fun merge(fromId: String, intoId: String) = act { store.merge(fromId, intoId) }

    fun delete(id: String) = act { store.delete(id) }

    private fun act(block: suspend () -> Unit) {
        launchUnlocked({ failed = true }) {
            withContext(io) { block() }
            reload()
        }
    }
}


/** SPEC 4.10: rename, colour, merge two tags, delete a tag (the entries stay). */
@Composable
fun TagsScreen(vm: TagsViewModel, onBack: () -> Unit) {
    // Only the kind of dialog and the tag id are saved, so an open dialog survives a rotation (audit #23).
    var dialogKind by rememberSaveable { mutableStateOf<String?>(null) }
    var dialogTag by rememberSaveable { mutableStateOf<String?>(null) }
    val open = { kind: TagDialog, tag: TagEntity ->
        dialogKind = kind.name
        dialogTag = tag.id
    }
    val close = {
        dialogKind = null
        dialogTag = null
    }
    Screen(stringResource(R.string.tags_title), onBack = onBack) {
        if (vm.failed) ActionFailed()
        if (vm.tags.isEmpty()) EmptyState(DiaryIcons.Tag, stringResource(R.string.tags_empty))
        vm.tags.forEach { tag ->
            TagCard(tag, canMerge = vm.tags.size > 1, onColor = { vm.setColor(tag.id, it) }, open = open)
        }
    }
    val tag = vm.tags.firstOrNull { it.id == dialogTag }
    val kind = dialogKind?.let { TagDialog.valueOf(it) }
    if (tag != null && kind != null) TagDialogs(kind, tag, vm, close)
}

@Composable
private fun TagDialogs(kind: TagDialog, tag: TagEntity, vm: TagsViewModel, close: () -> Unit) {
    when (kind) {
        TagDialog.RENAME -> RenameDialog(tag, vm, close)
        TagDialog.MERGE -> MergeDialog(tag, vm.tags, onMerge = { vm.merge(tag.id, it) }, onClose = close)
        TagDialog.DELETE -> ConfirmDialog(
            stringResource(R.string.tags_delete_confirm, tag.name),
            confirmLabel = stringResource(R.string.tags_delete),
            onConfirm = { vm.delete(tag.id) },
            onClose = close,
        )
    }
}

/** One tag (docs/design/android-ui.md section 5.10): its name, the colour choices, the actions. */
@Composable
private fun TagCard(
    tag: TagEntity,
    canMerge: Boolean,
    onColor: (Int?) -> Unit,
    open: (TagDialog, TagEntity) -> Unit,
) {
    val c = Diary.colors
    Surface(
        color = c.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, c.border),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.TAG_ITEM_PREFIX + tag.id),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                tag.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            ColorRow(tag, onColor)
            Row(Modifier.padding(horizontal = 4.dp)) {
                TextButton(
                    onClick = { open(TagDialog.RENAME, tag) },
                    modifier = Modifier.testTag(UiTags.TAG_RENAME_PREFIX + tag.id),
                ) { Text(stringResource(R.string.tags_rename)) }
                TextButton(
                    onClick = { open(TagDialog.MERGE, tag) },
                    enabled = canMerge,
                    modifier = Modifier.testTag(UiTags.TAG_MERGE_PREFIX + tag.id),
                ) { Text(stringResource(R.string.tags_merge)) }
                TextButton(
                    onClick = { open(TagDialog.DELETE, tag) },
                    colors = ButtonDefaults.textButtonColors(contentColor = c.danger),
                    modifier = Modifier.testTag(UiTags.TAG_DELETE_PREFIX + tag.id),
                ) { Text(stringResource(R.string.tags_delete)) }
            }
        }
    }
}

private enum class TagDialog { RENAME, MERGE, DELETE }

/** Colour choices: 28 dp dots in 48 dp targets (SPEC 4.16), the chosen one ringed, ticked and named for TalkBack. */
@Composable
private fun ColorRow(tag: TagEntity, onColor: (Int?) -> Unit) {
    val names = stringArrayResource(R.array.tag_color_names)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) {
        TAG_COLORS.forEachIndexed { i, argb ->
            val selected = tag.color == argb
            Box(
                Modifier
                    .size(48.dp)
                    .selectable(selected = selected, role = Role.RadioButton) { onColor(argb) }
                    .semantics { contentDescription = names[i] }
                    .testTag(UiTags.TAG_COLOR_PREFIX + tag.id + "_" + i),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(argb?.let { Color(it) } ?: Diary.colors.border)
                        .border(2.dp, if (selected) Diary.colors.text else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(DiaryIcons.Check, contentDescription = null, tint = INK, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/** The tick on a colour dot: dark on every tag colour, the same in both themes. */
private val INK = Color(0xFF221E2B)

@Composable
private fun RenameDialog(tag: TagEntity, vm: TagsViewModel, onClose: () -> Unit) {
    val input = remember { TextFieldState().apply { setTextAndPlaceCursorAtEnd(tag.name) } }
    var taken by remember { mutableStateOf(false) }
    val tooLong = TagNames.tooLong(input.text.toString())
    SecureAlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) vm.rename(tag.id, name) { ok -> if (ok) onClose() else taken = true }
                },
                enabled = !tooLong,
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(stringResource(R.string.tags_rename)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.tags_rename)) },
        text = {
            Column {
                ContentTextField(input, UiTags.DIALOG_INPUT, Modifier.fillMaxWidth(), singleLine = true)
                if (tooLong) {
                    ErrorText(stringResource(R.string.tags_name_too_long, TagNames.MAX_CHARS), UiTags.DIALOG_ERROR)
                } else if (taken) {
                    ErrorText(stringResource(R.string.tags_name_taken), UiTags.DIALOG_ERROR)
                }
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

/** Asks before something that cannot be undone: the confirm button is red, Cancel is the safe default. */
@Composable
fun ConfirmDialog(message: String, confirmLabel: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm()
                    onClose()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = Diary.colors.danger),
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
        icon = { Icon(DiaryIcons.Delete, contentDescription = null, tint = Diary.colors.danger) },
        text = { Text(message) },
    )
}
