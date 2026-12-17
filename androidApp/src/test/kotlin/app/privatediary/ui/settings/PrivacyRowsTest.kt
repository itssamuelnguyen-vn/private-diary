package app.privatediary.ui.settings

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.database.sqlite.SQLiteException
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.domain.FakeSecureSettings
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.ui.Themed
import app.privatediary.ui.UiTags
import app.privatediary.ui.awaitIdleUntil
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** SPEC 4.15, 9.1 (T3): the warning about accessibility services of other apps, and the Private Space advice. */
@RunWith(AndroidJUnit4::class)
class PrivacyRowsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val settings = FakeSecureSettings()

    private fun service(app: String, label: String, flags: Int = 0): AccessibilityServiceInfo {
        val info = ServiceInfo().apply {
            packageName = app
            name = "$app.Reader"
            nonLocalizedLabel = label
            applicationInfo = ApplicationInfo().also {
                it.packageName = app
                it.flags = flags
            }
        }
        // Both are set by the system only.
        return AccessibilityServiceInfo().also {
            ReflectionHelpers.setField(it, "mComponentName", ComponentName(app, info.name))
            ReflectionHelpers.setField(it, "mResolveInfo", ResolveInfo().apply { serviceInfo = info })
        }
    }

    private val helper = service("com.example.helper", "Helper")
    private val tapper = service("com.example.tapper", "Tapper")
    private val talkBack = service("com.google.talkback", "TalkBack", ApplicationInfo.FLAG_SYSTEM)
    private val updated = service("com.google.access", "Access", ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)

    private fun turnOn(vararg services: AccessibilityServiceInfo) {
        val manager = compose.activity.getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabledAccessibilityServiceList(services.toList())
    }

    private fun warning(service: AccessibilityServiceInfo) = UiTags.ACCESSIBILITY_PREFIX + service.id

    private fun count(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun onlyServicesOfOtherAppsAreNamed() {
        turnOn(helper, talkBack, updated)
        compose.setContent { Themed { PrivacyGroup(settings, rooted = false) } }
        compose.awaitIdleUntil { count(warning(helper)) == 1 }
        compose.onNodeWithText("“Helper” (com.example.helper)", substring = true).assertExists()
        assertEquals(0, count(warning(talkBack)) + count(warning(updated)))
    }

    @Test
    fun aTrustedServiceIsNotNamedAgainButAnotherOneIs() {
        turnOn(helper)
        compose.setContent { Themed { PrivacyGroup(settings, rooted = false) } }
        compose.awaitIdleUntil { count(warning(helper)) == 1 }
        compose.onNodeWithTag(UiTags.ACCESSIBILITY_TRUST_PREFIX + helper.id).performClick()
        compose.awaitIdleUntil { count(warning(helper)) == 0 }
        assertEquals(helper.id, settings.values[TRUSTED_SERVICES_KEY])
        // Another one is turned on in Android, and the user comes back.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        turnOn(helper, tapper)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.awaitIdleUntil { count(warning(tapper)) == 1 }
        assertEquals(0, count(warning(helper)))
    }

    @Test
    fun aListOfTrustedServicesThatCannotBeReadHidesNoWarning() {
        turnOn(helper)
        val broken = object : SecureSettingsStore by settings {
            override suspend fun get(key: String): String? = throw SQLiteException("test")
        }
        compose.setContent { Themed { PrivacyGroup(broken, rooted = false) } }
        compose.awaitIdleUntil { count(warning(helper)) == 1 }
    }

    @Test
    fun aRecoveryKeyOnTheScreenNamesEveryReaderEvenATrustedOne() {
        settings.values[TRUSTED_SERVICES_KEY] = helper.id
        turnOn(helper, tapper, talkBack)
        compose.setContent { Themed { RecoveryKeyReaders() } }
        compose.onNodeWithTag(UiTags.ACCESSIBILITY_KEY).assertExists()
        val both = "Helper (com.example.helper), Tapper (com.example.tapper)"
        compose.onNodeWithText(both, substring = true).assertExists()
    }

    @Test
    fun withoutSuchAServiceNothingIsSaid() {
        turnOn(talkBack)
        compose.setContent { Themed { RecoveryKeyReaders() } }
        assertEquals(0, count(UiTags.ACCESSIBILITY_KEY))
    }

    @Test
    @Config(sdk = [34])
    fun aRootedPhoneIsSaidToBeOneButNothingElseChanges() {
        compose.setContent { Themed { PrivacyGroup(settings, rooted = true) } }
        compose.onNodeWithTag(UiTags.ROOT_WARNING).assertExists()
    }

    @Test
    @Config(sdk = [34])
    fun aPhoneThatDoesNotLookRootedHearsNothingOfIt() {
        compose.setContent { Themed { PrivacyGroup(settings, rooted = false) } }
        compose.waitForIdle()
        assertEquals(0, count(UiTags.ROOT_WARNING))
        assertEquals(0, count(UiTags.SETTINGS_PRIVATE_SPACE))
    }

    @Test
    fun privateSpaceIsExplained() {
        compose.setContent { Themed { PrivacyGroup(settings, rooted = false) } }
        compose.awaitIdleUntil { count(UiTags.SETTINGS_PRIVATE_SPACE) == 1 }
        compose.onNodeWithTag(UiTags.SETTINGS_PRIVATE_SPACE).performClick()
        compose.onNodeWithText("automatic backups do not run", substring = true).assertExists()
    }

    @Test
    @Config(sdk = [34])
    fun beforeAndroid15ThereIsNoPrivateSpace() {
        compose.setContent { Themed { PrivacyGroup(settings, rooted = false) } }
        compose.waitForIdle()
        assertEquals(0, count(UiTags.SETTINGS_PRIVATE_SPACE))
    }
}
