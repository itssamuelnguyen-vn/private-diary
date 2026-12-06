package app.privatediary.desktop.ui.main

import app.privatediary.desktop.outbox.ImageNormalizer
import app.privatediary.desktop.outbox.PendingDestroy
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.ui.TestDesktop
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import app.privatediary.desktop.security.windows.FileDialogException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface

/** SPEC 4.4, 5.2: an image file is normalized and stored encrypted; nothing readable lands in the data folder. */
@OptIn(ExperimentalCoroutinesApi::class)
class AttachmentsViewModelTest {
    private val desktop = TestDesktop()
    private val vault = desktop.unlockedVault(randomPasswordText())
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val editor = EditorViewModel(desktop.session, scope, dispatcher, desktop.env.zone, desktop.env.today) {}
    private val attachments = AttachmentsViewModel(
        desktop.session, ImageNormalizer(), editor, scope, dispatcher,
        onRemove = { step -> desktop.session.withOutbox { step.carryOut(it) } },
        visible = { it },
    )

    @AfterTest
    fun cleanUp() = desktop.close()

    private fun png(w: Int, h: Int): ByteArray {
        val surface = Surface.makeRasterN32Premul(w, h)
        surface.canvas.clear(0xFF3366CC.toInt())
        return checkNotNull(surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)).bytes
    }

    @Test
    fun `a picked image is shrunk, re-encoded and stored encrypted with a thumbnail`() = runTest(dispatcher) {
        val source = png(4000, 1000)
        val file = desktop.base.resolve("anh.png").apply { writeBytes(source) }
        editor.startNew()
        editor.edit(EditorChange.Title("có ảnh"))
        attachments.add(listOf(file))
        advanceUntilIdle()
        val att = editor.state.value?.attachments?.single()
        assertEquals("image/jpeg", att?.mime)
        assertEquals(2560 to 640, att?.width to att?.height)
        assertEquals(setOf(att?.id), attachments.thumbnails.value.keys)
        val outbox = desktop.dataDirectory.root.resolve("outbox")
        val stored = Files.list(outbox).use { files ->
            files.filter { it.toString().endsWith("${att?.id}.bin") }.toList()
        }
        val bytes = stored.single().readBytes()
        assertTrue(bytes.copyOf(4).contentEquals("PDOA".encodeToByteArray()))
        assertFalse(bytes.copyOf(3).contentEquals(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }

    @Test
    fun `a file that is not an image is reported and nothing is stored`() = runTest(dispatcher) {
        val file = desktop.base.resolve("ghi-chu.png").apply { writeText("không phải ảnh") }
        editor.startNew()
        attachments.add(listOf(file))
        advanceUntilIdle()
        assertEquals(AttachmentProblem.NOT_AN_IMAGE, attachments.problem.value)
        assertEquals(emptyList(), editor.state.value?.attachments)
    }

    @Test
    fun `images picked after the app locked are dropped`() = runTest(dispatcher) {
        val file = desktop.base.resolve("anh.png").apply { writeBytes(png(100, 100)) }
        editor.startNew()
        editor.edit(EditorChange.Title("đã lưu"))
        val id = checkNotNull(editor.save())
        val dialog = CompletableDeferred<List<Path>>()
        attachments.pickAndAdd { dialog.await() }
        advanceUntilIdle()
        editor.onLocked() // the app locks while the native dialog is still open
        dialog.complete(listOf(file))
        advanceUntilIdle()
        assertEquals(emptyList(), editor.state.value?.attachments)
        val stored = desktop.session.withOutbox { it.load(id).attachments }
        assertEquals(emptyList(), stored, "nothing may be written after the lock")
        assertEquals(null, attachments.problem.value)
    }

    private companion object {
        const val E_FAIL = 0x80004005.toInt()
    }

    @Test
    fun `a dialog that fails becomes a picker problem, not a crash`() = runTest(dispatcher) {
        editor.startNew()
        attachments.pickAndAdd { throw FileDialogException(E_FAIL) }
        advanceUntilIdle()
        assertEquals(AttachmentProblem.PICKER_FAILED, attachments.problem.value)
    }

    @Test
    fun `removing an image deletes it from the draft and the thumbnails`() = runTest(dispatcher) {
        val file = desktop.base.resolve("anh.png").apply { writeBytes(png(100, 100)) }
        editor.startNew()
        attachments.add(listOf(file))
        advanceUntilIdle()
        val id = checkNotNull(editor.state.value?.attachments?.single()).id
        attachments.remove(id)
        advanceUntilIdle()
        assertEquals(emptyList(), editor.state.value?.attachments)
        assertTrue(attachments.thumbnails.value.isEmpty())
        assertTrue(vault.windowsAccount.isAvailable)
    }

    @Test
    fun `a removed image leaves the editor and the thumbnails at once and its removal is handed on`() =
        runTest(dispatcher) {
            val handed = mutableListOf<PendingDestroy.Attachment>()
            val later = AttachmentsViewModel(
                desktop.session, ImageNormalizer(), editor, scope, dispatcher, { handed += it }, { it },
            )
            val file = desktop.base.resolve("anh.png").apply { writeBytes(png(100, 100)) }
            editor.startNew()
            later.add(listOf(file))
            advanceUntilIdle()
            val itemId = checkNotNull(editor.state.value?.itemId)
            val id = checkNotNull(editor.state.value?.attachments?.single()).id
            later.remove(id)
            assertEquals(emptyList(), editor.state.value?.attachments)
            assertTrue(later.thumbnails.value.isEmpty())
            assertEquals(listOf(PendingDestroy.Attachment(itemId, id)), handed)
            val stored = desktop.session.withOutbox { it.load(itemId) }.attachments.map { it.id }
            assertEquals(listOf(id), stored, "the outbox removes it later")
        }
}
