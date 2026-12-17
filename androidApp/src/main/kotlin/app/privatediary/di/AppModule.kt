package app.privatediary.di

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import app.privatediary.data.AndroidWipe
import app.privatediary.data.DatabaseHolder
import app.privatediary.data.EntryRepository
import app.privatediary.data.EntryStore
import app.privatediary.data.PhotoRepository
import app.privatediary.data.Uuid7
import app.privatediary.data.photo.AndroidPhotoCodec
import app.privatediary.data.photo.ContentPhotoSource
import app.privatediary.data.photo.PhotoCache
import app.privatediary.data.photo.PhotoImages
import app.privatediary.data.photo.drop
import app.privatediary.domain.AddPhotos
import app.privatediary.domain.EntryPhotos
import app.privatediary.domain.PhotoActions
import app.privatediary.domain.PhotoStore
import app.privatediary.domain.RemovePhoto
import app.privatediary.shared.crypto.Sha256
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.data.InsightsRepository
import app.privatediary.data.InsightsStore
import app.privatediary.data.LockSettings
import app.privatediary.data.SecureSettings
import app.privatediary.data.TagStore
import app.privatediary.data.DisplaySettingsStore
import app.privatediary.data.TemplateRepository
import app.privatediary.data.TemplateStore
import app.privatediary.data.reminder.ReminderScheduler
import app.privatediary.data.reminder.ReminderStore
import app.privatediary.domain.Reminders
import app.privatediary.data.TagRepository
import app.privatediary.data.installDataLayer
import app.privatediary.data.backup.AndroidBackupEngine
import app.privatediary.data.backup.AndroidAutoBackupEnvironments
import app.privatediary.data.backup.AndroidDisplayOutside
import app.privatediary.data.backup.AndroidRestoreReader
import app.privatediary.data.backup.SafBackupFolder
import app.privatediary.data.backup.ThreadTicker
import app.privatediary.data.backup.WorkAutoBackupScheduler
import app.privatediary.data.backup.AttachmentFiles
import app.privatediary.data.backup.BackupSettingsSource
import app.privatediary.data.backup.RoomRestoreTransactions
import app.privatediary.data.backup.RoomBackupSource
import app.privatediary.data.backup.SafBackupDocuments
import app.privatediary.data.export.MarkdownZip
import app.privatediary.data.export.RoomExportSource
import app.privatediary.domain.AutoBackupRunner
import app.privatediary.domain.AutoBackupScheduler
import app.privatediary.domain.AutoBackupSetup
import app.privatediary.domain.AutoBackupTrigger
import app.privatediary.domain.BackupDocuments
import app.privatediary.domain.PickerGate
import app.privatediary.domain.ImportPackage
import app.privatediary.data.transfer.AndroidPackageImportReader
import app.privatediary.data.transfer.StatFsFreeSpace
import app.privatediary.domain.BackupFolder
import app.privatediary.domain.TempDekVault
import app.privatediary.domain.Watchdog
import app.privatediary.domain.BackupEngine
import app.privatediary.domain.ManualBackup
import app.privatediary.domain.VerifyBackup
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.DiaryDatabaseFile
import app.privatediary.domain.FailureWipe
import app.privatediary.domain.KekCopyKeeper
import app.privatediary.domain.KekSealing
import app.privatediary.domain.KeyCrypto
import app.privatediary.domain.KeyfileGateway
import app.privatediary.domain.NewRecoveryKey
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.domain.OutsideData
import app.privatediary.domain.BackupPasswordTries
import app.privatediary.domain.DisplayOutside
import app.privatediary.domain.ExportMarkdown
import app.privatediary.domain.IncomingPackage
import app.privatediary.domain.PasswordGate
import app.privatediary.domain.Restore
import app.privatediary.domain.PasswordPolicy
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.domain.SodiumKekSealing
import app.privatediary.domain.SodiumKeyCrypto
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.StoreKeyfileGateway
import app.privatediary.domain.UnlockInteractor
import app.privatediary.domain.WipeDiary
import app.privatediary.domain.WipeMarker
import app.privatediary.security.AndroidMonotonicClock
import app.privatediary.security.AppLock
import app.privatediary.security.AttemptStore
import app.privatediary.security.BiometricKeys
import app.privatediary.security.DataStoreAttemptStore
import app.privatediary.security.FailedAttempts
import app.privatediary.security.KeystoreKeys
import app.privatediary.security.MonotonicClock
import app.privatediary.security.SensitiveClipboard
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import app.privatediary.ui.theme.ThemePreferenceStore
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * Failure counter and lockout anchor (SPEC 4.2). Not sensitive: holds no secret and no diary information. An unreadable
 * file is replaced by a lockout, never by "no failures" (review finding 9).
 */
