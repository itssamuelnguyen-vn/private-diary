package app.privatediary.data.reminder

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.privatediary.domain.Reminders
import java.time.Instant
import org.koin.mp.KoinPlatform

/** Shows the reminder and plans the next one (SPEC 4.12). Runs while the app is locked: no diary, no key. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val due = Instant.ofEpochMilli(inputData.getLong(DUE_AT, 0))
        if (KoinPlatform.getKoin().get<Reminders>().onRun(due)) ReminderNotification.show(applicationContext)
        return Result.success()
    }

    companion object {
        const val DUE_AT = "due_at"
    }
}
