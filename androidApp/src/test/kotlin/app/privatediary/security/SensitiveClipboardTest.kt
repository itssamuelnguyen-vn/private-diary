@file:Suppress("ForbiddenImport") // A test reads the platform clipboard to check what the app put there.

package app.privatediary.security

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 9.1 (T3): what the app copies is marked sensitive and leaves the clipboard after 60 s or at the lock. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SensitiveClipboardTest {
    @get:Rule
    val compose = createComposeRule()

    private val manager =
        ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
    private val scope = TestScope(StandardTestDispatcher())
    private val now get() = scope.testScheduler.currentTime

    /** False while the app is in the background: Android then shows it nothing. */
    private var canSee = true

    private val clipboard =
        SensitiveClipboard(manager, scope, { now }, { if (canSee) manager.primaryClipDescription else null })

    private fun text(): String? = manager.primaryClip?.getItemAt(0)?.text?.toString()

    @Test
    fun `a copy is marked sensitive and keeps its text`() {
        clipboard.copy(ClipData.newPlainText("", "nhật ký"))
        val extras = assertNotNull(manager.primaryClipDescription?.extras)
        assertTrue(extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals("nhật ký", text())
    }

    @Test
    fun `the copy is cleared after 60 seconds, not before`() {
        clipboard.copy(ClipData.newPlainText("", "nhật ký"))
        scope.advanceTimeBy(SensitiveClipboard.CLEAR_AFTER_MS - 1)
        scope.runCurrent()
        assertEquals("nhật ký", text())
        scope.advanceTimeBy(2)
        scope.runCurrent()
        assertFalse(manager.hasPrimaryClip())
    }

    @Test
    fun `something copied since by another app is never cleared`() {
        clipboard.copy(ClipData.newPlainText("", "nhật ký"))
        manager.setPrimaryClip(ClipData.newPlainText("", "của app khác"))
        scope.advanceTimeBy(SensitiveClipboard.CLEAR_AFTER_MS + 1)
        scope.runCurrent()
        clipboard.onLock()
        assertEquals("của app khác", text())
    }

    @Test
    fun `the lock clears the copy at once`() {
        clipboard.copy(ClipData.newPlainText("", "nhật ký"))
        clipboard.onLock()
        assertFalse(manager.hasPrimaryClip())
    }

    @Test
    fun `in the background nothing is cleared blindly, and the copy goes at the next focus`() {
        clipboard.copy(ClipData.newPlainText("", "nhật ký"))
        canSee = false
        scope.advanceTimeBy(SensitiveClipboard.CLEAR_AFTER_MS + 1)
        scope.runCurrent()
        clipboard.onLock()
        assertEquals("nhật ký", text())
        canSee = true
        clipboard.onFocus()
        assertFalse(manager.hasPrimaryClip())
    }

    @Test
    fun `a focus before the time is up clears nothing`() {
        clipboard.copy(ClipData.newPlainText("", "nhật ký"))
        clipboard.onFocus()
        assertEquals("nhật ký", text())
    }

    @Test
    fun `a copy inside a dialog, a window of its own, goes through it too`() {
        compose.setContent {
            ProvideSensitiveClipboard(clipboard) {
                SecureAlertDialog(
                    onDismissRequest = {},
                    confirmButton = {},
                    text = {
                        val platform = LocalClipboard.current
                        LaunchedEffect(platform) {
                            platform.setClipEntry(ClipEntry(ClipData.newPlainText("", "trong hộp thoại")))
                        }
                    },
                )
            }
        }
        compose.waitForIdle()
        assertTrue(assertNotNull(manager.primaryClipDescription?.extras).getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals("trong hộp thoại", text())
    }

    @Test
    fun `a copy an earlier process left goes at the first focus`() {
        clipboard.copy(ClipData.newPlainText("", "nhật ký"))
        val next = SensitiveClipboard(manager, scope, { now }, { manager.primaryClipDescription })
        next.onFocus()
        assertFalse(manager.hasPrimaryClip())
    }

    @Test
    fun `a copy from a text field of the app goes through it`() {
        compose.setContent {
            ProvideSensitiveClipboard(clipboard) {
                val platform = LocalClipboard.current
                LaunchedEffect(platform) {
                    platform.setClipEntry(ClipEntry(ClipData.newPlainText("", "chọn rồi chép")))
                }
            }
        }
        compose.waitForIdle()
        assertTrue(assertNotNull(manager.primaryClipDescription?.extras).getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals("chọn rồi chép", text())
    }
}