private val Context.unlockAttempts: DataStore<Preferences> by preferencesDataStore(
    name = "unlock_attempts",
    corruptionHandler = DataStoreAttemptStore.corruptionHandler(),
)

/**
 * Display settings readable before unlock (SPEC 3.5, 4.15): only the theme choice. Not sensitive; a corrupt file
 * simply reads as "follow the system".
 */
private val Context.uiSettings: DataStore<Preferences> by preferencesDataStore(
    name = "ui_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** The time of the reminder and nothing else (SPEC 3.5, 4.12); a corrupt file reads as "no reminder". */
private val Context.reminder: DataStore<Preferences> by preferencesDataStore(
    name = "reminder",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Auto-lock time and "delete everything after 20 wrong passwords" (SPEC 3.5); a corrupt file reads as the defaults. */
private val Context.lockSettings: DataStore<Preferences> by preferencesDataStore(
    name = "lock_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Every DataStore of the app, for "delete all data" (SPEC 4.15); WipeListsEveryStoreTest keeps it complete. */
private fun outsideStores(context: Context): List<DataStore<Preferences>> =
    listOf(context.unlockAttempts, context.uiSettings, context.reminder, context.lockSettings)

/** Koin name of the app-wide background scope. */
const val BACKGROUND_SCOPE = "background"

val appModule = module {
    single { SessionManager() }
    // SPEC 9.1: what the app copies is marked sensitive and cleared after 60 s or at the lock.
    single {
        val manager = checkNotNull(androidContext().getSystemService(ClipboardManager::class.java))
        SensitiveClipboard(manager, get(named(BACKGROUND_SCOPE)), SystemClock::elapsedRealtime)
            .also { clipboard -> get<SessionManager>().addLockListener(clipboard::onLock) }
    }
    // Phase 2a data layer: autosave flush, then close the database, before the DEK is wiped (SPEC 6.6).
    single { AutosaveRegistry() }
    single {
        // SPEC 3.4: attachments live in noBackupFilesDir/att/; orphans are swept when the database opens.
        DatabaseHolder(androidContext(), get(), attachmentsDir = attachmentsDir(androidContext()))
            .also { installDataLayer(get(), get(), it) }
    } bind
        DiaryDatabaseFile::class
    single { EntryRepository(get()) } bind EntryStore::class
    single { TagRepository(get()) } bind TagStore::class
    single<InsightsStore> { InsightsRepository(get()) }
    single<TemplateStore> { TemplateRepository(get()) }
    single { DisplaySettingsStore(get()).also { store -> get<SessionManager>().addLockListener(store::clear) } }
    reminderModule()
    single<MonotonicClock> { AndroidMonotonicClock(androidContext()) }
    single<AttemptStore> { DataStoreAttemptStore(androidContext().unlockAttempts) }
    single { FailedAttempts(get(), get()) }
    single { ThemePreferenceStore(androidContext().uiSettings) }
    // SPEC 6.2: keyfile.json lives in noBackupFilesDir.
    single<KeyfileGateway> { StoreKeyfileGateway(KeyfileStore(androidContext().noBackupFilesDir)) }
    single<KeyCrypto> { SodiumKeyCrypto() }
    single<BiometricKeys> { KeystoreKeys.production() }
    single { PasswordPolicy() }
    // Background work that outlives a screen (keeping the KEK copies of SPEC 7.3); never GlobalScope.
    single(named(BACKGROUND_SCOPE)) { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    single<SecureSettingsStore> { SecureSettings(get()) }
    single<KekSealing> { SodiumKekSealing() }
    single { KekCopyKeeper(get(), get(), get(), get(), get(named(BACKGROUND_SCOPE)), Dispatchers.IO) }
    single { UnlockInteractor(get(), get(), get(), get(), get(), failureWipe = get()) }
    single { NewRecoveryKey(get(), get(), get(), get(), get()) }
    single { PasswordGate(get(), Dispatchers.Default) }
    single { OnboardingInteractor(get(), get(), get(), get(), get(), get()) }
    // Phase 4b-2: manual backup and "check a backup file" (SPEC 7.3, 7.4).
    single { AttachmentFiles(attachmentsDir(androidContext())) }
    single<BackupEngine> {
        val holder: DatabaseHolder = get()
        val files: AttachmentFiles = get()
        val version = appVersion(androidContext())
        val display = BackupSettingsSource(get(), get())
        AndroidBackupEngine({ RoomBackupSource(holder, files, version, System::currentTimeMillis, display) })
    }
    single<DisplayOutside> { AndroidDisplayOutside(androidContext(), get()) }
    single<BackupDocuments> { SafBackupDocuments(androidContext().contentResolver) }
    // SPEC 7.3: pickers across an auto-lock (fix/autolock-during-picker).
    single { PickerGate(get(), get()) }
    // Phase 3f-2: a package from another app, until the import screen takes it.
    single { IncomingPackage(get()) }
    single { ManualBackup(get(), get(), get(), get(), get(), get(), Dispatchers.IO) }
    // Reads the whole file inside the gate: on the IO pool, with the lock screen's attempt count (SPEC 4.2).
    single { VerifyBackup(get(), get(), get(), PasswordGate(get(), Dispatchers.IO), Dispatchers.IO) }
    // Phase 4b-3: restore (SPEC 7.5), password tries counted like "check a backup file".
    single {
        Restore(
            AndroidRestoreReader(),
            get(),
            RoomRestoreTransactions(get()),
            get<AttachmentFiles>(),
            get(),
            BackupPasswordTries(get(), get(), PasswordGate(get(), Dispatchers.IO), Dispatchers.IO),
            get(),
            Dispatchers.IO,
            showSettings = showRestoredSettings(get(), get()),
        )
    }
    // Phase 3e-2: "Export as Markdown" (SPEC 4.5, 4.15).
    single {
        val source = RoomExportSource(get(), get())
        ExportMarkdown(source, MarkdownZip(), get(), get(), get(), Dispatchers.IO)
    }
    // Phase 5d: import a transfer package (SPEC 5.4), written like a restore.
    single {
        ImportPackage(
            AndroidPackageImportReader(),
            get(),
            RoomRestoreTransactions(get()),
            get<AttachmentFiles>(),
            get(),
            get(),
            StatFsFreeSpace(androidContext().noBackupFilesDir),
            Dispatchers.IO,
        )
    }
    single { WipeMarker(androidContext().noBackupFilesDir) }
    single { StartupCheck(get(), get(), attachmentsDir(androidContext()), get(), get()) }
    wipeModule()
    // Phase 4b-4: automatic backup right after a lock (SPEC 7.3). The DEK copy lives only in TempDekVault's memory.
    // The deadline is measured on elapsed realtime, deep sleep included (review 4b-3/4b-4 #2).
    single { Watchdog(SystemClock::elapsedRealtime, ThreadTicker()) }
    single { TempDekVault(SystemClock::elapsedRealtime, get()) }
    single<AutoBackupScheduler> { WorkAutoBackupScheduler(androidContext()) }
    single {
        AutoBackupTrigger(get(), get(), get(), System::currentTimeMillis).also { trigger ->
            val session: SessionManager = get()
            session.addSaveStep { trigger.checkDue() }
            session.addHandOffStep(trigger::handOff)
        }
    }
    single<BackupFolder> {
        val resolver = androidContext().contentResolver
        SafBackupFolder(resolver, SafBackupDocuments(resolver))
    }
    single {
        AutoBackupRunner(
            get(),
            AndroidAutoBackupEnvironments(
                androidContext(),
                get(),
                attachmentsDir(androidContext()),
                appVersion(androidContext()),
                get(),
            ),
            get(),
            get(),
            SystemClock::elapsedRealtime,
            System::currentTimeMillis,
            Dispatchers.IO,
        )
    }
    single { AutoBackupSetup(get(), get(), System::currentTimeMillis) }
    single { BiometricInteractor(get(), get(), get(), get(), get()) }
    single { LockSettings(androidContext().lockSettings) }
    single { AppLock(get(), get(), get(), get<LockSettings>().timeoutSec) }
    photoModule()
}

/** SPEC 7.5: the settings a restore brought apply at once. */
private fun showRestoredSettings(
    display: DisplaySettingsStore,
    outside: DisplayOutside,
): suspend (Map<String, String>) -> Unit = {
    outside.apply(it) // first: the others are read again at the next unlock anyway
    display.load()
}

/** "Delete all data" and the same after 20 wrong passwords (SPEC 4.2, 4.15). */
private fun Module.wipeModule() {
    single<OutsideData> { AndroidWipe(androidContext(), outsideStores(androidContext()), get(), get(), get()) }
    single { WipeDiary(get(), get(), get(), get(), get(), get(), get(named(BACKGROUND_SCOPE))) }
    single {
        val settings: LockSettings = get()
        val attempts: FailedAttempts = get()
        val wipe: WipeDiary = get()
        FailureWipe({ settings.wipeAfterFailures.first() }, attempts::failures, wipe::afterTooManyFailures)
    }
}

/** Phase 3a: photos in entries (SPEC 4.4, 4.5, 6.6). Decoded images live only in the RAM cache, cleared on lock. */
private fun Module.photoModule() {
    single { PhotoRepository(get<DatabaseHolder>()) } bind PhotoStore::class
    single { AndroidPhotoCodec() }
    single {
        val session: SessionManager = get()
        val main = Handler(Looper.getMainLooper())
        // Released bitmaps are erased and recycled on the main thread, where the screens draw them.
        PhotoCache<Bitmap>(session, photoCacheBytes(), { it.allocationByteCount.toLong() }) { dropped ->
            main.post { dropped.forEach(Bitmap::drop) }
        }.also { cache ->
            session.addLockListener(cache::clear)
            session.addCloseStep(cache::clear)
        }
    }
    single {
        val files: AttachmentFiles = get()
        val codec: AndroidPhotoCodec = get()
        PhotoImages<Bitmap>(get(), files::read, codec::decode, get(), Dispatchers.IO)
    }
    single<PhotoLoader> {
        val images: PhotoImages<Bitmap> = get()
        PhotoLoader { id, maxEdge -> images.load(id, maxEdge) }
    }
    single {
        val sha256 = Sha256()
        AddPhotos(
            get(),
            get(),
            get<AttachmentFiles>(),
            get<AndroidPhotoCodec>(),
            ContentPhotoSource(androidContext().contentResolver),
            sha256Hex = { bytes -> sha256.hash(bytes).joinToString("") { "%02x".format(it) } },
            newId = { Uuid7.generate() },
            clock = System::currentTimeMillis,
            io = Dispatchers.IO,
        )
    }
    single { RemovePhoto(get(), get<AttachmentFiles>(), get<PhotoImages<Bitmap>>()::forget) }
    single<PhotoActions> { EntryPhotos(get(), get(), get()) }
}

/** The RAM cache of decoded photos: an eighth of the heap, at most 64 MiB (a 2560 px photo is about 20 MB). */
private fun photoCacheBytes(): Long = minOf(Runtime.getRuntime().maxMemory() / HEAP_SHARE, MAX_PHOTO_CACHE_BYTES)

private const val HEAP_SHARE = 8
private const val MAX_PHOTO_CACHE_BYTES = 64L * 1024 * 1024

/**
 * The daily reminder (SPEC 4.12). On its own, and needing nothing of the rest of the app: it runs while the app is
 * locked and after a restart, where nothing of the diary may be touched (ReminderTouchesNoDiaryTest).
 */
internal fun Module.reminderModule() {
    single { Reminders(ReminderStore(androidContext().reminder), ReminderScheduler(androidContext())) }
}

/** SPEC 3.4: the encrypted attachment files, `noBackupFilesDir/att/`. */
private fun attachmentsDir(context: Context) = File(context.noBackupFilesDir, "att")

/** The app's version name, written into backups (`app_version`, SPEC 7.1). */
private fun appVersion(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
