package app.privatediary

import android.app.Application
import app.privatediary.di.appModule
import app.privatediary.domain.AutoBackupTrigger
import app.privatediary.security.AppLock
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

class PrivateDiaryApp : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@PrivateDiaryApp)
            modules(appModule)
        }
        // SPEC 6.6: lock on screen off and after the background timeout, for the whole process.
        GlobalContext.get().get<AppLock>().register(this)
        // SPEC 7.3: at every lock, an automatic backup that is due gets a temporary copy of the DEK (phase 4b-4).
        GlobalContext.get().get<AutoBackupTrigger>()
    }
}
