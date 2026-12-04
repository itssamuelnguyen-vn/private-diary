package app.privatediary.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import app.privatediary.data.DatabaseHolder
import app.privatediary.data.EntryRepository
import app.privatediary.data.EntryStore
import app.privatediary.data.TagStore
import app.privatediary.data.TagRepository
import app.privatediary.data.installDataLayer
import app.privatediary.domain.AutosaveRegistry
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.DiaryDatabaseFile
import app.privatediary.domain.KeyCrypto
import app.privatediary.domain.KeyfileGateway
import app.privatediary.domain.OnboardingInteractor
import app.privatediary.domain.PasswordGate
import app.privatediary.domain.PasswordPolicy
import app.privatediary.domain.SodiumKeyCrypto
import app.privatediary.domain.StartupCheck
import app.privatediary.domain.StoreKeyfileGateway
import app.privatediary.domain.UnlockInteractor
import app.privatediary.security.AndroidMonotonicClock
import app.privatediary.security.AppLock
import app.privatediary.security.AttemptStore
import app.privatediary.security.BiometricKeys
import app.privatediary.security.DataStoreAttemptStore
import app.privatediary.security.FailedAttempts
import app.privatediary.security.KeystoreKeys
import app.privatediary.security.MonotonicClock
import app.privatediary.security.SessionManager
import app.privatediary.shared.crypto.keyfile.KeyfileStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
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

val appModule = module {
    single { SessionManager() }
    // Phase 2a data layer: autosave flush, then close the database, before the DEK is wiped (SPEC 6.6).
    single { AutosaveRegistry() }
    single { DatabaseHolder(androidContext(), get()).also { installDataLayer(get(), get(), it) } } bind
        DiaryDatabaseFile::class
    single { EntryRepository(get()) } bind EntryStore::class
    single { TagRepository(get()) } bind TagStore::class
    single<MonotonicClock> { AndroidMonotonicClock(androidContext()) }
    single<AttemptStore> { DataStoreAttemptStore(androidContext().unlockAttempts) }
    single { FailedAttempts(get(), get()) }
    // SPEC 6.2: keyfile.json lives in noBackupFilesDir.
    single<KeyfileGateway> { StoreKeyfileGateway(KeyfileStore(androidContext().noBackupFilesDir)) }
    single<KeyCrypto> { SodiumKeyCrypto() }
    single<BiometricKeys> { KeystoreKeys.production() }
    single { PasswordPolicy() }
    single { UnlockInteractor(get(), get(), get(), get()) }
    single { PasswordGate(get(), Dispatchers.Default) }
    single { OnboardingInteractor(get(), get(), get(), get(), get()) }
    // SPEC 3.4: attachments live in noBackupFilesDir/att/.
    single { StartupCheck(get(), get(), File(androidContext().noBackupFilesDir, "att"), get()) }
    single { BiometricInteractor(get(), get(), get(), get(), get()) }
    single { AppLock(get(), get(), get()) }
}
