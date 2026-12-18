package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.SensitiveClipboard
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Text copied from the app (SPEC 5.5, 9.2, T7): put on the Windows clipboard together with
 * `ExcludeClipboardContentFromMonitorProcessing`, `CanIncludeInClipboardHistory` = 0 and `CanUploadToCloudClipboard`
 * = 0, so it goes neither into the clipboard history (Win+V) nor to the cloud clipboard. After [clearAfterMs] (60 s)
 * the clipboard is emptied, but only if it still holds this copy (same `GetClipboardSequenceNumber`): something the
 * user copied since, in any app, is never touched.
 *
 * The clipboard is opened for [owner]'s hidden window (an owner window is required for `SetClipboardData`).
 *
 * The three markers go on first and the text last, all in one opening of the clipboard; if any step fails, the
 * clipboard is emptied before it is closed, so the text is never left on it without its markers (review 7e-D L6).
 */
class WindowsClipboard internal constructor(
    private val owner: WindowsMessageWindow,
    private val scheduler: ScheduledExecutorService,
    private val clearAfterMs: Long,
    private val user32: User32Ext,
) : SensitiveClipboard {
    constructor(
        owner: WindowsMessageWindow,
        scheduler: ScheduledExecutorService,
        clearAfterMs: Long = SensitiveClipboard.CLEAR_AFTER_MS,
    ) : this(owner, scheduler, clearAfterMs, User32Ext.INSTANCE)

    private val kernel32 = Kernel32Ext.INSTANCE
    private var ourSequence: Int? = null
    private var pendingClear: ScheduledFuture<*>? = null

    @Synchronized
    override fun copy(text: String): Boolean {
        var emptied = false
        val ok = withClipboard {
            emptied = user32.EmptyClipboard()
            val written = emptied &&
                setData(format(EXCLUDE_FORMAT), dword(0)) &&
                setData(format(HISTORY_FORMAT), dword(0)) &&
                setData(format(CLOUD_FORMAT), dword(0)) &&
                setData(Win32.CF_UNICODETEXT, unicodeText(text))
            if (!written && emptied) user32.EmptyClipboard()
            written
        }
        if (!ok) {
            // Review PR #154 T1: an older copy of ours is gone only if the clipboard was emptied. If it could not be
            // opened or emptied, that copy may still be there: its 60-second clear and the clear on lock stay.
            if (emptied) {
                ourSequence = null
                pendingClear?.cancel(false)
            }
            return false
        }
        ourSequence = user32.GetClipboardSequenceNumber()
        pendingClear?.cancel(false)
        pendingClear = scheduler.schedule(::clearIfOurs, clearAfterMs, TimeUnit.MILLISECONDS)
        return true
    }

    override fun clearIfOursSoon() {
        try {
            scheduler.execute(::clearIfOurs)
        } catch (expected: RejectedExecutionException) {
            clearIfOurs() // The app is closing: its scheduler stopped.
        }
    }

    @Synchronized
    override fun clearIfOurs() {
        val sequence = ourSequence ?: return
        if (user32.GetClipboardSequenceNumber() == sequence) withClipboard { user32.EmptyClipboard() }
        ourSequence = null
    }

    private fun format(name: String): Int = User32.INSTANCE.RegisterClipboardFormat(name)

    /** Hands [memory] to the clipboard; frees it if the clipboard did not take it. */
    private fun setData(format: Int, memory: Pointer?): Boolean {
        if (memory == null || format == 0) return false
        val taken = user32.SetClipboardData(format, memory) != null
        if (!taken) kernel32.GlobalFree(memory)
        return taken
    }

    private fun unicodeText(text: String): Pointer? =
        globalMemory(Native.WCHAR_SIZE.toLong() * (text.length + 1)) { it.setWideString(0, text) }

    private fun dword(value: Int): Pointer? = globalMemory(DWORD_BYTES) { it.setInt(0, value) }

    private inline fun globalMemory(size: Long, fill: (Pointer) -> Unit): Pointer? {
        val handle = kernel32.GlobalAlloc(Win32.GMEM_MOVEABLE, size) ?: return null
        val locked = kernel32.GlobalLock(handle)
        if (locked == null) {
            kernel32.GlobalFree(handle)
        } else {
            fill(locked)
            kernel32.GlobalUnlock(handle)
        }
        return handle.takeIf { locked != null }
    }

    /** Opens the clipboard (retrying while another app holds it), runs [block], closes it. */
    private inline fun withClipboard(block: () -> Boolean): Boolean {
        if (!open()) return false
        return try {
            block()
        } finally {
            user32.CloseClipboard()
        }
    }

    private fun open(): Boolean {
        val hwnd = owner.hwnd ?: return false
        var opened = user32.OpenClipboard(hwnd)
        var tries = 1
        while (!opened && tries < OPEN_TRIES) {
            Thread.sleep(OPEN_RETRY_MS)
            opened = user32.OpenClipboard(hwnd)
            tries++
        }
        return opened
    }

    companion object {
        const val EXCLUDE_FORMAT: String = "ExcludeClipboardContentFromMonitorProcessing"
        const val HISTORY_FORMAT: String = "CanIncludeInClipboardHistory"
        const val CLOUD_FORMAT: String = "CanUploadToCloudClipboard"
        private const val DWORD_BYTES = 4L
        private const val OPEN_TRIES = 10
        private const val OPEN_RETRY_MS = 20L
    }
}
