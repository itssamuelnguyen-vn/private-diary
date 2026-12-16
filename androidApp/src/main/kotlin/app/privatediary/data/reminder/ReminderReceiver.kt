package app.privatediary.data.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.privatediary.domain.Reminders
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

/**
 * The phone started, or its clock or time zone changed: plans the reminder again, and nothing else (SPEC 2.4, 4.12).
 * `RECEIVE_BOOT_COMPLETED` exists for this class alone. It never touches the database, the keyfile or a key
 * (ReminderTouchesNoDiaryTest).
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                KoinPlatform.getKoin().get<Reminders>().planAgain()
            } catch (expected: IOException) {
                // The time could not be read: the plan WorkManager kept still stands, and Settings repairs a lost one.
            } finally {
                pending?.finish() // null when called directly, in a test
            }
        }
    }

    companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
