package app.privatediary.ui.components

import android.database.SQLException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.security.SessionLockedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Work of a screen of the unlocked diary. The app can lock before any of its queries: the query is then refused, and
 * the screen is being removed, so there is nothing to show and nothing to crash for (review phase-3e-1 #12). A database
 * that fails, on a full phone above all, is told through [onFailed] and never ends the app, which may hold text that
 * could not be saved yet (review phase-3d #1).
 */
internal fun ViewModel.launchUnlocked(onFailed: () -> Unit, block: suspend CoroutineScope.() -> Unit): Job =
    viewModelScope.launch {
        try {
            block()
        } catch (expected: SessionLockedException) {
            // Locked meanwhile: see above. Text typed in an editor is saved by the lock, not from here.
        } catch (expected: SQLException) {
            onFailed()
        }
    }
