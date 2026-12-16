package app.privatediary.data.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.privatediary.MainActivity
import app.privatediary.R

/**
 * The reminder's notification (SPEC 4.12): always the same neutral words, which say nothing about the diary or about
 * whether something was written. Hidden on the phone's lock screen. A tap does what the launcher icon does: it opens
 * the app, on its own lock screen when it is locked, and carries nothing.
 */
object ReminderNotification {
    const val CHANNEL = "reminder"
    const val ID = 1

    /** False when the user or Android blocks the app's notifications, or this kind of them. */
    fun isAllowed(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        val channel = manager.getNotificationChannel(CHANNEL)
        return manager.areNotificationsEnabled() &&
            (channel == null || channel.importance != NotificationManager.IMPORTANCE_NONE)
    }

    fun show(context: Context) {
        if (!isAllowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.reminder_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { lockscreenVisibility = NotificationCompat.VISIBILITY_SECRET },
        )
        manager.notify(ID, build(context))
    }

    private fun build(context: Context) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.reminder_text))
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setAutoCancel(true)
        .setContentIntent(open(context))
        .build()

    /** The same intent as the launcher icon, so it brings back the app as it is, or starts it. */
    private fun open(context: Context): PendingIntent {
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE)
    }
}
