package app.privatediary.domain

import android.database.SQLException
import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import java.io.BufferedOutputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A photo of an exported entry. */
data class ExportPhoto(val id: String, val mime: String)

/** An entry as it is exported: what the user wrote, without ids, versions or times of editing. */
data class ExportEntry(
    val date: String,
    val title: String,
    val body: String,
    val mood: Int?,
    val favorite: Boolean,
    val tags: List<String>,
    val photos: List<ExportPhoto>,
) {
    // Content is never printed (CLAUDE.md).
    override fun toString() = "ExportEntry($date)"
}

/** The diary, read for an export. Blocking; fails with `SessionLockedException` once the app is locked. */
interface ExportSource {
    /** Every entry that is not in the trash, page by page. */
    fun entries(): Sequence<ExportEntry>

    /** The entry [id], or null when it is gone or in the trash. */
    fun entry(id: String): ExportEntry?

    /** The decrypted photo, in memory only: the caller wipes it. Throws when its file is lost or damaged. */
    fun photo(id: String): ByteArray
}

/** What an export wrote. [lostPhotos]: photos whose file is lost or damaged, which are left out. */
data class ExportReport(val entries: Int, val photos: Int, val lostPhotos: Int)

/**
 * Turns entries into the document (production: MarkdownZip). Blocking; writes to the given [OutputStream], which it may
 * close, and nowhere else.
 */
interface ExportWriter {
    fun writeAll(out: OutputStream, source: ExportSource): ExportReport

    /** One entry: a Markdown file, or a ZIP when it has photos. */
    fun writeOne(out: OutputStream, entry: ExportEntry, source: ExportSource): ExportReport
}

/**
 * "Export as Markdown" (SPEC 4.5, 4.15): the one place where the diary leaves the app in plain text, because the user
 * asked for it. The exception to "never plain text on disk" is this narrow (owner, 2026-12-16): straight into the
 * document the user chose, entry by entry and photo by photo, never through a file of the app or its cache.
 *
 * - The password was typed again just now ([Reauthenticated], single use), on top of the warning and the last question.
 * - The document is remembered ([claim]) before it is written, so one left half-way by a killed process is deleted
 *   after the next unlock ([cleanUpInterrupted]). An existing file the user chose to overwrite is never deleted before
 *   its old content is gone.
 * - Every write checks the session: a lock, or leaving the screen, stops the export at once and deletes the document.
 */
