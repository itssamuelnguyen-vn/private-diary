package app.privatediary.security

import android.app.Activity
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/** SPEC 9.1 (T2): the recents thumbnail is off from Android 13, where the call exists. */
@RunWith(AndroidJUnit4::class)
class WindowProtectionTest {
    private fun calls(): List<Boolean> {
        val calls = mutableListOf<Boolean>()
        Robolectric.buildActivity(Activity::class.java).get().secureWindow { calls += it }
        return calls
    }

    @Test
    @Config(sdk = [33])
    fun `from Android 13 the recents thumbnail is turned off`() {
        assertEquals(listOf(false), calls())
    }

    @Test
    @Config(sdk = [32])
    fun `before Android 13 the call is not made`() {
        assertEquals(emptyList(), calls())
    }
}
