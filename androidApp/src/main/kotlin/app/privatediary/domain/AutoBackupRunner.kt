package app.privatediary.domain

import app.privatediary.security.SessionLockedException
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
import kotlinx.coroutines.withContext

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

/** The deadline passed: the backup stops at its next read or write. */
class BackupDeadlineException : IOException("The automatic backup ran out of time")

/**
 * One automatic backup (SPEC 7.3, phase 4b-4), run by the background work right after a lock:
 *
 * - Takes the temporary DEK from [vault] (none, or past its deadline: nothing to do) and opens the diary with it.
 *   The hard deadline (60 s after the lock) is enforced twice: every read and write of the document checks it, and a
 *   [watchdog] expires the environment (database closed, DEK wiped) at the deadline even if a call hangs.
 * - A document left by a run that was cut short is deleted first ([BackupKeys.AUTO_PENDING]).
 * - Writes `<name>.tmp` in the folder, checks it IN FULL from the document, then renames it (decision H of the 4b
 *   plan); a provider that cannot rename gets the final name directly, and the check still comes before it counts.
 * - Only then rotation: the oldest documents the automatic backup itself made ([BackupKeys.AUTO_DOCS], decision I)
 *   beyond the number to keep are deleted. No other file of the folder is ever touched.
 * - A failure deletes the document and is recorded ([BackupKeys.AUTO_ERROR]); success records the time.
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

    suspend fun runOnce(): Outcome {
        val temp = vault.take() ?: return Outcome.NO_KEY
        val env = try {
            environments.open(temp.dek)
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: wipe only
            temp.dek.wipe()
            throw t
        }
        val timer = watchdog.schedule((temp.deadlineElapsedMs - elapsedMs()).coerceAtLeast(0)) { env.expire() }
        return try {
            env.use { backUp(it, temp.deadlineElapsedMs) }
        } finally {
            timer.close()
        }
    }

    private suspend fun backUp(env: AutoBackupEnvironment, deadline: Long): Outcome {
        val config = AutoBackupConfig.decode(env.settings.get(BackupKeys.AUTO_CONFIG)) ?: return Outcome.OFF
        cleanUpEarlierRun(env)
        return when {
            !AutoBackupTrigger.isDue(env.settings, now()) -> Outcome.NOT_DUE
            else -> when (val keks = env.keks()) {
                is BackupKeks.Ready -> keks.use { write(env, config, it, deadline) }
                is BackupKeks.Missing -> failed(env, AutoBackupError.KEYS_NEEDED)
            }
        }
    }

    private suspend fun write(
        env: AutoBackupEnvironment,
        config: AutoBackupConfig,
        keks: BackupKeks.Ready,
        deadline: Long,
    ): Outcome {
        val job = currentCoroutineContext()[Job]
        val check = {
            ensureActive(job)
            env.checkOpen()
            ensureBefore(elapsedMs(), deadline)
        }
        val name = fileName()
        var document: String? = null
        try {
            val temporary = withContext(io) { createDocument(config.treeUri, name) }
            document = temporary.uri
            env.settings.put(BackupKeys.AUTO_PENDING, temporary.uri)
            val final = withContext(io) {
                val pass = keks.pass
                val keys = BackupWrapKeys.FromKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                GuardedOutput(folder.openOutput(temporary.uri), check).use { env.engine.write(it, keys) }
                val secret = BackupSecret.WithKeks(pass.kek, pass.salt, pass.params, keks.recoveryKek)
                GuardedInput(folder.openInput(temporary.uri), check).use { env.engine.verify(it, secret) }
                check()
                if (temporary.final) temporary.uri else folder.rename(temporary.uri, name).also { document = it }
            }
            succeeded(env, config, final)
            return Outcome.DONE
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // reported or rethrown below
            withContext(NonCancellable + io) { document?.let(folder::delete) }
            if (t is CancellationException) throw t
            return failed(env, if (document == null) AutoBackupError.FOLDER else errorOf(t))
        }
    }

    /** The document to write: `<name>.tmp`, or [name] itself when the provider cannot rename. */
    private fun createDocument(treeUri: String, name: String): Created {
        val temporary = folder.create(treeUri, "$name$TMP")
        if (folder.supportsRename(temporary)) return Created(temporary, final = false)
        folder.delete(temporary)
        return Created(folder.create(treeUri, name), final = true)
    }

    private class Created(val uri: String, val final: Boolean)

    private suspend fun succeeded(env: AutoBackupEnvironment, config: AutoBackupConfig, document: String) {
        val time = now().toString()
        val docs = docsOf(env) + document
        env.settings.put(BackupKeys.AUTO_DOCS, docs.joinToString("\n"))
        env.settings.put(BackupKeys.AUTO_LAST, time)
        env.settings.put(BackupKeys.LAST_BACKUP, time)
        env.settings.remove(BackupKeys.AUTO_ERROR)
        env.settings.remove(BackupKeys.AUTO_PENDING)
        rotate(env, docs, config.keep)
    }

    /** Deletes the oldest documents of the automatic backup beyond [keep]; one that cannot be deleted stays listed. */
    private suspend fun rotate(env: AutoBackupEnvironment, docs: List<String>, keep: Int) {
        val kept = docs.toMutableList()
        while (kept.size > keep) {
            val oldest = kept.first()
            if (withContext(io) { folder.delete(oldest) } == DeleteResult.FAILED) break
            kept.removeAt(0)
        }
        if (kept.size != docs.size) env.settings.put(BackupKeys.AUTO_DOCS, kept.joinToString("\n"))
    }

    /** A run cut short (deadline, kill) left its document: deleted now, and reported. */
    private suspend fun cleanUpEarlierRun(env: AutoBackupEnvironment) {
        val pending = env.settings.get(BackupKeys.AUTO_PENDING) ?: return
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

private fun errorOf(t: Throwable): AutoBackupError = when (t) {
    is BackupDeadlineException, is SessionLockedException -> AutoBackupError.INTERRUPTED
    is SecurityException -> AutoBackupError.FOLDER
    else -> AutoBackupError.FAILED
}

private suspend fun docsOf(env: AutoBackupEnvironment): List<String> =
    env.settings.get(BackupKeys.AUTO_DOCS)?.split("\n")?.filter { it.isNotEmpty() }.orEmpty()
