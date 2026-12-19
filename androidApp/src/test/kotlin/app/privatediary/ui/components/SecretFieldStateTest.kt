package app.privatediary.ui.components

import android.app.Activity
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * Review 7e-A P1 (SPEC 6.6): a secret input keeps its text through a configuration change, loses it when the app
 * really leaves the screen or the field leaves the screen, and never puts it in the saved instance state.
 */
@RunWith(AndroidJUnit4::class)
class SecretFieldStateTest {
    /** Test data, not a real secret. */
    private val typed = "Kt7Qp9Mv3Hn2"

    @Before
    fun setUp() {
        Host.states.clear()
        Host.show = true
        Host.pair = false
    }

    private fun idle() {
        repeat(FRAMES) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        }
    }

    private fun start(): ActivityController<Host> = Robolectric.buildActivity(Host::class.java).setup().also { idle() }

    /** A configuration change (light or dark), then the new activity drawn, as Android does. */
    private fun recreate(controller: ActivityController<Host>) {
        val before = Host.compositions
        controller.configurationChange(controller.get().resources.configuration.apply { uiMode = uiMode xor NIGHT })
        controller.visible()
        idle()
        check(Host.compositions > before) { "the recreated activity drew nothing" }
    }

    private fun typeInto(state: TextFieldState) {
        state.setTextAndPlaceCursorAtEnd(typed)
        idle()
    }

    @Test
    fun aConfigurationChangeKeepsTheText() {
        val controller = start()
        typeInto(Host.states.last())
        val before = Host.states.last()
        recreate(controller)
        idle()
        assertEquals(typed, Host.states.last().text.toString(), "rotation, light or dark, split screen keep the text")
        assertEquals(typed, before.text.toString())
    }

    @Test
    fun leavingTheAppWipesTheText() {
        val controller = start()
        val state = Host.states.last()
        typeInto(state)
        controller.pause().stop()
        assertEquals("", state.text.toString(), "home, recents, another app, screen off")
        controller.start().resume()
        idle()
        assertEquals("", Host.states.last().text.toString())
    }

    /**
     * The state is saved during a configuration change, while the field still holds the text (on a real leave the field
     * is already empty by then), so this is where a copy in the Bundle would show.
     */
    @Test
    fun theTextIsNeverInTheSavedState() {
        val controller = start()
        typeInto(Host.states.last())
        val saved = Bundle()
        changingConfigurations(controller.get(), true)
        try {
            controller.saveInstanceState(saved)
        } finally {
            changingConfigurations(controller.get(), false)
        }
        val parcel = Parcel.obtain()
        val bytes = try {
            saved.writeToParcel(parcel, 0)
            parcel.marshall()
        } finally {
            parcel.recycle()
        }
        assertFalse(bytes.contains(typed.toByteArray(Charsets.UTF_16LE)), "UTF-16 copy in the Bundle")
        assertFalse(bytes.contains(typed.toByteArray(Charsets.UTF_8)), "UTF-8 copy in the Bundle")
        assertEquals(typed, Host.states.last().text.toString(), "a configuration change does not wipe the field")
    }

    /** What Android sets on the activity while it is recreated for a configuration change. */
    private fun changingConfigurations(activity: Activity, value: Boolean) {
        val field = Activity::class.java.getDeclaredField("mChangingConfigurations")
        field.isAccessible = true
        field.set(activity, value)
    }

    @Test
    fun aFieldThatLeavesTheScreenIsWiped() {
        start()
        val state = Host.states.last()
        typeInto(state)
        Host.show = false
        idle()
        assertEquals("", state.text.toString())
        Host.show = true
        idle()
        assertEquals("", Host.states.last().text.toString(), "shown again: empty")
    }

    @Test
    fun twoFieldsOfOneScreenHaveTheirOwnState() {
        Host.pair = true
        Host.show = false
        val controller = start()
        val (a, b) = Host.states.takeLast(2)
        assertNotSame(a, b, "two fields, one state")
        typeInto(a)
        assertEquals("", b.text.toString())
        recreate(controller)
        idle()
        val (a2, b2) = Host.states.takeLast(2)
        assertEquals(typed, a2.text.toString())
        assertEquals("", b2.text.toString())
    }

    /** A field drawn before a configuration change and not after it is still wiped when the app leaves. */
    @Test
    fun aFieldNotDrawnAfterAConfigurationChangeIsWipedOnLeaving() {
        Host.pair = true
        Host.show = false
        val controller = start()
        val orphan = Host.states.last()
        typeInto(orphan)
        Host.pair = false
        Host.show = true
        recreate(controller)
        idle()
        assertEquals(typed, orphan.text.toString(), "kept through the configuration change")
        val visible = Host.states.last()
        typeInto(visible)
        controller.pause().stop()
        assertEquals("", visible.text.toString())
        assertEquals("", orphan.text.toString(), "wiped when the app leaves")
    }

    /** Closing the screen (its ViewModel cleared, e.g. on a lock or Back) wipes what its fields hold. */
    @Test
    fun closingTheScreenWipesItsFields() {
        val store = ViewModelStore()
        val holder = ViewModelProvider.create(store)[SecretFieldStates::class]
        val first = holder.state("a")
        val second = holder.state("b")
        first.setTextAndPlaceCursorAtEnd(typed)
        second.setTextAndPlaceCursorAtEnd(typed)
        store.clear()
        assertEquals(listOf("", ""), listOf(first.text.toString(), second.text.toString()))
    }

    private fun ByteArray.contains(part: ByteArray): Boolean =
        (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }

    /** Draws one password field (when [show]) with its state from [rememberSecretFieldState]. */
    class Host : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                androidx.compose.runtime.SideEffect { compositions++ }
                if (show) {
                    val state = rememberSecretFieldState()
                    if (states.lastOrNull() !== state) states += state
                    PasswordField(state, "Mật khẩu", "secret")
                }
                if (pair) TwoFields()
            }
        }

        /** Two fields one after the other in one composable, as on the screens that ask for a password twice. */
        @androidx.compose.runtime.Composable
        private fun TwoFields() {
            val first = rememberSecretFieldState()
            val second = rememberSecretFieldState()
            if (states.takeLast(2) != listOf(first, second)) states.addAll(listOf(first, second))
            PasswordField(first, "Mật khẩu", "first")
            PasswordField(second, "Nhập lại", "second")
        }

        companion object {
            val states = mutableListOf<TextFieldState>()
            var show by mutableStateOf(true)
            var pair = false
            var compositions = 0
        }
    }

    private companion object {
        const val FRAME_MS = 50L
        const val FRAMES = 4
        const val NIGHT = android.content.res.Configuration.UI_MODE_NIGHT_MASK
    }
}
