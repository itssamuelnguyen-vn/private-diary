package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupWrapKeys
import app.privatediary.shared.crypto.wipe
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The folder of the automatic backup (Storage Access Framework tree), by URI string. Blocking. */
interface BackupFolder : BackupDocuments {
    /** A new document named [name] in the tree [treeUri]; returns its URI. Throws `IOException`/`SecurityException`. */
    fun create(treeUri: String, name: String): String

    /** Whether the provider can rename [documentUri] (`FLAG_SUPPORTS_RENAME`). */
    fun supportsRename(documentUri: String): Boolean

    /** Renames [documentUri] to [name]; returns its (possibly new) URI. Throws `IOException`. */
    fun rename(documentUri: String, name: String): String

    /** The name the provider shows for the folder [treeUri], or null. */
    fun folderName(treeUri: String): String?

    /** Whether [documentUri] is a document of the tree [treeUri] (false when either cannot be read). */
    fun contains(treeUri: String, documentUri: String): Boolean
}

/**
 * The diary opened with the temporary DEK, for one automatic backup: its own session and database connection,
 * independent of the app's (which is locked). [expire] locks it at once (the deadline); [close] does too and waits
 * for the database to close; either way the DEK is wiped.
 */
interface AutoBackupEnvironment : AutoCloseable {
    val settings: SecureSettingsStore
    val engine: BackupEngine

    suspend fun keks(): BackupKeks

    /** Throws `SessionLockedException` once [expire] or [close] ran. */
    fun checkOpen()

    fun expire()
}

/** Opens an [AutoBackupEnvironment]; takes ownership of [dek] (wiped when the environment closes, or on failure). */
fun interface AutoBackupEnvironments {
    fun open(dek: ByteArray): AutoBackupEnvironment
}

/** The folder would not take a new document (permission revoked, card removed, provider gone). */
private class FolderRefusedException(cause: Exception) : IOException("The backup folder refused the document", cause)

/** The deadline passed: the backup stops at its next read or write. */
class BackupDeadlineException : IOException("The automatic backup ran out of time")

/**
 * One automatic backup (SPEC 7.3, phase 4b-4), run by the background work right after a lock:
 *
 * - Takes the temporary DEK from [vault] (none, or past its deadline: nothing to do) and opens the diary with it.
 *   The hard deadline (60 s after the lock, on the elapsed-realtime clock, deep sleep included) is enforced twice:
 *   every step and every read and write of the document checks it, and a [watchdog] expires the environment
 *   (database closed, DEK wiped) and wipes the KEKs in use at the deadline even if a call hangs, at the latest one
 *   tick after the phone wakes (review 4b-3/4b-4 #2, #5).
 * - A document left by a run that was cut short is deleted first ([BackupKeys.AUTO_PENDING]).
 * - Writes `<name>.tmp` in the folder, checks it IN FULL from the document, then renames it (decision H of the 4b
 *   plan); a provider that cannot rename gets the final name directly, and the check still comes before it counts.
 * - Only then rotation: the oldest documents the automatic backup itself made ([BackupKeys.AUTO_DOCS], decision I)
 *   beyond the number to keep are deleted. No other file of the folder is ever touched.
 * - A failure before the commit point (the checked marker, written after the check and the rename) deletes the
 *   document and is recorded ([BackupKeys.AUTO_ERROR]). After it the document is never deleted: the success is
 *   recorded outside any catch, so a lock, the deadline or a cancellation during it ends the run without a success it
 *   did not finish recording, and the next run lists the document (review 4b-3/4b-4 #1).
 */
