package app.privatediary.domain

import app.privatediary.data.export.MarkdownZip
import app.privatediary.domain.ExportMarkdown.Interrupted
import app.privatediary.domain.ExportMarkdown.Leftover
import app.privatediary.security.SessionManager
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * SPEC 4.5, 4.15 (phase 3e-2): an export needs the password typed again, and leaves either a complete document or
 * nothing readable: a lock, a cancellation and a killed process all end with the unfinished document deleted, or the
 * user told to delete it. A file the user chose to overwrite is never deleted before its old content is gone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ExportMarkdownTest {
    private val dispatcher = StandardTestDispatcher()
    private val session = SessionManager()
    private val settings = FakeSecureSettings(session)
    private val documents = FakeDocuments()
    private val source = FakeExportSource(exportEntry("một"), exportEntry("hai"))
    private val export = exporter(settings)
    private val uri = "content://test/export.zip"
    private val name = "PrivateDiary-2026-12-16-markdown.zip"
    private val old = byteArrayOf(7, 7, 7)

    private fun exporter(settings: SecureSettingsStore) =
        ExportMarkdown(source, MarkdownZip(), documents, settings, session, dispatcher)

    // TEST FIXTURE ONLY — not a real secret
    private fun unlock() = check(session.open(ByteArray(32) { 9 }, session.lockGeneration()))

    private fun notes() = settings.values.keys.filter { it.startsWith("export_") }

    private suspend fun run(entryId: String? = null) = export.run(uri, entryId, Reauthenticated())

    @Test
    fun `an export writes the document and leaves no note and no permission`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name)
        source.onEntry = { if (it == 1) assertTrue(uri in documents.kept, "no lasting permission while it runs") }
        val done = assertIs<ExportMarkdown.Result.Done>(run())
        assertEquals(2, done.report.entries)
        assertTrue(checkNotNull(documents.content(uri)).isNotEmpty())
        assertEquals(emptyList(), notes())
        assertFalse(uri in documents.kept)
        export.cleanUpInterrupted()
        assertNull(export.interrupted.value)
    }

    @Test
    fun `every export needs the password typed again`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name)
        val spent = Reauthenticated().also { it.consume() }
        assertFailsWith<IllegalArgumentException> { export.run(uri, null, spent) }
        assertContentEquals(ByteArray(0), documents.content(uri))
    }

    @Test
    fun `a lock half-way stops the export, deletes the document, and is told once after the unlock`() =
        runTest(dispatcher) {
            unlock()
            documents.create(uri, name)
            source.onEntry = { if (it == 2) session.lock() }
            assertEquals(ExportMarkdown.Result.Failed(name, Leftover.NOTHING), run())
            assertFalse(documents.exists(uri), "half of the diary stayed readable")
            unlock()
            export.cleanUpInterrupted()
            assertEquals(Interrupted(name, Leftover.NOTHING), export.interrupted.value)
            assertEquals(emptyList(), notes())
            export.forgetInterrupted()
            export.cleanUpInterrupted()
            assertNull(export.interrupted.value, "told twice")
        }

    @Test
    fun `leaving the screen deletes the document`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name)
        var job: Job? = null
        source.onEntry = { if (it == 2) job?.cancel() }
        val running = async { run() }.also { job = it }
        advanceUntilIdle()
        assertTrue(running.isCancelled)
        assertFalse(documents.exists(uri))
        assertEquals(emptyList(), notes())
    }

    @Test
    fun `a file chosen to overwrite is kept as it was when the export cannot start`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name, old)
        assertEquals(ExportMarkdown.Result.Failed(name, Leftover.UNTOUCHED), run(entryId = "gone"))
        assertContentEquals(old, documents.content(uri))
        assertEquals(emptyList(), notes())
        assertFalse(uri in documents.kept)
    }

    @Test
    fun `a document that cannot be deleted is named, for the user to delete`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name)
        documents.canDelete = false
        source.onEntry = { if (it == 2) error("test") }
        assertEquals(ExportMarkdown.Result.Failed(name, Leftover.UNFINISHED), run())
        // The app may lock before that screen was read (review phase-3e-2 N1).
        assertEquals(Interrupted(name, Leftover.UNFINISHED), export.interrupted.value)
    }

    @Test
    fun `cancelling an export that cannot be deleted still names the file`() = runTest(dispatcher) {
        // Review phase-3e-2 #1: the screen that would have told is gone.
        unlock()
        documents.create(uri, name)
        documents.canDelete = false
        var job: Job? = null
        source.onEntry = { if (it == 2) job?.cancel() }
        async { run() }.also { job = it }
        advanceUntilIdle()
        assertEquals(Interrupted(name, Leftover.UNFINISHED), export.interrupted.value)
    }

    @Test
    fun `a lock and an unlock while the file is being deleted still tell about it`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name)
        source.onEntry = { if (it == 2) session.lock() }
        documents.onDelete = { unlock() } // a slow provider: the next session is open before it answers
        run()
        export.cleanUpInterrupted()
        assertEquals(Interrupted(name, Leftover.NOTHING), export.interrupted.value)
        assertEquals(emptyList(), notes())
    }

    @Test
    fun `a file on a card that was taken out is not called deleted`() = runTest(dispatcher) {
        // Review phase-3e-2 #2.
        unlock()
        documents.create(uri, name)
        source.onEntry = {
            if (it == 2) {
                documents.unplugged = true
                error("test")
            }
        }
        assertEquals(ExportMarkdown.Result.Failed(name, Leftover.MISSING), run())
    }

    @Test
    fun `after a killed process a card that was taken out is not called deleted either`() = runTest(dispatcher) {
        unlock()
        documents.unplugged = true
        settings.values[ExportMarkdown.PENDING_KEY] = uri
        settings.values[ExportMarkdown.PENDING_NAME_KEY] = name
        settings.values[ExportMarkdown.PENDING_STARTED_KEY] = uri
        export.cleanUpInterrupted()
        assertEquals(Interrupted(name, Leftover.MISSING), export.interrupted.value)
    }

    @Test
    fun `after a killed process the begun document is deleted`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name, old) // holds a part of the diary by now
        settings.values[ExportMarkdown.PENDING_KEY] = uri
        settings.values[ExportMarkdown.PENDING_NAME_KEY] = name
        settings.values[ExportMarkdown.PENDING_STARTED_KEY] = uri
        export.cleanUpInterrupted()
        assertFalse(documents.exists(uri))
        assertEquals(Interrupted(name, Leftover.NOTHING), export.interrupted.value)
    }

    @Test
    fun `after a killed process a file that was not written yet is kept`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name, old)
        settings.values[ExportMarkdown.PENDING_KEY] = uri
        export.cleanUpInterrupted()
        assertContentEquals(old, documents.content(uri))
        assertEquals(Interrupted(null, Leftover.UNTOUCHED), export.interrupted.value)
    }

    @Test
    fun `a note of an earlier export cannot make an existing file look begun`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name, old)
        settings.values[ExportMarkdown.PENDING_STARTED_KEY] = uri
        var stale: String? = null
        settings.beforePut = { key ->
            if (key == ExportMarkdown.PENDING_KEY) stale = settings.values[ExportMarkdown.PENDING_STARTED_KEY]
        }
        run()
        assertNull(stale, "killed here, the file would be deleted unwritten")
    }

    @Test
    fun `an overwritten file that was deleted is not called unchanged after the unlock`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name, old)
        settings.beforePut = { if (it == ExportMarkdown.PENDING_STARTED_KEY) session.lock() }
        assertEquals(ExportMarkdown.Result.Failed(name, Leftover.NOTHING), run())
        settings.beforePut = {}
        unlock()
        export.cleanUpInterrupted()
        assertEquals(Interrupted(name, Leftover.NOTHING), export.interrupted.value)
    }

    @Test
    fun `a lock right after the end keeps the finished document`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name)
        val lockable = LockableSettings()
        lockable.beforeWrite = {
            val finished = documents.content(uri)?.isNotEmpty() == true
            if (finished && ExportMarkdown.PENDING_KEY !in lockable.values) lockable.locked = true
        }
        val other = exporter(lockable)
        assertIs<ExportMarkdown.Result.Done>(other.run(uri, null, Reauthenticated()))
        assertTrue(lockable.locked, "the lock did not come")
        lockable.locked = false
        lockable.beforeWrite = {}
        other.cleanUpInterrupted()
        assertTrue(documents.exists(uri), "a finished export was deleted")
        assertNull(other.interrupted.value)
    }

    @Test
    fun `an export that still runs is not taken for a left-over`() = runTest(dispatcher) {
        unlock()
        documents.create(uri, name)
        source.onEntry = { if (it == 1) launch { export.cleanUpInterrupted() } } // the Activity was recreated
        assertIs<ExportMarkdown.Result.Done>(run())
        advanceUntilIdle()
        assertTrue(documents.exists(uri))
        assertNull(export.interrupted.value)
    }
}
