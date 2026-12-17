package app.privatediary.ui.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.domain.PickerGate
import app.privatediary.security.SecureDatePickerDialog
import app.privatediary.shared.container.TagNames
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ActionFailed
import app.privatediary.ui.components.ContentTextField
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.IconAction
import app.privatediary.ui.components.LocalAppPickers
import app.privatediary.ui.components.MarkdownView
import app.privatediary.ui.components.MenuEntry
import app.privatediary.ui.components.OverflowMenu
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.LocalDisplaySettings
import app.privatediary.ui.theme.PICKER_MAX_FONT_SCALE
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.max

private const val MAX_WIDTH_DP = 720

/**
 * Editor (SPEC 4.4, docs/design/android-ui.md section 5.5; templates come in phase 3d). Top bar: back (saves, then
 * leaves), the short date (opens the date picker), undo, redo, preview, ⋮ (focus mode, favourite). Borderless Lora
 * title and body; the photos of the entry under the tags; the format bar, ending with the photo button (system
 * Photo Picker, no gallery permission), is docked right above the keyboard (`imePadding`, SPEC 1.5). Back and the
 * back gesture save before leaving. Only booleans (focus, preview, date picker open) and the id of the photo being
 * removed are saveable state; never the text (SPEC 4.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: EditorViewModel, loader: PhotoLoader, onDone: () -> Unit) {
    var focus by rememberSaveable { mutableStateOf(false) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val pickPhotos = rememberPhotoPicker(vm.photos)
    var inserting by rememberSaveable { mutableStateOf(false) }
    val leave = rememberLeave(vm, onDone)

    if (focus && !vm.saveFailed) {
        FocusMode(vm, onExit = { focus = false })
        return
    }
    Scaffold(
        topBar = {
            EditorTopBar(
                vm,
                preview,
                onBack = leave,
                onDate = { picking = true },
                onPreview = { preview = !preview },
                onFocus = { focus = true },
                onTemplate = { inserting = true },
            )
        },
        bottomBar = {
            if (!preview && vm.loaded) {
                val canAdd = vm.photos.left > 0 && !vm.photos.adding && !vm.photos.picking
                val photo = PhotoTool(enabled = canAdd, onClick = pickPhotos)
                MarkdownToolbar(vm.body, Modifier.navigationBarsPadding().imePadding(), photo)
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = MAX_WIDTH_DP.dp).fillMaxSize().padding(horizontal = 8.dp)) {
                Text(
                    pluralStringResource(R.plurals.editor_words, vm.wordCount, vm.wordCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = Diary.colors.muted,
                    modifier = Modifier.padding(horizontal = 16.dp).testTag(UiTags.EDITOR_WORDS),
                )
                EditorProblems(vm)
                when {
                    vm.loadFailed -> Unit
                    !vm.loaded -> CircularProgressIndicator(Modifier.padding(24.dp))
                    preview -> MarkdownView(
                        vm.body.text.toString(),
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    else -> EditorFields(vm, loader, onRemovePhoto = { removing = it }, Modifier.weight(1f))
                }
            }
        }
    }
    if (picking) DatePick(vm.date, onPicked = { vm.changeDate(it) }, onClose = { picking = false })
    if (inserting) {
        TemplatePicker(vm.templates.list, { vm.templates.insert(it, vm.body) }, onClose = { inserting = false })
    }
    RemovePhoto(vm.photos, removing, onClose = { removing = null })
}

/** Back, by the arrow or the gesture: text that cannot be saved is never left behind without asking (SPEC 4.4). */
@Composable
private fun rememberLeave(vm: EditorViewModel, onDone: () -> Unit): () -> Unit {
    var asking by rememberSaveable { mutableStateOf(false) }
    val leave = { if (vm.saveFailed) asking = true else vm.saveAndLeave(onDone = onDone) }
    BackHandler(onBack = leave)
    if (asking) {
        LeaveUnsaved(onLeave = { vm.saveAndLeave(dropUnsaved = true, onDone = onDone) }, onStay = { asking = false })
    }
    return leave
}

/** Asks before removing the photo [id]; nothing while there is none, or once it is no longer in the entry. */
@Composable
private fun RemovePhoto(photos: EditorPhotos, id: String?, onClose: () -> Unit) {
    val index = photos.list.indexOfFirst { it.id == id }
    if (id == null || index < 0) return
    RemovePhotoDialog(
        number = index + 1,
        onConfirm = {
            photos.remove(id)
            onClose()
        },
        onDismiss = onClose,
    )
}

