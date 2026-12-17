package app.privatediary.security

import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.privatediary.MainActivity
import app.privatediary.ReceivePackageActivity
import app.privatediary.TestApp
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC 9.1 (T2, T3) and your requirement 5: FLAG_SECURE before setContent on every Activity and Dialog. */
@RunWith(AndroidJUnit4::class)
class SecureWindowInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    private fun isSecure(flags: Int) = flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test
    fun flagSecureIsAlreadySetWhenTheActivityIsCreated() {
        TestApp.reset()
        // onActivityCreated runs inside super.onCreate(), i.e. before MainActivity calls setContent.
        var secureAtCreate: Boolean? = null
        val app = TestApp.context.applicationContext as Application
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity is MainActivity) secureAtCreate = isSecure(activity.window.attributes.flags)
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        app.registerActivityLifecycleCallbacks(callbacks)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertTrue(isSecure(activity.window.attributes.flags))
                    assertEquals(
                        View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS,
                        activity.window.decorView.importantForAutofill,
                        "autofill must be off for the whole window, password fields included",
                    )
                }
            }
        } finally {
            app.unregisterActivityLifecycleCallbacks(callbacks)
        }
        assertEquals(true, secureAtCreate)
    }

    @Test
    fun everyActivityOfTheAppIsKnownAndSecured() {
        // A new Activity must be added here, and it must set FLAG_SECURE before setContent like MainActivity.
        // ReceivePackageActivity draws nothing: it hands a package over and finishes (SPEC 5.4).
        val pm = TestApp.context.packageManager
        val info = pm.getPackageInfo(TestApp.context.packageName, PackageManager.GET_ACTIVITIES)
        val ours = info.activities.orEmpty().map { it.name }.filter { it.startsWith("app.privatediary") }
        assertEquals(listOf(MainActivity::class.java.name, ReceivePackageActivity::class.java.name), ours)
    }

    @Test
    fun dialogsAreSecureAndExcludedFromAutofill() {
        var dialogView: View? = null
        compose.setContent {
            SecureAlertDialog(
                onDismissRequest = {},
                confirmButton = { Text("OK") },
                text = {
                    val view = LocalView.current
                    SideEffect { dialogView = view }
                    Text("x")
                },
            )
        }
        compose.waitForIdle()
        val root = assertNotNull(dialogView).rootView
        val params = root.layoutParams as WindowManager.LayoutParams
        assertTrue(isSecure(params.flags), "dialog window without FLAG_SECURE")
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, root.importantForAutofill)
    }

    @Test
    fun theTimePickerIsSecureAndExcludedFromAutofill() {
        var pickerView: View? = null
        compose.setContent {
            SecureTimePickerDialog({ Text("t") }, {}, confirmButton = { Text("OK") }, dismissButton = {}) {
                val view = LocalView.current
                SideEffect { pickerView = view }
                Text("x")
            }
        }
        compose.waitForIdle()
        val root = assertNotNull(pickerView).rootView
        val params = root.layoutParams as WindowManager.LayoutParams
        assertTrue(isSecure(params.flags), "time picker window without FLAG_SECURE")
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, root.importantForAutofill)
    }

    @Test
    fun dropdownMenusAreSecure() {
        var menuView: View? = null
        compose.setContent {
            SecureDropdownMenu(expanded = true, onDismissRequest = {}) {
                val view = LocalView.current
                SideEffect { menuView = view }
                Text("x")
            }
        }
        compose.waitForIdle()
        val root = assertNotNull(menuView).rootView
        val params = root.layoutParams as WindowManager.LayoutParams
        assertTrue(isSecure(params.flags), "menu popup window without FLAG_SECURE")
    }

    @Test
    fun bottomSheetsAreSecureAndExcludedFromAutofill() {
        var sheetView: View? = null
        compose.setContent {
            SecureBottomSheet(onDismissRequest = {}) {
                val view = LocalView.current
                SideEffect { sheetView = view }
                Text("x")
            }
        }
        compose.waitForIdle()
        val root = assertNotNull(sheetView).rootView
        val params = root.layoutParams as WindowManager.LayoutParams
        assertTrue(isSecure(params.flags), "bottom sheet window without FLAG_SECURE")
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, root.importantForAutofill)
    }
}
