package app.privatediary.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureDatePickerDialog
import app.privatediary.desktop.ui.UiTags
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset


/**
 * Right column of the main screen (SPEC 5.2, the fields of 4.4): title, Markdown body or its preview, date, mood,
 * tags, favourite, images, word count, save state and Draft/Ready. In focus mode only title and body remain.
 */
@Composable
fun EditorPane(
    state: EditorState,
    thumbnails: Map<String, ImageBitmap>,
    attachmentProblem: AttachmentProblem?,
    focusMode: Boolean,
    actions: EditorActions,
) {
    val bodyFocus = remember { FocusRequester() }
    // Focus mode (F11) is for writing: the text keeps or gets the keyboard focus.
    LaunchedEffect(focusMode, state.preview) {
        if (focusMode && !state.preview) bodyFocus.requestFocus()
    }
    Column(
        Modifier.fillMaxSize().padding(12.dp).testTag(UiTags.EDITOR),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!focusMode) EditorToolbar(state, actions)
        OutlinedTextField(
            value = state.title,
            onValueChange = { actions.onChange(EditorChange.Title(it)) },
            label = { Text(S.TITLE.text) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.TITLE),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.preview) {
                MarkdownPreview(state.body.text, Modifier.fillMaxSize())
            } else {
                OutlinedTextField(
                    value = state.body,
                    onValueChange = { actions.onChange(EditorChange.Body(it)) },
                    label = { Text(S.BODY.text) },
                    modifier = Modifier.fillMaxSize().focusRequester(bodyFocus).testTag(UiTags.BODY),
                )
            }
        }
        if (!focusMode) {
            MoodRow(state.mood) { actions.onChange(EditorChange.Mood(it)) }
            TagRow(state.tags, actions)
            AttachmentRow(state, thumbnails, attachmentProblem, actions)
        }
    }
}

@Composable
private fun EditorToolbar(state: EditorState, actions: EditorActions) {
    var picking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = state.draftState == DraftState.READY,
            onClick = actions.onToggleReady,
            label = { Text(if (state.draftState == DraftState.READY) S.STATE_READY.text else S.STATE_DRAFT.text) },
            modifier = Modifier.testTag(UiTags.READY_TOGGLE),
        )
        AssistChip(
            onClick = { picking = true },
            label = { Text(state.entryDate.toString()) },
            modifier = Modifier.testTag(UiTags.DATE),
        )
        FilterChip(
            selected = state.favorite,
            onClick = { actions.onChange(EditorChange.ToggleFavorite) },
            label = { Text(S.FAVORITE.text) },
            modifier = Modifier.testTag(UiTags.FAVORITE),
        )
        FilterChip(
            selected = state.preview,
            onClick = { actions.onChange(EditorChange.TogglePreview) },
            label = { Text(S.PREVIEW.text) },
            modifier = Modifier.testTag(UiTags.PREVIEW_TOGGLE),
        )
        Text(S.WORD_COUNT.format(state.wordCount), modifier = Modifier.testTag(UiTags.WORD_COUNT))
        val saved = when (state.saveStatus) {
            SaveStatus.SAVED -> S.SAVED.text
            SaveStatus.UNSAVED -> S.UNSAVED.text
            SaveStatus.FAILED -> S.SAVE_FAILED.text
        }
        Text(saved, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(UiTags.SAVE_STATUS))
        TextButton(onClick = actions.onDiscard, modifier = Modifier.testTag(UiTags.DISCARD)) { Text(S.DISCARD.text) }
    }
    if (picking) DatePickerFor(state.entryDate, { actions.onChange(EditorChange.Date(it)) }) { picking = false }
}

@OptIn(ExperimentalMaterial3Api::class) // DatePicker state is still experimental in Material 3.
@Composable
private fun DatePickerFor(current: LocalDate, onPick: (LocalDate) -> Unit, onClose: () -> Unit) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = current.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
    )
    SecureDatePickerDialog(
        state = pickerState,
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onClose()
            }) { Text(S.OK.text) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(S.CANCEL.text) } },
    )
}

@Composable
private fun MoodRow(mood: Int?, onMood: (Int?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(S.MOOD.text)
        for (value in MOOD_RANGE) {
            FilterChip(
                selected = mood == value,
                onClick = { onMood(if (mood == value) null else value) },
                label = { Text(value.toString()) },
                modifier = Modifier.testTag(UiTags.mood(value)),
            )
        }
    }
}

@Composable
private fun TagRow(tags: List<String>, actions: EditorActions) {
    var typed by remember { mutableStateOf("") }
    val add = {
        typed.split(',').forEach { actions.onChange(EditorChange.AddTag(it)) }
        typed = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(tags, key = { it }) { tag ->
                InputChip(
                    selected = false,
                    onClick = { actions.onChange(EditorChange.RemoveTag(tag)) },
                    label = { Text("$tag ×") },
                    modifier = Modifier.testTag(UiTags.tag(tag)),
                )
            }
        }
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text(S.ADD_TAG.text) },
            singleLine = true,
            modifier = Modifier.testTag(UiTags.TAG_INPUT).onPreviewKeyEvent {
                val enter = it.type == KeyEventType.KeyDown && it.key == Key.Enter
                if (enter) add()
                enter
            },
        )
    }
}

@Composable
private fun AttachmentRow(
    state: EditorState,
    thumbnails: Map<String, ImageBitmap>,
    problem: AttachmentProblem?,
    actions: EditorActions,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = actions.onAddImages, modifier = Modifier.testTag(UiTags.ADD_IMAGES)) {
            Text(S.ADD_IMAGES.text)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.attachments, key = { it.id }) { att ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val bitmap = thumbnails[att.id]
                    if (bitmap != null) {
                        Image(bitmap, contentDescription = null, modifier = Modifier.size(THUMB_DP))
                    } else {
                        Box(Modifier.size(THUMB_DP))
                    }
                    TextButton(
                        onClick = { actions.onRemoveImage(att.id) },
                        modifier = Modifier.testTag(UiTags.removeImage(att.id)),
                    ) { Text(S.REMOVE.text) }
                }
            }
        }
    }
    Text(S.DROP_IMAGES_HINT.text, style = MaterialTheme.typography.bodySmall)
    if (problem != null) {
        val text = when (problem) {
            AttachmentProblem.NOT_AN_IMAGE -> S.IMAGE_NOT_READABLE
            AttachmentProblem.TOO_LARGE -> S.IMAGE_TOO_LARGE
            AttachmentProblem.TOO_MANY -> S.IMAGE_TOO_MANY
            AttachmentProblem.READ_FAILED -> S.IMAGE_READ_FAILED
            AttachmentProblem.SAVE_FAILED -> S.SAVE_FAILED
            AttachmentProblem.PICKER_FAILED -> S.IMAGE_PICKER_FAILED
        }
        ErrorLine(text.text, UiTags.IMAGE_PROBLEM)
    }
}

private val THUMB_DP = 80.dp
