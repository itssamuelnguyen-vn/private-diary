package app.privatediary.data.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.privatediary.R
import app.privatediary.TestApp
import app.privatediary.domain.Reminders
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/** Phase 3d on the phone (SPEC 2.4, 4.12): the reminder in the app's own WorkManager, and what Android makes of it. */
@RunWith(AndroidJUnit4::class)
class ReminderInstrumentedTest {
    private val context = TestApp.context
    private val scheduler = ReminderScheduler(context)
    private val manager = context.getSystemService(NotificationManager::class.java)

    @After
    fun turnOff() {
        runBlocking { TestApp.get<Reminders>().turnOff() }
        manager.cancel(ReminderNotification.ID)
    }

    private fun planned() = runBlocking { scheduler.planned() }

    @Test
    fun turningItOnPlansOneReminderAndOffRemovesIt() {
        runBlocking { TestApp.get<Reminders>().turnOn(LocalTime.of(3, 0)) }
        assertTrue(TestApp.waitUntil(5_000) { planned() != null })
        runBlocking { TestApp.get<Reminders>().turnOff() }
        assertTrue(TestApp.waitUntil(5_000) { planned() == null })
    }

    @Test
    fun onlyTheReminderHearsOfARestart() {
        val found = context.packageManager.queryBroadcastReceivers(
            Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(context.packageName),
            PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        assertEquals(listOf(ReminderReceiver::class.java.name), found.map { it.activityInfo.name })
    }

    @Test
    fun theNotificationIsNeutralAndSecret() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        ReminderNotification.show(context)
        assertTrue(TestApp.waitUntil(5_000) { manager.activeNotifications.any { it.id == ReminderNotification.ID } })
        val shown = assertNotNull(manager.activeNotifications.find { it.id == ReminderNotification.ID }).notification
        assertEquals(context.getString(R.string.reminder_text), shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(NotificationCompat.VISIBILITY_SECRET, shown.visibility)
    }
}
