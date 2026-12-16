package app.privatediary.data

import android.app.LocaleManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.LocaleList
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.work.WorkManager
import androidx.work.await
import app.privatediary.data.reminder.ReminderNotification
import app.privatediary.domain.AutoBackupRunner
import app.privatediary.domain.OutsideData
import app.privatediary.domain.PickerGate
import app.privatediary.domain.TempDekVault
import java.io.IOException

/**
 * Everything the app keeps outside the keyfile, the database and the photos (SPEC 3.5, 4.15): the background work, the
 * [stores] (every DataStore of the app: AppModule, checked by WipeListsEveryStoreTest), the cache, the folders it may
 * write to, its notification and its language. What Android does not let an app take back by itself stays: the
 * permission to show notifications.
 */
class AndroidWipe(
    private val context: Context,
    private val stores: List<DataStore<Preferences>>,
    private val vault: TempDekVault,
    private val autoBackup: AutoBackupRunner,
    private val pickers: PickerGate,
    private val backupStopMs: Long = BACKUP_STOP_MS,
) : OutsideData {
    override fun dropCache() {
        context.cacheDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
    }

    override suspend fun stopWork() {
        // The lock just before may have handed a key copy to an automatic backup: it must not run any more.
        vault.drop()
        val work = WorkManager.getInstance(context)
        work.cancelAllWork().await()
        // Not finished while one still runs: it would lose the folder before it has removed its unfinished document.
        // One that hangs in a storage provider ends at its own deadline, and the user can try again.
        if (!autoBackup.awaitIdle(backupStopMs)) throw IOException("The automatic backup did not stop")
        work.pruneWork().await()
    }

    override suspend fun clear() {
        stores.forEach { store -> store.edit { it.clear() } }
        dropCache()
        if (context.cacheDir.listFiles().orEmpty().isNotEmpty()) throw IOException("Cache not deleted")
        val resolver = context.contentResolver
        resolver.persistedUriPermissions.toList().forEach { kept ->
            val read = if (kept.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0
            val write = if (kept.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
            resolver.releasePersistableUriPermission(kept.uri, read or write)
        }
        context.getSystemService(NotificationManager::class.java).run {
            cancelAll()
            deleteNotificationChannel(ReminderNotification.CHANNEL)
        }
        pickers.takeNotice() // may name a backup file
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
        }
    }

    private companion object {
        const val BACKUP_STOP_MS = 10_000L
    }
}
