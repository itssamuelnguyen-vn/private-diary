package app.privatediary

import android.app.Application
import app.privatediary.di.appModule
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
    }
}
