package app.privatediary.desktop.ui.main

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.privatediary.desktop.outbox.DraftState
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** SPEC 5.2: edits of the draft, Ctrl+B/I on the selection, word count, what counts as unsaved. */
class EditorStateTest {
    private val base = EditorState(
        itemId = null, draftState = DraftState.DRAFT, title = "", body = TextFieldValue(""),
        entryDate = LocalDate.of(2026, 12, 4), tzOffsetMin = 420, mood = null, favorite = false, tags = emptyList(),
    )

    @Test
    fun `Ctrl+B wraps the selection in double stars and keeps it selected`() {
        val s = base.copy(body = TextFieldValue("một hai ba", TextRange(4, 7))).apply(EditorChange.Bold)
        assertEquals("một **hai** ba", s.body.text)
        assertEquals(TextRange(6, 9), s.body.selection)
        assertEquals(SaveStatus.UNSAVED, s.saveStatus)
    }

    @Test
    fun `Ctrl+I on wrapped text unwraps it`() {
        val s = base.copy(body = TextFieldValue("a *b* c", TextRange(3, 4))).apply(EditorChange.Italic)
        assertEquals("a b c", s.body.text)
    }

    @Test
    fun `formatting does nothing in preview`() {
        val preview = base.copy(body = TextFieldValue("x", TextRange(0, 1)), preview = true)
        assertSame(preview, preview.apply(EditorChange.Bold))
    }

    @Test
    fun `tags are trimmed and not repeated, ignoring case`() {
        val s = base.apply(EditorChange.AddTag("  Đà Lạt ")).apply(EditorChange.AddTag("đà lạt"))
            .apply(EditorChange.AddTag("   "))
        assertEquals(listOf("Đà Lạt"), s.tags)
        assertEquals(emptyList(), s.apply(EditorChange.RemoveTag("Đà Lạt")).tags)
    }

    @Test
    fun `the 51st tag is refused and said, until one is removed`() {
        assertEquals(50, TAGS_PER_DRAFT)
        val full = base.copy(tags = List(TAGS_PER_DRAFT) { "t$it" })
        assertSame(full, full.apply(EditorChange.AddTag("T1")), "already there: nothing to refuse")
        val refused = full.apply(EditorChange.AddTag("mới"))
        assertEquals(full.copy(tagRefused = true), refused)
        assertEquals(SaveStatus.SAVED, refused.saveStatus, "nothing changed, so nothing to save")
        val room = refused.apply(EditorChange.RemoveTag("t0"))
        assertEquals(false, room.tagRefused)
        assertEquals("mới", room.apply(EditorChange.AddTag("mới")).tags.last())
    }

    @Test
    fun `mood outside 1 to 5 means no mood`() {
        assertEquals(3, base.apply(EditorChange.Mood(3)).mood)
        assertEquals(null, base.apply(EditorChange.Mood(9)).mood)
    }

    @Test
    fun `preview is not a content change`() {
        assertEquals(SaveStatus.SAVED, base.apply(EditorChange.TogglePreview).saveStatus)
    }

    @Test
    fun `the word count covers title and body like the phone`() {
        val s = base.copy(title = "Hôm nay", body = TextFieldValue("**trời** mưa, 2 lần"))
        assertEquals(6, s.wordCount)
    }

    @Test
    fun `toString holds no content`() {
        assertEquals("EditorState(itemId=null, state=DRAFT)", base.copy(title = "bí mật").toString())
    }
}
