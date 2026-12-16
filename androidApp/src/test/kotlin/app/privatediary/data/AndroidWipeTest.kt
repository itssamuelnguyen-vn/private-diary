package app.privatediary.data

import android.app.Application
import android.app.LocaleManager
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.LocaleList
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import app.privatediary.data.backup.WorkAutoBackupScheduler
import app.privatediary.data.reminder.ReminderNotification
import app.privatediary.data.reminder.ReminderScheduler
import app.privatediary.domain.AutoBackupRunner
import app.privatediary.domain.FakeDocuments
import app.privatediary.domain.PickerGate
import app.privatediary.domain.TempDekVault
import app.privatediary.domain.Watchdog
import app.privatediary.security.SessionManager
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 4.15 "delete all data", outside the diary: no work, no setting, no file, no permission stays behind. */
@RunWith(AndroidJUnit4::class)
class AndroidWipeTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val stores: List<DataStore<Preferences>> = List(4) { MemoryDataStore() }
    private val vault = TempDekVault({ 0L }, Watchdog({ 0L }, { _, _ -> AutoCloseable { } }))
    private val session = SessionManager()
    private val pickers = PickerGate(session, FakeDocuments())
    private val runner = AutoBackupRunner(
        vault, { error("no backup may start") }, NoFolder, Watchdog({ 0L }, { _, _ -> AutoCloseable { } }),
        { 0L }, { 0L }, Dispatchers.IO,
    )
    private val wipe = AndroidWipe(app, stores, vault, runner, pickers)

    /** Never used: no backup runs. */
    private object NoFolder : app.privatediary.domain.BackupFolder by unused()

    @Before
    fun start() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
    }

    private fun work(): List<WorkInfo> = WorkManager.getInstance(app)
        .getWorkInfos(WorkQuery.fromStates(WorkInfo.State.entries)).get()

    @Test
    fun `the automatic backup and the reminder are cancelled, and leave no record`() {
        ReminderScheduler(app).replace(Instant.ofEpochMilli(System.currentTimeMillis() + 3_600_000))
        WorkAutoBackupScheduler(app).schedule()
        val end = System.currentTimeMillis() + 5_000
        while (work().size < 2 && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(2, work().size)
        val dek = ByteArray(32) { 3 } // TEST FIXTURE ONLY — not a real secret
        vault.put(dek)
        runBlocking { wipe.stopWork() }
        assertEquals(emptyList(), work())
        assertTrue(dek.all { it == 0.toByte() }, "the key copy for the automatic backup is still there")
        assertNull(vault.take())
    }

    @Test
    fun `a backup that does not stop in time is not called finished`() {
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val stuck = AutoBackupRunner(
            vault,
            {
                started.complete(Unit)
                runBlocking { release.await() } // a storage provider that hangs
                error("stopped")
            },
            NoFolder, Watchdog({ 0L }, { _, _ -> AutoCloseable { } }), { 0L }, { 0L }, Dispatchers.IO,
        )
        val slow = AndroidWipe(app, stores, vault, stuck, pickers, backupStopMs = 100)
        vault.put(ByteArray(32) { 3 }) // TEST FIXTURE ONLY — not a real secret
        val run = CoroutineScope(Dispatchers.IO).launch { runCatching { stuck.runOnce() } }
        runBlocking {
            started.await()
            assertFailsWith<IOException> { slow.stopWork() }
            release.complete(Unit)
            run.join()
            slow.stopWork()
        }
    }

    @Test
    fun `the files beside the database go too, also when only they are left`() {
        val holder = DatabaseHolder(app, session, fileName = "wipe.db")
        val main = app.getDatabasePath("wipe.db").apply { parentFile?.mkdirs() }
        for (names in listOf(listOf("wipe.db", "wipe.db-wal", "wipe.db-shm"), listOf("wipe.db-wal"))) {
            names.forEach { File(main.parentFile, it).writeText("x") }
            holder.delete()
            assertEquals(emptyList(), names.filter { File(main.parentFile, it).exists() })
        }
    }

    @Test
    fun `settings, cache, folders, notifications and notices go`() {
        runBlocking { stores.forEach { store -> store.edit { it[stringPreferencesKey("theme")] = "dark" } } }
        File(app.cacheDir, "sub").mkdirs()
        File(app.cacheDir, "sub/x").writeText("x")
        val tree = Uri.parse("content://backups/tree/1")
        val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        app.contentResolver.takePersistableUriPermission(tree, both)
        session.open(ByteArray(32) { 1 }, session.lockGeneration()) // TEST FIXTURE ONLY — not a real secret
        pickers.expect(PickerGate.Kind.OPEN) {}
        session.lock()
        ReminderNotification.show(app)
        val locales = app.getSystemService(LocaleManager::class.java)
        locales.applicationLocales = LocaleList.forLanguageTags("en")

        runBlocking { wipe.clear() }

        assertTrue(locales.applicationLocales.isEmpty)

        stores.forEach { assertEquals(emptyPreferences(), runBlocking { it.updateData { p -> p } }) }
        assertEquals(emptyList(), app.cacheDir.listFiles().orEmpty().toList())
        assertEquals(emptyList(), app.contentResolver.persistedUriPermissions)
        val notifications = app.getSystemService(NotificationManager::class.java)
        assertEquals(0, notifications.activeNotifications.size)
        assertNull(notifications.getNotificationChannel(ReminderNotification.CHANNEL))
        assertNull(pickers.takeNotice())
        runBlocking { wipe.clear() } // cut short and run again
    }
}

/** An interface nobody calls in the test. */
private inline fun <reified T : Any> unused(): T = java.lang.reflect.Proxy.newProxyInstance(
    T::class.java.classLoader, arrayOf(T::class.java),
) { _, method, _ -> error("unexpected ${method.name}") } as T

/** Every DataStore the app declares is in the list "delete all data" empties (AppModule.outsideStores). */
class WipeListsEveryStoreTest {
    @Test
    fun `no store is forgotten`() {
        val declared = Regex("""val Context\.(\w+): DataStore<[^>]*>\s+by""")
        val text = File("src").walkTopDown()
            .filter { it.extension == "kt" && "/main/" in it.invariantSeparatorsPath }
            .joinToString("\n") { it.readText() }
        val names = declared.findAll(text).map { it.groupValues[1] }.toSet()
        val byDelegate = Regex("""by\s+preferencesDataStore\(""").findAll(text).count()
        assertTrue(names.size >= 4, "the scan found only $names")
        assertEquals(names.size, byDelegate, "a DataStore is declared in a way this test does not see")
        assertEquals(0, Regex("""getSharedPreferences\(|DataStoreFactory\.create""").findAll(text).count())
        val list = text.substringAfter("private fun outsideStores(").substringBefore("\n\n")
        assertEquals(names, Regex("""context\.(\w+)""").findAll(list).map { it.groupValues[1] }.toSet())
    }
}