/**
 * The system Photo Picker (SPEC 4.4: no permission to read the gallery), for as many photos as the entry can still
 * take: several at once, or one when a single place is left. Opened through [PickerGate] (OPEN kind): the auto-lock
 * is never extended while it is open, and photos picked across a lock are dropped.
 */
@Composable
private fun rememberPhotoPicker(photos: EditorPhotos): () -> Unit {
    val gate = LocalAppPickers.current?.gate
    val onResult = { uris: List<Uri> ->
        photos.pickerClosed()
        // gate is null only in the JVM screen tests (no Activity-level pickers there).
        if (gate?.delivered() != false) photos.add(uris.map(Uri::toString))
    }
    val many = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(max(2, photos.left)),
    ) { onResult(it) }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        onResult(listOfNotNull(uri))
    }
    return {
        val left = photos.left
        if (left > 0 && photos.startPicking()) {
            gate?.expect(PickerGate.Kind.OPEN) {}
            val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            if (left > 1) many.launch(request) else one.launch(request)
        }
    }
}

/** What went wrong, above the text, which stays (SPEC 4.4). */
@Composable
private fun EditorProblems(vm: EditorViewModel) {
    if (vm.saveFailed) {
        SaveFailed(
            if (vm.fromBeforeLock) R.string.editor_unsaved_after_lock else R.string.editor_save_failed,
            vm::retrySave,
        )
    }
    if (vm.tagFailed) ActionFailed(R.string.editor_tag_failed)
    if (vm.loadFailed) ActionFailed(R.string.insights_failed)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorTopBar(
    vm: EditorViewModel,
    preview: Boolean,
    onBack: () -> Unit,
    onDate: () -> Unit,
    onPreview: () -> Unit,
    onFocus: () -> Unit,
    onTemplate: () -> Unit,
) {
    val dates = rememberDateLabels()
    TopAppBar(
        navigationIcon = {
            IconAction(DiaryIcons.Back, stringResource(R.string.editor_done), onBack, UiTags.EDITOR_BACK)
        },
        title = {
            TextButton(onClick = onDate, modifier = Modifier.testTag(UiTags.EDITOR_DATE)) {
                Icon(DiaryIcons.Calendar, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    dates.short(vm.date),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        },
        actions = {
            IconAction(
                DiaryIcons.Undo,
                stringResource(R.string.editor_undo),
                { vm.body.undoState.undo() },
                UiTags.EDITOR_UNDO,
                enabled = vm.body.undoState.canUndo,
            )
            IconAction(
                DiaryIcons.Redo,
                stringResource(R.string.editor_redo),
                { vm.body.undoState.redo() },
                UiTags.EDITOR_REDO,
                enabled = vm.body.undoState.canRedo,
            )
            IconAction(
                if (preview) DiaryIcons.Edit else DiaryIcons.Eye,
                stringResource(if (preview) R.string.editor_mode_edit else R.string.editor_mode_view),
                onPreview,
                UiTags.EDITOR_PREVIEW,
            )
            val template = stringResource(R.string.editor_insert_template)
            OverflowMenu(
                listOfNotNull(
                    MenuEntry(template, UiTags.EDITOR_INSERT_TEMPLATE, onClick = onTemplate)
                        .takeIf { vm.templates.list.isNotEmpty() && !preview },
                    MenuEntry(stringResource(R.string.editor_focus_on), UiTags.EDITOR_FOCUS, onClick = onFocus),
                    MenuEntry(
                        stringResource(if (vm.favorite) R.string.view_unfavorite else R.string.editor_favorite_on),
                        UiTags.EDITOR_FAVORITE,
                        onClick = vm::toggleFavorite,
                    ),
                ),
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Diary.colors.bg),
    )
}

@Composable
private fun EditorFields(
    vm: EditorViewModel,
    loader: PhotoLoader,
    onRemovePhoto: (String) -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (LocalDisplaySettings.current.moodEnabled) {
                MoodPicker(vm.mood, vm::changeMood, Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (vm.favorite) {
                Icon(
                    DiaryIcons.StarFilled,
                    contentDescription = stringResource(R.string.favorite),
                    tint = Diary.colors.gold,
                    modifier = Modifier.padding(end = 12.dp).size(22.dp),
                )
            }
        }
        ContentTextField(
            vm.title,
            UiTags.EDITOR_TITLE,
            Modifier.fillMaxWidth(),
            placeholder = stringResource(R.string.editor_title_hint),
            singleLine = true,
            textStyle = Diary.styles.entryTitle.copy(color = Diary.colors.text),
            imeAction = ImeAction.Next,
            plain = true,
        )
        TagEditor(vm)
        EditorPhotoStrip(vm.photos, loader, onRemovePhoto)
        ContentTextField(
            vm.body,
            UiTags.EDITOR_BODY,
            Modifier.fillMaxWidth(),
            placeholder = stringResource(R.string.editor_body_hint),
            textStyle = Diary.styles.body.copy(color = Diary.colors.text),
            plain = true,
        )
    }
}

/** Focus mode (SPEC 4.4): only the body, and a small button to leave it. */
@Composable
private fun FocusMode(vm: EditorViewModel, onExit: () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        ContentTextField(
            vm.body,
            UiTags.EDITOR_BODY,
            Modifier.widthIn(max = MAX_WIDTH_DP.dp).fillMaxSize().padding(horizontal = 8.dp, vertical = 16.dp),
            placeholder = stringResource(R.string.editor_body_hint),
            textStyle = Diary.styles.body.copy(color = Diary.colors.text),
            plain = true,
        )
        SmallFloatingActionButton(
            onClick = onExit,
            containerColor = Diary.colors.surface,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag(UiTags.EDITOR_FOCUS_EXIT),
        ) {
            Icon(DiaryIcons.Focus, contentDescription = stringResource(R.string.editor_focus_off))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagEditor(vm: EditorViewModel) {
    val input = remember { TextFieldState() }
    val typed = input.text.toString().trim()
    val tooLong = vm.allTags.refuse(typed)
    val add = { name: String ->
        vm.addTag(name)
        input.clearText()
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        vm.tags.forEach { tag ->
            val remove = stringResource(R.string.editor_tag_remove, tag.name)
            InputChip(
                selected = true,
                onClick = { vm.removeTag(tag) },
                label = { Text(tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = { Icon(DiaryIcons.Close, contentDescription = remove, modifier = Modifier.size(16.dp)) },
                colors = InputChipDefaults.inputChipColors(
                    selectedContainerColor = Diary.colors.accentSoft,
                    selectedLabelColor = Diary.colors.accentInk,
                    selectedTrailingIconColor = Diary.colors.accentInk,
                ),
                modifier = Modifier.widthIn(max = 220.dp).testTag(UiTags.EDITOR_TAG_PREFIX + tag.name),
            )
        }
    }
    ContentTextField(
        input,
        UiTags.EDITOR_TAG_INPUT,
        Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.editor_tag_hint),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Diary.colors.text),
        imeAction = ImeAction.Done,
        onKeyboardAction = { if (!tooLong) add(typed) },
        plain = true,
    )
    if (tooLong) {
        ErrorText(stringResource(R.string.tags_name_too_long, TagNames.MAX_CHARS), UiTags.EDITOR_TAG_ERROR)
    }
    if (typed.isNotEmpty()) {
        val attached = vm.tags.map { it.id }.toSet()
        val matches = vm.allTags.filter { it.id !in attached && it.name.contains(typed, ignoreCase = true) }
        Row(
            Modifier.padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            matches.forEach { tag -> SuggestionChip(onClick = { add(tag.name) }, label = { Text(tag.name) }) }
            if (!tooLong && matches.none { it.name.equals(typed, ignoreCase = true) }) {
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
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { ms ->
                        onPicked(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    onClose()
                },
                modifier = Modifier.testTag(UiTags.DATE_PICKER_CONFIRM),
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        // UI review 2026-12-15: at the largest font sizes Material's picker cut its big headline date and pushed the
        // next-month arrow off the dialog. Above [PICKER_MAX_FONT_SCALE] the headline is dropped and the picker's
        // text stops growing (the day grid stays legible); the chosen day is still announced by TalkBack.
        val density = LocalDensity.current
        val large = density.fontScale > PICKER_MAX_FONT_SCALE
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(PICKER_MAX_FONT_SCALE)),
        ) {
            val tag = Modifier.testTag(UiTags.DATE_PICKER)
            if (large) DatePicker(state, tag, headline = null, showModeToggle = false) else DatePicker(state, tag)
        }
    }
}
