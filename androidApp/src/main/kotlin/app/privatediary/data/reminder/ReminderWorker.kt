package app.privatediary.data.reminder

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.privatediary.domain.Reminders
import java.io.IOException
import org.koin.mp.KoinPlatform

/** Shows the reminder and plans the next one (SPEC 4.12). Runs while the app is locked: no diary, no key. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if (KoinPlatform.getKoin().get<Reminders>().onRun()) ReminderNotification.show(applicationContext)
        Result.success()
    } catch (expected: IOException) {
        Result.retry() // the time could not be read: without another try there would be no next day either
    }
}