class ExportMarkdown(
    private val source: ExportSource,
    private val writer: ExportWriter,
    private val documents: BackupDocuments,
    private val settings: SecureSettingsStore,
    private val session: SessionManager,
    private val io: CoroutineDispatcher,
) {
    sealed interface Result {
        data class Done(val report: ExportReport) : Result

        data class Failed(val name: String?, val left: Leftover) : Result
    }

    /** What an export that did not finish left at the place the user chose. */
    enum class Leftover {
        /** Nothing: the unfinished document was deleted. */
        NOTHING,

        /** An existing file of the user, as it was before: writing it had not begun. */
        UNTOUCHED,

        /** An unfinished document, partly readable, that could not be deleted: the user should delete it. */
        UNFINISHED,

        /**
         * Begun, and no longer found: gone, or on a card or a USB stick that was taken out, where it can still be read
         * (Android reports both the same way; review phase-3e-2 #2).
         */
        MISSING,
    }

    /** An export that was cut short earlier, told once. */
    data class Interrupted(val name: String?, val left: Leftover)

    private val mutableInterrupted = MutableStateFlow<Interrupted?>(null)
    val interrupted: StateFlow<Interrupted?> = mutableInterrupted.asStateFlow()

    /** One export, or the clean-up after one, at a time. */
    private val busy = Mutex()

    /** Before anything else is done with the document the user picked. */
    private suspend fun claim(uri: String): String? {
        val name = withContext(io) {
            documents.keep(uri)
            documents.displayName(uri)
        }
        settled = null
        // The uri last: a note of an earlier export left beside it could have an existing file taken for a begun one.
        settings.remove(PENDING_STARTED_KEY)
        if (name != null) settings.put(PENDING_NAME_KEY, name) else settings.remove(PENDING_NAME_KEY)
        settings.put(PENDING_KEY, uri)
        return name
    }

    /** Whether the entry [id] has photos, and so becomes a ZIP. */
    suspend fun hasPhotos(id: String): Boolean = withContext(io) { source.entry(id)?.photos?.isNotEmpty() == true }

    /** Exports the entry [entryId], or every entry (null), into [uri]. */
    suspend fun run(uri: String, entryId: String?, proof: Reauthenticated): Result {
        require(proof.consume()) { "An export needs the password typed again" }
        return busy.withLock { export(uri, entryId) }
    }

    private suspend fun export(uri: String, entryId: String?): Result {
        val attempt = Attempt(uri, currentCoroutineContext()[Job], session.lockGeneration())
        val done = try {
            attempt.name = claim(uri)
            val guard = SessionGuard(session, attempt.job)
            val report = withContext(io) { write(attempt, entryId, guard) }
            // The commit point: from here on the document is complete, and never deleted.
            withContext(NonCancellable) { settings.remove(PENDING_KEY) }
            Result.Done(report)
        } catch (e: CancellationException) {
            abandon(attempt)
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of the operation (lock, provider, database): the document is removed, then reported.
            return Result.Failed(attempt.name, abandon(attempt))
        }
        tidy(uri)
        return done
    }

    /** What is left beside the note once it is gone; failing here changes nothing for the user. */
    private suspend fun tidy(uri: String) = withContext(NonCancellable) {
        withContext(io) { documents.release(uri) }
        try {
            settings.remove(PENDING_NAME_KEY)
            settings.remove(PENDING_STARTED_KEY)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Locked or a database error: without PENDING_KEY nothing reads them, and the next export clears them.
        }
    }

    private class Attempt(val uri: String, val job: Job?, val generation: Long) {
        @Volatile
        var name: String? = null

        /** Whether the old content of the document is gone. */
        @Volatile
        var started = false
    }

    private suspend fun write(attempt: Attempt, entryId: String?, guard: SessionGuard): ExportReport {
        guard.check()
        val one = entryId?.let { source.entry(it) ?: throw NoSuchElementException("The entry is gone") }
        val out = documents.openOutput(attempt.uri)
        attempt.started = true // opened for writing: whatever it held is cut off
        // Buffered outside the guard, so that the last piece is checked too; a ZIP is written in very small pieces.
        return BufferedOutputStream(GuardedOutput(out, guard::check), BUFFER_BYTES).use { buffered ->
            settings.put(PENDING_STARTED_KEY, attempt.uri)
            if (one == null) writer.writeAll(buffered, source) else writer.writeOne(buffered, one, source)
        }.also { guard.check() }
    }

    private suspend fun abandon(attempt: Attempt): Leftover = withContext(NonCancellable) {
        val left = remove(attempt.uri, attempt.started)
        settled = attempt.uri to left
        // Before the note goes. A file that may still be readable is always told here too: the screen that tells can be
        // gone any moment, with a lock above all (review phase-3e-2 N1).
        val locked = session.lockGeneration() != attempt.generation
        val readable = left == Leftover.UNFINISHED || left == Leftover.MISSING
        if (locked || readable) mutableInterrupted.value = Interrupted(attempt.name, left)
        try {
            settings.remove(PENDING_KEY)
            tidy(attempt.uri)
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Locked or a database error: the note stays, and the next unlock tells about this export.
        }
        left
    }

    /** The document dealt with last and how it ended, for a note a lock kept: a deleted one is not "unchanged". */
    @Volatile
    private var settled: Pair<String, Leftover>? = null

    private suspend fun remove(uri: String, started: Boolean): Leftover = withContext(NonCancellable + io) {
        // Not started, and not known to be empty: an existing file of the user.
        val left = if (!started && documents.size(uri) != 0L) {
            Leftover.UNTOUCHED
        } else {
            when (documents.delete(uri)) {
                DeleteResult.DELETED -> Leftover.NOTHING
                DeleteResult.GONE -> if (started) Leftover.MISSING else Leftover.NOTHING
                DeleteResult.FAILED -> Leftover.UNFINISHED
            }
        }
        if (left != Leftover.UNFINISHED) documents.release(uri)
        left
    }

    /**
     * Right after an unlock: an export the last session did not finish leaves no half of the diary behind. Waits for
     * one that still runs or is being cleaned up (this is also asked when the Activity is recreated).
     */
    suspend fun cleanUpInterrupted() = busy.withLock {
        try {
            val uri = settings.get(PENDING_KEY) ?: return@withLock
            val name = settings.get(PENDING_NAME_KEY)
            val before = settled?.takeIf { it.first == uri }?.second
            val stillThere = before == Leftover.UNFINISHED || before == Leftover.MISSING
            val begun = stillThere || settings.get(PENDING_STARTED_KEY) == uri
            val left = if (before == null || stillThere) remove(uri, begun) else before
            settled = uri to left
            mutableInterrupted.value = Interrupted(name, left)
            settings.remove(PENDING_KEY)
            tidy(uri)
        } catch (expected: SessionLockedException) {
            // Locked again already: the next unlock does it.
        } catch (expected: SQLException) {
            // A full or broken database: the note stays for the next unlock.
        }
    }

    /** The user has read about [interrupted], or the diary it was about is gone. */
    fun forgetInterrupted() {
        mutableInterrupted.value = null
    }

    companion object {
        /** settings_secure: the document being written, its name, and whether writing it has begun. No content. */
        const val PENDING_KEY = "export_pending"
        const val PENDING_NAME_KEY = "export_pending_name"
        const val PENDING_STARTED_KEY = "export_pending_started"

        private const val BUFFER_BYTES = 64 * 1024
    }
}
