package app.privatediary

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.IncomingPackage
import app.privatediary.security.SessionManager
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * SPEC 5.4, 9.1 (phase 3f-2): what another app may hand over, and that MainActivity gets the right to read it but is
 * otherwise started as the launcher does.
 */
@RunWith(AndroidJUnit4::class)
class ReceivePackageActivityTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val incoming = IncomingPackage(SessionManager())
    private val file = Uri.parse("content://org.telegram.messenger.provider/files/a.pdpkg")

    @Before
    fun setUp() {
        startKoin { modules(module { single { incoming } }) }
    }

    @After
    fun tearDown() = stopKoin()

    /** Sends [intent]; the Intent the app was opened with, or null. */
    private fun send(intent: Intent): Intent? {
        val activity = Robolectric.buildActivity(ReceivePackageActivity::class.java, intent).create().get()
        assertTrue(activity.isFinishing, "an Activity that draws nothing must be gone at once")
        return shadowOf(activity).nextStartedActivity
    }

    private fun view(uri: Uri?) = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")

    private fun share(vararg uris: Uri) = Intent(Intent.ACTION_SEND).setType("application/octet-stream").apply {
        clipData = ClipData.newRawUri("", uris.first()).also { clip ->
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        }
    }

    @Test
    fun aFileOpenedOrSharedGoesToTheAppWithTheRightToReadIt() {
        for (intent in listOf(view(file), share(file))) {
            val started = checkNotNull(send(intent))
            assertEquals(file.toString(), incoming.take())
            assertEquals(MainActivity::class.java.name, started.component?.className)
            assertEquals(file, started.clipData?.getItemAt(0)?.uri)
            assertTrue(started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, started.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    @Test
    fun theAppIsOpenedAsTheLauncherDoesSoThatThereIsOnlyOneOfIt() {
        val started = checkNotNull(send(view(file)))
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClass(app, MainActivity::class.java)
        assertTrue(started.filterEquals(launcher), "Android would keep a second MainActivity for it")
        val reuse = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        assertEquals(reuse, started.flags and reuse)
        assertNull(started.extras, "nothing of another app is passed on")
    }

    @Test
    fun anythingElseIsDropped() {
        val refused = listOf(
            view(Uri.parse("file:///data/data/app.privatediary/no_backup/keyfile.json")),
            view(Uri.parse("https://example.com/a.pdpkg")),
            view(Uri.parse("content:///a")),
            view(Uri.parse("content://${app.packageName}.androidx-startup/a")),
            view(Uri.parse("content://0@${app.packageName}.androidx-startup/a")),
            view(null),
            share(file, file),
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, file),
            Intent(Intent.ACTION_MAIN).setData(file),
        )
        for (intent in refused) {
            assertNull(send(intent), "opened for $intent")
            assertNull(incoming.take(), "kept $intent")
        }
    }

    @Test
    fun onlyTwoActivitiesOfTheAppCanBeStartedByOthers() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES)
        val ours = info.activities.orEmpty().filter { it.exported && it.name.startsWith("app.privatediary.") }
        val expected = setOf(MainActivity::class.java.name, ReceivePackageActivity::class.java.name)
        assertEquals(expected, ours.map { it.name }.toSet())
    }
}
