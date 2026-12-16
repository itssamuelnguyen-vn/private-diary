package app.privatediary.desktop.ui.main

import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.DraftAttachment
import app.privatediary.desktop.outbox.DraftContent
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.wordCount
import app.privatediary.shared.transfer.PackageLimits
import java.time.LocalDate

/** Whether what is on screen is in the outbox yet. */
enum class SaveStatus { SAVED, UNSAVED, FAILED }

/**
 * The draft being edited (SPEC 5.2, the fields of 4.4). [itemId] is null for a new draft until its first save.
 * Held in RAM only, never in saved state (SPEC 4.4); dropped when the app locks. toString holds no content.
 */
data class EditorState(
    val itemId: String?,
    val draftState: DraftState,
    val title: String,
    val body: TextFieldValue,
    val entryDate: LocalDate,
    val tzOffsetMin: Int,
    val mood: Int?,
    val favorite: Boolean,
    val tags: List<String>,
    val attachments: List<DraftAttachment> = emptyList(),
    val preview: Boolean = false,
    val saveStatus: SaveStatus = SaveStatus.SAVED,
    /**
     * Which opening of the editor this is (each [EditorViewModel.open] and [EditorViewModel.startNew] counts one, the
     * first save of a new draft does not): the writing area starts fresh for each, scrolled to the top.
     */
    val opening: Int = 0,
    /** A tag was just refused: the draft has [TAGS_PER_DRAFT] already (SPEC 5.4). Not content. */
    val tagRefused: Boolean = false,
    /** Only in text a lock could not save: what the outbox held of the draft then (SPEC 5.2, "Bản khôi phục"). */
    val base: DraftContent? = null,
) {
    val wordCount: Int get() = wordCount(title) + wordCount(body.text)

    fun content(): DraftContent = DraftContent(
        entryDate = entryDate.toString(),
        tzOffsetMin = tzOffsetMin,
        title = title,
        body = body.text,
        mood = mood,
        isFavorite = favorite,
        tags = tags,
    )

    override fun toString(): String = "EditorState(itemId=$itemId, state=$draftState)"
}

/** One user edit of the draft (keeps the editor's API small and testable). */
sealed interface EditorChange {
    class Title(val text: String) : EditorChange

    class Body(val value: TextFieldValue) : EditorChange

    class Date(val date: LocalDate) : EditorChange

    class Mood(val mood: Int?) : EditorChange

    data object ToggleFavorite : EditorChange

    class AddTag(val name: String) : EditorChange

    class RemoveTag(val name: String) : EditorChange

    /** Ctrl+B. */
    data object Bold : EditorChange

    /** Ctrl+I. */
    data object Italic : EditorChange

    /** Format bar (docs/design/desktop-ui.md section 5): a prefix on every selected line, off if all have it. */
    enum class Line(val prefix: String) : EditorChange {
        HEADING("## "),
        BULLETS("- "),
        TASKS("- [ ] "),
        QUOTE("> "),
    }

    /** Edit / preview (rendered Markdown). Not a content change. */
    data object TogglePreview : EditorChange
}

/** Applies [change] to [state]; content changes mark it unsaved. */
fun EditorState.apply(change: EditorChange): EditorState = when (change) {
    is EditorChange.Title -> copy(title = change.text).dirty()
    is EditorChange.Body -> copy(body = change.value).let { if (it.body.text != body.text) it.dirty() else it }
    is EditorChange.Date -> copy(entryDate = change.date).dirty()
    is EditorChange.Mood -> copy(mood = change.mood?.takeIf { it in MOOD_RANGE }).dirty()
    EditorChange.ToggleFavorite -> copy(favorite = !favorite).dirty()
    is EditorChange.AddTag -> addTag(change.name)
    is EditorChange.RemoveTag -> copy(tags = tags - change.name, tagRefused = false).dirty()
    EditorChange.Bold -> format("**")
    EditorChange.Italic -> format("*")
    is EditorChange.Line -> linePrefix(change.prefix)
    EditorChange.TogglePreview -> copy(preview = !preview)
}

/** What the phone accepts in one entry (SPEC 5.4): the package format's own limit. */
const val TAGS_PER_DRAFT: Int = PackageLimits.TAGS_PER_ITEM

/** Mood 1..5 (SPEC 3.2); null = none. */
val MOOD_RANGE: IntRange = 1..5

private fun EditorState.dirty() = copy(saveStatus = SaveStatus.UNSAVED)

private fun List<String>.hasTag(tag: String) = any { it.equals(tag, ignoreCase = true) }

/** Of the tags [typed] (separated by commas), those that find no room beside [tags]: they stay in the field. */
internal fun tagsWithoutRoom(tags: List<String>, typed: String): String {
    val held = tags.toMutableList()
    val left = mutableListOf<String>()
    for (tag in typed.split(',').map(String::trim)) {
        when {
            tag.isEmpty() || held.hasTag(tag) || left.hasTag(tag) -> Unit
            held.size >= TAGS_PER_DRAFT -> left += tag
            else -> held += tag
        }
    }
    return left.joinToString(", ")
}

private fun EditorState.addTag(name: String): EditorState {
    val tag = name.trim()
    return when {
        tag.isEmpty() || tags.hasTag(tag) -> this
        tags.size >= TAGS_PER_DRAFT -> copy(tagRefused = true)
        else -> copy(tags = tags + tag).dirty()
    }
}

private fun EditorState.linePrefix(prefix: String): EditorState {
    if (preview) return this
    val edit = MarkdownFormat.linePrefix(body.text, body.selection, prefix)
    return copy(body = TextFieldValue(edit.text, edit.selection)).dirty()
}

private fun EditorState.format(marker: String): EditorState {
    if (preview) return this
    val edit = MarkdownFormat.wrap(body.text, body.selection, marker)
    return copy(body = TextFieldValue(edit.text, edit.selection)).dirty()
}
