package app.privatediary.desktop.ui.lock

import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.security.DesktopVault.UnlockResult
import app.privatediary.desktop.security.LockReason
import app.privatediary.desktop.security.SessionState
import app.privatediary.desktop.ui.ManualIo
import app.privatediary.desktop.ui.TestDesktop
import java.nio.file.AccessDeniedException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

/**
 * The lock screen never stays on "Đang mở khoá" (backlog, PR #41): a counter file that another program holds, or any
 * unexpected error, ends the attempt with a message, and the app stays locked.
 */
class LockViewModelTest {
    private val desktop = TestDesktop()
    private val pw = randomPasswordText()
    private val vault = desktop.unlockedVault(pw)
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val io = ManualIo(dispatcher.scheduler)
    private val results = mutableListOf<UnlockResult>()

    @AfterTest
    fun cleanUp() = desktop.close()

    private fun lockScreen(): LockViewModel {
        desktop.session.lock(LockReason.USER)
        return LockViewModel(vault, scope, io.dispatcher, desktop.clock, LockReason.USER) { results += it }
    }

    @Test
    fun `a counter file held by another program ends the attempt with the busy message`() {
        val screen = lockScreen()
        desktop.files.attemptsMoveError = { AccessDeniedException("attempts.json") }
        screen.unlock(pw)
        io.settle()
        assertFalse(screen.state.value.busy)
        assertEquals(LockMessage.FileBusy, screen.state.value.message)
        assertEquals(SessionState.LOCKED, desktop.session.state.value)
        assertEquals(emptyList(), results)
    }

    @Test
    fun `an unexpected error ends the attempt with a general message and stays locked`() {
        val screen = lockScreen()
        desktop.files.attemptsMoveError = { IllegalStateException("""test: C:\Users\someone\attempts.json""") }
        screen.unlock(pw)
        io.settle()
        assertFalse(screen.state.value.busy)
        assertEquals(LockMessage.Failed, screen.state.value.message)
        assertEquals(SessionState.LOCKED, desktop.session.state.value)
        assertEquals(emptyList(), results)
    }

    @Test
    fun `the next attempt works once the file is free`() {
        val screen = lockScreen()
        desktop.files.attemptsMoveError = { AccessDeniedException("attempts.json") }
        screen.unlock(pw)
        io.settle()
        desktop.files.attemptsMoveError = null
        screen.unlock(pw)
        io.settle()
        assertEquals(listOf<UnlockResult>(UnlockResult.Unlocked), results)
        assertEquals(SessionState.UNLOCKED, desktop.session.state.value)
    }
}
