package app.privatediary.desktop.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.privatediary.desktop.outbox.PackageStamp
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.ui.main.EditorChange
import app.privatediary.desktop.ui.main.MainViewModel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.nio.file.Path
import org.junit.Rule

/** SPEC 5.2 (review phase-3f-1 #2): the window is not closed over text that exists in RAM only without a yes. */
class CloseGuardTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ComposeApp(rule, TestDesktop(asyncCleanup = true))
    private val pw = randomPasswordText()

    /** The outbox refuses it: a character nobody can see. */
    private val badTag = "ẩn" + 0x200B.toChar() + "danh"

    @AfterTest
    fun cleanUp() {
        app.scope.cancel()
        app.desktop.session.awaitCleanup(CLEANUP_WAIT_MS)
        app.desktop.close()
    }

    private val main: MainViewModel get() = checkNotNull(app.controller.mainScreenModel)

    private fun type(title: String) {
        app.start()
        app.waitFor(UiTags.SETUP_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CONFIRM_PASSWORD).performTextInput(pw)
        rule.onNodeWithTag(UiTags.CREATE).performClick()
        app.waitFor(UiTags.MAIN_SCREEN)
        rule.onNodeWithTag(UiTags.NEW_DRAFT).performClick()
        app.waitFor(UiTags.EDITOR)
        rule.onNodeWithTag(UiTags.TITLE).performTextInput(title)
    }

    /** What the X of the window does, up to closing it. */
    private fun mayClose() = runBlocking { app.controller.closing.mayClose() }

    @Test
    fun `what can be saved is saved, and the window closes at once`() {
        type("lưu được")
        assertTrue(mayClose())
        assertEquals(listOf("lưu được"), app.desktop.session.withOutbox { o -> o.list() }.map { it.title })
    }

    @Test
    fun `text that cannot be saved is asked about, also after a second click`() {
        type("không lưu được")
        rule.runOnIdle { main.editor.edit(EditorChange.AddTag(badTag)) }
        assertFalse(mayClose())
        assertFalse(mayClose(), "a double click is not a yes")
        app.waitFor(UiTags.CLOSE_DIALOG)
        rule.onNodeWithTag(UiTags.CANCEL).performClick()
        app.waitUntil { !app.controller.closing.asking.value }
        assertEquals("không lưu được", main.editor.state.value?.title)
        assertFalse(mayClose(), "staying was not a yes either")
        app.waitFor(UiTags.CLOSE_DIALOG)
        assertEquals(0, app.quitCalls)
        rule.onNodeWithTag(UiTags.CLOSE_CONFIRM).performClick()
        app.waitUntil { app.quitCalls == 1 }
    }

    @Test
    fun `text a lock could not save is asked about on the lock screen too`() {
        type("chỉ còn trong RAM")
        rule.runOnIdle { main.editor.edit(EditorChange.AddTag(badTag)) }
        app.desktop.session.lock(LockReason.IDLE)
        app.waitFor(UiTags.LOCK_SCREEN)
        assertFalse(mayClose())
        app.waitFor(UiTags.CLOSE_DIALOG)
    }

    @Test
    fun `a saved draft on the screen does not hide that an older lock still holds text`() {
        type("đã lưu")
        var held = true
        val guard = CloseGuard(app.desktop.session, app.scope, Dispatchers.IO, { main }, { held })
        assertFalse(runBlocking { guard.mayClose() })
        guard.stay()
        held = false
        assertTrue(runBlocking { guard.mayClose() })
    }

    @Test
    fun `destructions not done yet are told before closing, with the package files to delete by hand`() {
        // Review 7e-D L4: they live in RAM only; closing used to drop them without a word.
        type("đã lưu")
        val pkg = Path.of("D:", "Downloads", "PrivateDiary-test.pdpkg")
        var steps: Set<PendingDestroy> = setOf(
            PendingDestroy.Draft("draft-1", readyAt = 3),
            PendingDestroy.Attachment("draft-2", "image-1"),
            PendingDestroy.Package(pkg, PackageStamp(10, java.nio.file.attribute.FileTime.fromMillis(0))),
        )
        val guard = CloseGuard(app.desktop.session, app.scope, Dispatchers.IO, { main }, { false }, { steps })
        assertFalse(runBlocking { guard.mayClose() })
        assertFalse(guard.losesText.value)
        assertEquals(PendingAtClose(2, listOf(pkg)), guard.pending.value)
        guard.stay()
        steps = emptySet()
        assertTrue(runBlocking { guard.mayClose() })
        assertNull(guard.pending.value)
    }

    @Test
    fun `a lock that saved everything asks nothing`() {
        type("đã lưu khi khoá")
        app.desktop.session.lock(LockReason.IDLE)
        app.waitFor(UiTags.LOCK_SCREEN)
        assertTrue(mayClose())
    }

    private companion object {
        const val CLEANUP_WAIT_MS = 5_000L
    }
}
