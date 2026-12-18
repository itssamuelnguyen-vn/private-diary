package app.privatediary.desktop.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.ErrorLine
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme

/** Widest the writing column gets (docs/design/desktop-ui.md section 5). */
private val WRITING_WIDTH = 720.dp

/**
 * The writing area (SPEC 5.2, the fields of 4.4; docs/design/desktop-ui.md section 5): the top bar, then a centred
 * column of at most 720 dp with mood, title (Lora 36), body (Lora 18 / 1.75, Markdown, or its preview in the same
 * type), images and tags, and the floating format bar. Focus mode (SPEC 5.2) keeps only the title and the body.
 */
@Composable
fun EditorPane(
    state: EditorState,
    thumbnails: Map<String, ImageBitmap>,
    focusMode: Boolean,
    actions: EditorActions,
    noticeRoom: Dp = 0.dp,
) {
    // Each opened draft (and each new one) starts fresh: scrolled to the top, nothing kept from the one before.
    key(state.opening) { EditorPaneContent(state, thumbnails, focusMode, actions, noticeRoom) }
}

@Composable
private fun EditorPaneContent(
    state: EditorState,
    thumbnails: Map<String, ImageBitmap>,
    focusMode: Boolean,
    actions: EditorActions,
    noticeRoom: Dp,
) {
    val titleFocus = remember { FocusRequester() }
    val bodyFocus = remember { FocusRequester() }
    // Focus mode (F11) is for writing: the text keeps or gets the keyboard focus.
    LaunchedEffect(focusMode, state.preview) {
        if (focusMode && !state.preview) bodyFocus.requestFocus()
    }
    // A new draft (Ctrl+N, "Bài mới"): what the user types next is its title.
    LaunchedEffect(Unit) {
        if (state.itemId == null) titleFocus.requestFocus()
    }
    Column(Modifier.fillMaxSize().testTag(UiTags.EDITOR)) {
        if (!focusMode) EditorTopBar(state, actions)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = noticeRoom)
                    .verticalScroll(rememberScrollState())
                    .testTag(UiTags.EDITOR_SCROLL),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .widthIn(max = WRITING_WIDTH)
                        .fillMaxWidth()
                        .padding(start = 32.dp, end = 32.dp, top = 40.dp, bottom = BOTTOM_ROOM),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (!focusMode) MoodPicker(state.mood, { actions.onChange(EditorChange.Mood(it)) })
                    TitleField(state.title, titleFocus) { actions.onChange(EditorChange.Title(it)) }
                    if (state.preview) {
                        MarkdownPreview(state.body.text, Modifier.fillMaxWidth())
                    } else {
                        BodyField(state, bodyFocus, actions)
                    }
                    // The top bar, which says it otherwise, is hidden.
                    if (focusMode && state.saveStatus == SaveStatus.FAILED) {
                        ErrorLine(S.SAVE_FAILED.text, UiTags.SAVE_STATUS)
                    }
                    if (!focusMode) {
                        AttachmentGrid(state.attachments, thumbnails, actions.onRemoveImage, actions.onAddImages)
                        TagEditor(
                            state.tags,
                            refused = state.tagRefused,
                            onAdd = { actions.onChange(EditorChange.AddTag(it)) },
                            onRemove = { actions.onChange(EditorChange.RemoveTag(it)) },
                        )
                    }
                }
            }
            if (!focusMode && !state.preview) {
                FormatToolbar(
                    onChange = actions.onChange,
                    onAddImages = actions.onAddImages,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun TitleField(title: String, focus: FocusRequester, onTitle: (String) -> Unit) {
    val c = AppTheme.colors
    BasicTextField(
        value = title,
        onValueChange = onTitle,
        singleLine = true,
        textStyle = AppTheme.type.entryTitle.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(UiTags.TITLE),
        decorationBox = { inner ->
            Box {
                if (title.isEmpty()) Text(S.TITLE.text, style = AppTheme.type.entryTitle, color = c.muted)
                inner()
            }
        },
    )
}

@Composable
private fun BodyField(state: EditorState, focus: FocusRequester, actions: EditorActions) {
    val c = AppTheme.colors
    BasicTextField(
        value = state.body,
        onValueChange = { actions.onChange(EditorChange.Body(it)) },
        textStyle = AppTheme.type.entryBody.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        modifier = Modifier.fillMaxWidth().heightIn(min = BODY_MIN_HEIGHT).focusRequester(focus).testTag(UiTags.BODY)
            .moveFocusOnTab(),
        decorationBox = { inner ->
            Box {
                if (state.body.text.isEmpty()) Text(S.BODY.text, style = AppTheme.type.entryBody, color = c.muted)
                inner()
            }
        },
    )
}

/** The message for an image that could not be added. */
internal fun problemText(problem: AttachmentProblem): String = when (problem) {
    AttachmentProblem.NOT_AN_IMAGE -> S.IMAGE_NOT_READABLE
    AttachmentProblem.TOO_LARGE -> S.IMAGE_TOO_LARGE
    AttachmentProblem.TOO_MANY -> S.IMAGE_TOO_MANY
    AttachmentProblem.READ_FAILED -> S.IMAGE_READ_FAILED
    AttachmentProblem.SAVE_FAILED -> S.SAVE_FAILED
    AttachmentProblem.PICKER_FAILED -> S.IMAGE_PICKER_FAILED
}.text

/** Room under the text so the floating format bar never covers it. */
private val BOTTOM_ROOM = 120.dp

/** Distance of the notices from the bottom of the writing area: above the format bar when it shows. */
internal val NOTICE_ABOVE_TOOLBAR = 82.dp
internal val NOTICE_BOTTOM = 24.dp
private val BODY_MIN_HEIGHT = 240.dp

/**
 * 7d-D K9 (accessibility): Tab and Shift+Tab leave the writing field for the next or previous control instead of typing
 * a tab character, so the whole screen works from the keyboard. Markdown needs no tab; Ctrl+Tab is not taken.
 */
@Composable
private fun Modifier.moveFocusOnTab(): Modifier {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        val tab = event.key == androidx.compose.ui.input.key.Key.Tab && !event.isCtrlPressed && !event.isAltPressed
        if (tab && event.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
            focusManager.moveFocus(
                if (event.isShiftPressed) androidx.compose.ui.focus.FocusDirection.Previous
                else androidx.compose.ui.focus.FocusDirection.Next,
            )
        }
        tab
    }
}
