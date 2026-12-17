@file:Suppress("ForbiddenImport") // The one place that may touch the platform clipboard (config/detekt/detekt.yml).

package app.privatediary.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the app puts on the clipboard (SPEC 9.1, T3): marked sensitive, so that the keyboard and the system show no
 * preview of it, and taken off again [CLEAR_AFTER_MS] later or at the lock, whichever comes first, unless something
 * else was copied since. Holds no copy of the text, only a random mark put on the clip to know it again.
 *
 * Android 10 and later let an app read the clipboard only while one of its windows has the focus. When the time comes
 * while the app is in the background, nothing can be checked, so nothing is cleared: [onFocus] checks again when the
 * app is in front again. Thread-safe.
 *
 * @param description reads the description of the clip on the clipboard: null when there is none, or when Android
 *   does not let the app see it.
 */
class SensitiveClipboard(
    private val manager: ClipboardManager,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val description: () -> ClipDescription? = manager::getPrimaryClipDescription,
    private val newMark: () -> String = { UUID.randomUUID().toString() },
) {
    private val guard = Any()
    private var mark: String? = null
    private var deadline = 0L
    private var timer: Job? = null

    /** Puts [data] on the clipboard, marked; it is cleared after [CLEAR_AFTER_MS]. */
    fun copy(data: ClipData) {
        val next = newMark()
        val extras = data.description.extras ?: PersistableBundle()
        extras.putBoolean(EXTRA_IS_SENSITIVE, true)
        extras.putString(MARK, next)
        data.description.extras = extras
        synchronized(guard) {
            manager.setPrimaryClip(data)
            mark = next
            deadline = now() + CLEAR_AFTER_MS
            timer?.cancel()
            timer = scope.launch {
                delay(CLEAR_AFTER_MS)
                clearIfDue()
            }
        }
    }

    /** At the lock: what the app copied goes at once, or as soon as the app can see the clipboard again. */
    fun onLock() = synchronized(guard) {
        deadline = minOf(deadline, now())
        clearIfDue()
    }

    /**
     * A window of the app has the focus again: a clear that could not be checked in the background is done now, and a
     * copy left by an earlier process of the app (killed before its clear) goes too.
     */
    fun onFocus() = synchronized(guard) {
        if (mark == null && description()?.extras?.containsKey(MARK) == true) manager.clearPrimaryClip()
        clearIfDue()
    }

    private fun clearIfDue() {
        synchronized(guard) {
            val ours = mark
            // Null: nothing there, or not allowed to look (background); tried again at the next focus.
            val seen = if (ours != null && now() >= deadline) description() else null
            if (ours == null || seen == null) return
            if (seen.extras?.getString(MARK) == ours) manager.clearPrimaryClip()
            mark = null
            timer?.cancel()
            timer = null
        }
    }

    companion object {
        const val CLEAR_AFTER_MS = 60_000L

        /** ClipDescription.EXTRA_IS_SENSITIVE (API 33), the same key below: older versions ignore it. */
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

        /** Our mark on a clip; a random value, the copied text never leaves the clip. Names no app. */
        internal const val MARK = "clip.mark"

        /** The app's instance: the system clipboard, a background scope, the elapsed-time clock. */
        fun of(context: Context, scope: CoroutineScope, now: () -> Long) =
            SensitiveClipboard(checkNotNull(context.getSystemService(ClipboardManager::class.java)), scope, now)
    }
}

/** The app's [SensitiveClipboard], for the windows of dialogs, menus and sheets ([KeepSensitiveClipboard]). */
val LocalSensitiveClipboard: ProvidableCompositionLocal<SensitiveClipboard?> = staticCompositionLocalOf { null }

/** Every copy of the app (text fields, selected text) goes through [sensitive] (SPEC 9.1). Wraps the whole UI. */
@Composable
fun ProvideSensitiveClipboard(sensitive: SensitiveClipboard, content: @Composable () -> Unit) {
    val platform = LocalClipboard.current
    val wrapped = remember(platform, sensitive) { SensitiveComposeClipboard(platform, sensitive) }
    CompositionLocalProvider(
        LocalSensitiveClipboard provides sensitive,
        LocalClipboard provides wrapped,
        content = content,
    )
}

/**
 * Inside a dialog, popup or bottom sheet: such a window gets the platform clipboard again from Compose, so copies made
 * there would not be marked nor cleared. Every wrapper of security/SecureUi.kt puts its content in this.
 */
@Composable
fun KeepSensitiveClipboard(content: @Composable () -> Unit) {
    val sensitive = LocalSensitiveClipboard.current
    if (sensitive == null) content() else ProvideSensitiveClipboard(sensitive, content)
}

private class SensitiveComposeClipboard(
    private val platform: Clipboard,
    private val sensitive: SensitiveClipboard,
) : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? = platform.getClipEntry()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        if (clipEntry == null) platform.setClipEntry(null) else sensitive.copy(clipEntry.clipData)
    }

    override val nativeClipboard get() = platform.nativeClipboard
}
