package app.privatediary.data.backup

import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.privatediary.data.DatabaseHolder
import app.privatediary.data.SecureSettings
import app.privatediary.domain.AutoBackupEnvironment
import app.privatediary.domain.AutoBackupEnvironments
import app.privatediary.domain.AutoBackupRunner
import app.privatediary.domain.AutoBackupScheduler
import app.privatediary.domain.BackupEngine
import app.privatediary.domain.BackupFolder
import app.privatediary.domain.BackupKeks
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.KeyfileGateway
import app.privatediary.domain.DisplayOutside
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.domain.SodiumKekSealing
import app.privatediary.domain.Ticker
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.wipe
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.koin.mp.KoinPlatform

/** [BackupFolder] over a tree the user granted with `ACTION_OPEN_DOCUMENT_TREE` (persistable permission). */
class SafBackupFolder(private val resolver: ContentResolver, private val documents: SafBackupDocuments) :
    BackupFolder, app.privatediary.domain.BackupDocuments by documents {
    override fun create(treeUri: String, name: String): String {
        val tree = treeUri.toUri()
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(resolver, parent, MIME, name)?.toString()
            ?: throw IOException("Document not created")
    }

    override fun supportsRename(documentUri: String): Boolean = try {
        val columns = arrayOf(DocumentsContract.Document.COLUMN_FLAGS)
        resolver.query(documentUri.toUri(), columns, null, null, null)?.use { c ->
            c.moveToFirst() && c.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0
        } ?: false
    } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
        // Boundary with the provider: when in doubt, write the final name directly (still checked first).
        false
    }

    override fun folderName(treeUri: String): String? {
        val tree = treeUri.toUri()
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return displayName(root.toString())
    }

    override fun contains(treeUri: String, documentUri: String): Boolean = try {
        val tree = treeUri.toUri()
        val document = documentUri.toUri()
        document.authority == tree.authority &&
            DocumentsContract.getTreeDocumentId(document) == DocumentsContract.getTreeDocumentId(tree)
    } catch (expected: IllegalArgumentException) {
        false // not a document of a tree
    }

    override fun rename(documentUri: String, name: String): String =
        DocumentsContract.renameDocument(resolver, documentUri.toUri(), name)?.toString()
            ?: throw FileNotFoundException("Document not renamed")

    private companion object {
        const val MIME = "application/octet-stream"
    }
}

/**
 * The diary opened with the temporary DEK (SPEC 7.3, phase 4b-4): its own [SessionManager] and its own connection
 * to the same database file, separate from the app's locked session. No orphan sweep. It writes settings_secure,
 * and opening the database runs the usual trash purge (entries past their 30 days), as any open does (review
 * 4b-3/4b-4 #13b). Closing it (or [AutoBackupEnvironment.expire]) locks that session: the database closes, the DEK
 * is wiped.
 */
class AndroidAutoBackupEnvironments(
    private val context: Context,
    private val keyfiles: KeyfileGateway,
    private val attachmentsDir: File,
    private val appVersion: String,
    private val display: DisplayOutside,
    private val fileName: String = DatabaseHolder.FILE_NAME,
) : AutoBackupEnvironments {
    override fun open(dek: ByteArray): AutoBackupEnvironment {
        val session = SessionManager()
        if (!session.open(dek, session.lockGeneration())) {
            dek.wipe()
            throw IllegalStateException("Temporary session not opened")
        }
        val holder = DatabaseHolder(context, session, fileName = fileName)
        session.addCloseStep { holder.close() }
        return Environment(session, holder)
    }

    private inner class Environment(private val session: SessionManager, holder: DatabaseHolder) :
        AutoBackupEnvironment {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        override val settings: SecureSettingsStore = SecureSettings(holder)
        override val engine: BackupEngine = AndroidBackupEngine({
            RoomBackupSource(
                holder,
                AttachmentFiles(attachmentsDir),
                appVersion,
                System::currentTimeMillis,
                BackupSettingsSource(settings, display),
            )
        })
        private val keeper = KekCopyKeeper(settings, SodiumKekSealing(), session, keyfiles, scope, Dispatchers.IO)

        override suspend fun keks(): BackupKeks = keeper.forBackup()

        override fun checkOpen() {
            session.withDek { } // throws SessionLockedException once locked
        }

        override fun expire() = session.lock()

        override fun close() {
            session.lock()
            session.awaitCleanup(CLOSE_WAIT_MS)
            scope.cancel()
        }
    }

    private companion object {
        const val CLOSE_WAIT_MS = 5_000L
    }
}

/**
 * The ticks of the temporary DEK's deadline ([app.privatediary.domain.Watchdog]): one daemon thread. Its delays count
 * awake time only (`System.nanoTime`), so it does not tick in deep sleep; the watchdog compares each tick with
 * `SystemClock.elapsedRealtime`, which does count it.
 */
class ThreadTicker : Ticker {
    private val timer = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "auto-backup-deadline").apply { isDaemon = true }
    }

    override fun every(periodMs: Long, tick: () -> Unit): AutoCloseable {
        val future = timer.scheduleWithFixedDelay(tick, periodMs, periodMs, TimeUnit.MILLISECONDS)
        return AutoCloseable { future.cancel(false) }
    }
}

/**
 * Starts [AutoBackupWorker] right away: expedited from Android 12 (API 31; below, expedited work would need a
 * foreground notification, so it runs as ordinary work and may start after the deadline, then does nothing). Queued
 * after a run still going, never replacing it.
 */
class WorkAutoBackupScheduler(private val context: Context) : AutoBackupScheduler {
    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<AutoBackupWorker>().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
        }.build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "auto-backup"
    }
}

/**
 * The automatic backup work (SPEC 7.3). It carries no data: the temporary DEK is only in this process's memory, so a
 * run in a new process (after a kill) finds none and ends at once.
 */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            KoinPlatform.getKoin().get<AutoBackupRunner>().runOnce()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
            // Boundary of background work: the DEK is wiped by the runner; the next lock tries again. Never logged.
        }
        return Result.success() // never retried: a retry would find no DEK
    }
}
