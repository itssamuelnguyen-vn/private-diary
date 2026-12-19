package app.privatediary.ui.components

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.UUID
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * The state of a secret input, a password or a recovery key (SPEC 6.6, review 7e-A P1). The typed text:
 * - stays through a configuration change (rotation, light or dark, split screen, font size): it lives in a ViewModel
 *   of the screen, which Android keeps for the recreated activity;
 * - never goes into a Bundle (only a random name of the field does), so it does not outlive the process;
 * - is wiped, with every other secret field of the screen, when the app really leaves the screen (`ON_STOP` that is
 *   not part of a configuration change: home, recents, another app, a system picker, the screen turning off), and
 *   when the field leaves the screen for good.
 * Every `PasswordField` and `RecoveryKeyField` takes its state from here.
 */
@Composable
fun rememberSecretFieldState(): TextFieldState {
    // A random name per field, saved like any rememberSaveable value so the recreated screen finds its state again.
    // Only this name is saved, never the text. (The place in the composition is not enough: two fields called one
    // after the other in a composable share it.)
    val key = rememberSaveable { UUID.randomUUID().toString() }
    val holder = viewModel<SecretFieldStates>()
    val state = remember(holder, key) { holder.state(key) }
    val activity = LocalActivity.current
    val changingConfigurations = { activity?.isChangingConfigurations == true }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (!changingConfigurations()) holder.wipeAll()
    }
    DisposableEffect(holder, key) {
        onDispose { if (!changingConfigurations()) holder.drop(key) }
    }
    return state
}

/**
 * The secret states of one screen, by the random name of each field. Never saved; wiped when cleared. Also wiped,
 * all of them, when the whole app goes to the background: a field drawn before a configuration change and not drawn
 * again after it has no composable left to wipe it (review of the P1 fix, F2).
 */
internal class SecretFieldStates : ViewModel() {
    private val states = HashMap<String, TextFieldState>()
    private val appStops = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) wipeAll() }

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(appStops)
    }

    /** Empties every field of the screen; the fields stay usable. */
    fun wipeAll() = states.values.forEach { it.clearSecret() }

    fun state(key: String): TextFieldState = states.getOrPut(key) { TextFieldState() }

    fun drop(key: String) {
        states.remove(key)?.clearSecret()
    }

    override fun onCleared() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(appStops)
        wipeAll()
        states.clear()
    }
}