class AutoBackupRunner(
    private val vault: TempDekVault,
    private val environments: AutoBackupEnvironments,
    private val folder: BackupFolder,
    private val watchdog: Watchdog,
    private val elapsedMs: () -> Long,
    private val now: () -> Long,
    private val io: CoroutineDispatcher,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    enum class Outcome { NO_KEY, OFF, NOT_DUE, DONE, FAILED }

    private val running = Mutex()

    /** Waits for a cancelled run to end (its document deleted, its database closed); false after [timeoutMs]. */
    suspend fun awaitIdle(timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) { running.withLock { true } } ?: false

    suspend fun runOnce(): Outcome = running.withLock {
        val temp = vault.take() ?: return@withLock Outcome.NO_KEY
        var opened = false
        val env = try {
            environments.open(temp.dek).also { opened = true }
        } finally {
            if (!opened) temp.dek.wipe() // the environment owns the DEK only once it is open
        }
        val held = HeldKeks()
        // At the deadline: the session is locked (database closed, DEK wiped) and the KEKs in use are wiped too, even
        // while a provider call hangs (review 4b-3/4b-4 #5): KEK_pass with keyfile.json opens the DEK.
        val timer = watchdog.schedule(temp.deadlineElapsedMs) {
            env.expire()
            held.wipe()
        }
        try {
            env.use { backUp(it, temp.deadlineElapsedMs, held) }
        } finally {
            timer.close()
        }
    }

    private suspend fun backUp(env: AutoBackupEnvironment, deadline: Long, held: HeldKeks): Outcome {
        val step = {
            env.checkOpen()
            ensureBefore(elapsedMs(), deadline)
        }
        val config = AutoBackupConfig.decode(env.settings.get(BackupKeys.AUTO_CONFIG)) ?: return Outcome.OFF
        cleanUpEarlierRun(env, config)
        step()
        return when {
            !AutoBackupTrigger.isDue(env.settings, now()) -> Outcome.NOT_DUE
            else -> when (val keks = env.keks()) {
                is BackupKeks.Ready -> keks.use {
                    held.keks = it
                    write(env, config, it, deadline)
                }
                is BackupKeks.Missing -> failed(env, AutoBackupError.KEYS_NEEDED)
            }
        }
    }

    /** The KEKs of the run, for the deadline to wipe them ([BackupKeks.Ready.close] is idempotent). */
    private class HeldKeks {
        @Volatile
        var keks: BackupKeks.Ready? = null

        fun wipe() {
            keks?.close()
        }
    }

    private suspend fun write(
        env: AutoBackupEnvironment,
        config: AutoBackupConfig,
        keks: BackupKeks.Ready,
        deadline: Long,
    ): Outcome {
        val final = try {
            writeAndCheck(env, config, keks, deadline)
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // reported or rethrown below
            if (e is CancellationException) throw e
            // Past the deadline any error (a key wiped under the writer included) is the deadline's doing.
            return failed(env, if (elapsedMs() >= deadline) AutoBackupError.INTERRUPTED else errorOf(e))
        }
        // Committed (the checked marker is written): from here on the document is never deleted. A failure of the
        // bookkeeping (a lock, the deadline, a cancellation) is not caught: it ends the run without recording a
        // success it did not finish, and the next run takes the document in from the marker.
        succeeded(env, config, final)
        return Outcome.DONE
    }

    /**
     * Writes the backup, checks it in full from the document, gives it its final name and writes the checked marker
     * (the commit point); returns its URI. Throws [FolderRefusedException] when the folder refused the document; any
     * later failure before the commit point deletes the document, then is rethrown.
     */
    private suspend fun writeAndCheck(
        env: AutoBackupEnvironment,
        config: AutoBackupConfig,
        keks: BackupKeks.Ready,
        deadline: Long,
    ): String {
        val job = currentCoroutineContext()[Job]
        val check = {
            ensureActive(job)
            env.checkOpen()
            ensureBefore(elapsedMs(), deadline)
        }
        check()
        // What can refuse the diary is checked before a file is made in the folder (SPEC 7.1).
        withContext(io) { env.engine.check() }
        val name = fileName()
        val temporary = withContext(io) { createDocument(config.treeUri, name) }
        var document = temporary.uri
        try {
            env.settings.put(BackupKeys.AUTO_PENDING, document)
            withContext(io) {
                val pass = keks.pass
                val keys = BackupWrapKeys.FromKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                GuardedOutput(folder.openOutput(document), check).use { env.engine.write(it, keys) }
                val secret = BackupSecret.WithKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                GuardedInput(folder.openInput(document), check).use { env.engine.verify(it, secret) }
                check()
                if (!temporary.final) document = folder.rename(document, name)
            }
            // The commit point: one write that says "checked, under this final URI". Until it is written, a failure
            // deletes the document; once it is, nothing does, and a run cut short later is completed by the next one.
            env.settings.put(BackupKeys.AUTO_PENDING, BackupKeys.AUTO_PENDING_CHECKED + document)
            return document
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // rethrown: delete only
            withContext(NonCancellable + io) { folder.delete(document) }
            throw e
        }
    }

    /**
     * The document to write: `<name>.tmp`, or [name] itself when the provider cannot rename. Throws
     * [FolderRefusedException] when the folder will not take it.
     */
    private fun createDocument(treeUri: String, name: String): Created = try {
        val temporary = folder.create(treeUri, "$name$TMP")
        if (folder.supportsRename(temporary)) {
            Created(temporary, final = false)
        } else {
            folder.delete(temporary)
            Created(folder.create(treeUri, name), final = true)
        }
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) { // the folder: reported as such
        throw FolderRefusedException(e)
    }

    private class Created(val uri: String, val final: Boolean)

    /**
     * Records a committed backup: listed in [BackupKeys.AUTO_DOCS] first, then the marker goes, then the times, and
     * rotation runs last. Nothing here deletes the new document; if this is cut short, the next run lists it from the
     * checked marker.
     */
    private suspend fun succeeded(env: AutoBackupEnvironment, config: AutoBackupConfig, document: String) {
        val time = now().toString()
        val docs = docsOf(env) + document
        env.settings.put(BackupKeys.AUTO_DOCS, docs.joinToString("\n"))
        env.settings.remove(BackupKeys.AUTO_PENDING)
        env.settings.put(BackupKeys.AUTO_LAST, time)
        env.settings.put(BackupKeys.LAST_BACKUP, time)
        env.settings.remove(BackupKeys.AUTO_ERROR)
        rotate(env, docs, config.keep)
    }

    /**
     * Deletes the oldest documents of the automatic backup beyond [keep]. One that cannot be deleted stays listed but
     * no longer counts, and rotation goes on with the next (review 4b-3/4b-4 #3): a stuck document never stops it
     * for good. The list is saved after every delete, so a run cut short here never forgets a document still in the
     * folder. The newest document is never reached: everything before it would have to be stuck, and then fewer than
     * [keep] count.
     */
    private suspend fun rotate(env: AutoBackupEnvironment, docs: List<String>, keep: Int) {
        val kept = docs.toMutableList()
        var stuck = 0
        while (kept.size - stuck > keep) {
            val oldest = kept[stuck]
            if (withContext(io) { folder.delete(oldest) } == DeleteResult.FAILED) {
                stuck++
            } else {
                kept.removeAt(stuck)
                env.settings.put(BackupKeys.AUTO_DOCS, kept.joinToString("\n"))
            }
        }
    }

    /**
     * A run cut short (deadline, kill) left its document: deleted now, and reported. A document past the commit point
     * (checked marker) is the app's backup: listed if it is not yet and is in the current folder (one of a folder
     * turned off since is left alone, as [AutoBackupSetup] does), never deleted, nothing reported.
     */
    private suspend fun cleanUpEarlierRun(env: AutoBackupEnvironment, config: AutoBackupConfig) {
        val pending = env.settings.get(BackupKeys.AUTO_PENDING) ?: return
        if (pending.startsWith(BackupKeys.AUTO_PENDING_CHECKED)) {
            val checked = pending.removePrefix(BackupKeys.AUTO_PENDING_CHECKED)
            val docs = docsOf(env)
            val here = withContext(io) { folder.contains(config.treeUri, checked) }
            if (here && checked !in docs) env.settings.put(BackupKeys.AUTO_DOCS, (docs + checked).joinToString("\n"))
            env.settings.remove(BackupKeys.AUTO_PENDING)
            return
        }
        withContext(io) { folder.delete(pending) }
        env.settings.remove(BackupKeys.AUTO_PENDING)
        env.settings.put(BackupKeys.AUTO_ERROR, "${now()}|${AutoBackupError.INTERRUPTED.name}")
    }

    private suspend fun failed(env: AutoBackupEnvironment, error: AutoBackupError): Outcome {
        try {
            env.settings.remove(BackupKeys.AUTO_PENDING)
            env.settings.put(BackupKeys.AUTO_ERROR, "${now()}|${error.name}")
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Expired or database error: the marker stays; the next run deletes the document and reports it.
        }
        return Outcome.FAILED
    }

    /** SPEC 7.2: `PrivateDiary-YYYYMMDD-HHmm.pdbak` in the phone's time zone. */
    private fun fileName(): String =
        "PrivateDiary-" + NAME_TIME.format(Instant.ofEpochMilli(now()).atZone(zone())) + ".pdbak"

    private companion object {
        const val TMP = ".tmp"
        val NAME_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
    }
}

private fun ensureActive(job: Job?) {
    if (job != null && !job.isActive) throw CancellationException("The automatic backup was cancelled")
}

private fun ensureBefore(elapsedMs: Long, deadline: Long) {
    if (elapsedMs >= deadline) throw BackupDeadlineException()
}

private fun errorOf(e: Exception): AutoBackupError = when (e) {
    is FolderRefusedException -> AutoBackupError.FOLDER
    is BackupDeadlineException, is SessionLockedException -> AutoBackupError.INTERRUPTED
    is SecurityException -> AutoBackupError.FOLDER
    // What only the user can fix (SPEC 7.1): waits 24 hours instead of trying again at every lock.
    is BackupException.TooLarge, is BackupException.TagTooLong, is BackupException.AttachmentMismatch ->
        AutoBackupError.CONTENT
    else -> AutoBackupError.FAILED
}

private suspend fun docsOf(env: AutoBackupEnvironment): List<String> =
    env.settings.get(BackupKeys.AUTO_DOCS)?.split("\n")?.filter { it.isNotEmpty() }.orEmpty()
