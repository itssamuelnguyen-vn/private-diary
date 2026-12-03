package app.privatediary.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.security.SecureDatePickerDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ContentTextField
import com.mikepenz.markdown.m3.Markdown
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val MAX_WIDTH_DP = 720
private val MOODS = listOf(1 to "😞", 2 to "🙁", 3 to "😐", 4 to "🙂", 5 to "😄")

/** Moods shown in the editor, the timeline and the entry view (SPEC 4.4: 1..5, none). */
fun moodEmoji(mood: Int?): String = MOODS.firstOrNull { it.first == mood }?.second.orEmpty()

/**
 * Editor (SPEC 4.4; photos and templates come in phase 3). Edge-to-edge with `imePadding` so the keyboard never
 * covers the line being typed (SPEC 1.5). Back and the back gesture save before leaving.
 */
@Composable
fun EditorScreen(vm: EditorViewModel, onDone: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    val leave = { vm.saveAndLeave(onDone) }
    BackHandler(onBack = leave)

    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = MAX_WIDTH_DP.dp).fillMaxWidth()) {
            EditorTopBar(
                vm,
                focus,
                preview,
                onBack = leave,
                onFocus = { focus = !focus },
                onPreview = { preview = !preview },
            )
            if (!vm.loaded) {
                CircularProgressIndicator()
                return@Column
            }
            if (!focus) {
                ContentTextField(
                    vm.title,
                    UiTags.EDITOR_TITLE,
                    Modifier.fillMaxWidth(),
                    placeholder = stringResource(R.string.editor_title_hint),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleLarge,
                    imeAction = ImeAction.Next,
                )
                EditorDetails(vm)
                if (!preview) MarkdownToolbar(vm.body)
            }
            if (preview) {
                MarkdownPreview(vm.body.text.toString(), Modifier.weight(1f).fillMaxWidth())
            } else {
                ContentTextField(
                    vm.body,
                    UiTags.EDITOR_BODY,
                    Modifier.weight(1f).fillMaxWidth(),
                    placeholder = stringResource(R.string.editor_body_hint),
                )
            }
        }
    }
}

@Composable
private fun EditorTopBar(
    vm: EditorViewModel,
    focus: Boolean,
    preview: Boolean,
    onBack: () -> Unit,
    onFocus: () -> Unit,
    onPreview: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack, modifier = Modifier.testTag(UiTags.EDITOR_BACK)) {
            Text(stringResource(R.string.editor_done))
        }
        TextButton(
            onClick = { vm.body.undoState.undo() },
            enabled = vm.body.undoState.canUndo,
            modifier = Modifier.testTag(UiTags.EDITOR_UNDO),
        ) { Text(stringResource(R.string.editor_undo)) }
        TextButton(
            onClick = { vm.body.undoState.redo() },
            enabled = vm.body.undoState.canRedo,
            modifier = Modifier.testTag(UiTags.EDITOR_REDO),
        ) { Text(stringResource(R.string.editor_redo)) }
        TextButton(onClick = onPreview, modifier = Modifier.testTag(UiTags.EDITOR_PREVIEW)) {
            Text(stringResource(if (preview) R.string.editor_mode_edit else R.string.editor_mode_view))
        }
        TextButton(onClick = onFocus, modifier = Modifier.testTag(UiTags.EDITOR_FOCUS)) {
            Text(stringResource(if (focus) R.string.editor_focus_off else R.string.editor_focus_on))
        }
        Text(
            pluralStringResource(R.plurals.editor_words, vm.wordCount, vm.wordCount),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag(UiTags.EDITOR_WORDS),
        )
    }
}

@Composable
private fun EditorDetails(vm: EditorViewModel) {
    var picking by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { picking = true }, modifier = Modifier.testTag(UiTags.EDITOR_DATE)) {
                Text(vm.date.toString())
            }
            FilterChip(
                selected = vm.favorite,
                onClick = vm::toggleFavorite,
                label = { Text(stringResource(R.string.favorite)) },
                modifier = Modifier.testTag(UiTags.EDITOR_FAVORITE),
            )
        }
        MoodRow(vm.mood, vm::changeMood)
        TagEditor(vm)
    }
    if (picking) DatePick(vm.date, onPicked = { vm.changeDate(it) }, onClose = { picking = false })
}

@Composable
private fun MoodRow(mood: Int?, onMood: (Int?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        MOODS.forEach { (value, emoji) ->
            FilterChip(
                selected = mood == value,
                onClick = { onMood(if (mood == value) null else value) },
                label = { Text(emoji) },
                modifier = Modifier.testTag(UiTags.EDITOR_MOOD_PREFIX + value),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagEditor(vm: EditorViewModel) {
    val input = remember { TextFieldState() }
    val typed = input.text.toString().trim()
    val add = { name: String ->
        vm.addTag(name)
        input.clearText()
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        vm.tags.forEach { tag ->
            InputChip(
                selected = true,
                onClick = { vm.removeTag(tag) },
                label = { Text(tag.name + " ×") },
                modifier = Modifier.testTag(UiTags.EDITOR_TAG_PREFIX + tag.name),
            )
        }
    }
    ContentTextField(
        input,
        UiTags.EDITOR_TAG_INPUT,
        Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.editor_tag_hint),
        singleLine = true,
        imeAction = ImeAction.Done,
        onKeyboardAction = { add(typed) },
    )
    if (typed.isNotEmpty()) {
        val attached = vm.tags.map { it.id }.toSet()
        val matches = vm.allTags.filter { it.id !in attached && it.name.contains(typed, ignoreCase = true) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            matches.forEach { tag -> SuggestionChip(onClick = { add(tag.name) }, label = { Text(tag.name) }) }
            if (matches.none { it.name.equals(typed, ignoreCase = true) }) {
                SuggestionChip(
                    onClick = { add(typed) },
                    label = { Text(stringResource(R.string.editor_tag_new, typed)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePick(current: LocalDate, onPicked: (LocalDate) -> Unit, onClose: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    SecureDatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { ms ->
                    onPicked(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onClose()
            }) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
    ) { DatePicker(state) }
}

/** Rendered Markdown (SPEC 4.5): Compose only, no WebView; links are shown but never opened (no network). */
@Composable
fun MarkdownPreview(text: String, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalUriHandler provides NoLinks) {
        Column(modifier.verticalScroll(rememberScrollState())) { Markdown(content = text) }
    }
}

private object NoLinks : UriHandler {
    override fun openUri(uri: String) = Unit
}
