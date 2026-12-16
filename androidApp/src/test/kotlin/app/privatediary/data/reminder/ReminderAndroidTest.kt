package app.privatediary.data.reminder

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.privatediary.MainActivity
import app.privatediary.di.reminderModule
import app.privatediary.domain.Reminders
import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import org.robolectric.Shadows.shadowOf

/**
 * SPEC 2.4, 4.12 on Robolectric: the plan in a real WorkManager, the receiver, and what the notification says. The
 * object graph holds the reminder alone, as [reminderModule] declares it: anything that asked for the database, the
 * keyfile, a key or the session would fail here.
 */
@RunWith(AndroidJUnit4::class)
class ReminderAndroidTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scheduler = ReminderScheduler(app)
    private val soon: Instant = Instant.ofEpochMilli(System.currentTimeMillis() + 3_600_000)

    @Before
    fun start() {
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        startKoin {
            androidContext(app)
            modules(module { reminderModule() })
        }
    }

    @After
    fun stop() {
        scheduler.cancel()
        stopKoin()
    }

    private fun receive(action: String) = ReminderReceiver().onReceive(app, Intent(action))

    /** WorkManager stores a request on a thread of its own: waits until [wanted] is true of the plan. */
    private fun awaitPlan(wanted: (Instant?) -> Boolean): Instant? {
        val end = System.currentTimeMillis() + 5_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle() // a running work ends only once the main thread has run
            val planned = runBlocking { scheduler.planned() }
            if (wanted(planned) || System.currentTimeMillis() > end) return planned
            Thread.sleep(20)
        }
    }

    private fun assertPlanned(at: Instant?) = assertEquals(at, awaitPlan { it == at })

    private fun turnOnThenForgetThePlan() {
        runBlocking { KoinPlatform.getKoin().get<Reminders>().turnOn(LocalTime.of(21, 30)) }
        assertNotNull(awaitPlan { it != null })
        scheduler.cancel()
        assertPlanned(null)
    }

    private fun shown(): List<Notification> =
        shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Test
    fun `there is one plan at a time, and none after cancelling`() {
        assertPlanned(null)
        scheduler.replace(soon)
        assertPlanned(soon)
        scheduler.replace(soon.plusSeconds(60))
        assertPlanned(soon.plusSeconds(60))
        scheduler.cancel()
        assertPlanned(null)
    }

    private fun waiting(): List<WorkInfo> = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWork(ReminderScheduler.WORK_NAME).get().filterNot { it.state.isFinished }

    @Test
    fun `a run that happens twice leaves one reminder waiting, not a chain that is always late`() {
        scheduler.replace(soon)
        assertPlanned(soon)
        repeat(2) { runBlocking { scheduler.planAfterThis(soon.plusSeconds(86_400)) } }
        Thread.sleep(300)
        assertEquals(1, waiting().size)
    }

    @Test
    fun `the work shows the reminder and plans the next day`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val now = ZonedDateTime.now()
        runBlocking { KoinPlatform.getKoin().get<Reminders>().turnOn(now.toLocalTime().minusMinutes(1)) }
        scheduler.replace(Instant.now())
        val end = System.currentTimeMillis() + 10_000
        while (shown().isEmpty() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle() // WorkManager starts a work from the main thread
            Thread.sleep(50)
        }
        assertEquals(1, shown().size, "the work did not show the reminder")
        val next = awaitPlan { it != null && it.isAfter(Instant.now().plusSeconds(60)) }
        assertNotNull(next)
        assertTrue(next.isAfter(Instant.now().plusSeconds(22 * 3_600L)), "not the next day: $next")
    }

    @Test
    fun `after a restart or a clock change the receiver plans again, without the diary`() {
        for (action in ReminderReceiver.ACTIONS) {
            turnOnThenForgetThePlan()
            receive(action)
            assertNotNull(awaitPlan { it != null }, action)
        }
        assertFalse(File(app.noBackupFilesDir, "keyfile.json").exists())
        val databases = app.databaseList().filterNot { it.startsWith("androidx.work") }
        assertEquals(emptyList(), databases, "a database was opened")
        assertTrue(shown().isEmpty(), "the receiver showed something")
    }

    @Test
    fun `the receiver ignores every other message`() {
        turnOnThenForgetThePlan()
        receive(Intent.ACTION_PACKAGE_REPLACED)
        Thread.sleep(200)
        assertNull(runBlocking { scheduler.planned() })
    }

    @Test
    fun `only the reminder hears of a restart, and no other app can call it`() {
        val found = app.packageManager.queryBroadcastReceivers(
            Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(app.packageName),
            PackageManager.MATCH_DISABLED_COMPONENTS,
        ).map { it.activityInfo }
        assertEquals(listOf(ReminderReceiver::class.java.name), found.map { it.name })
        assertFalse(found.single().exported)
    }

    @Test
    fun `the notification says only that it is time to write, and opens the app like its icon`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ReminderNotification.show(app)
        val n = shown().single()
        assertEquals("Time to write in your diary", n.extras.getString(Notification.EXTRA_TITLE))
        assertNull(n.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(NotificationCompat.VISIBILITY_SECRET, n.visibility)
        val channel = app.getSystemService(NotificationManager::class.java)
            .getNotificationChannel(ReminderNotification.CHANNEL)
        assertEquals(Notification.VISIBILITY_SECRET, channel.lockscreenVisibility)
        val opened = shadowOf(n.contentIntent)
        assertTrue(opened.isImmutable)
        val intent = opened.savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertNull(intent.extras)
        assertNull(intent.data)
    }

    @Test
    fun `nothing is shown while Android blocks the notifications of the app`() {
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        ReminderNotification.show(app)
        assertTrue(shown().isEmpty())
        assertFalse(ReminderNotification.isAllowed(app as Context))
    }
}
