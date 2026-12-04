package app.privatediary.ui.lock

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.R
import app.privatediary.domain.DiaryDatabaseFile
import app.privatediary.domain.errorCodeOf
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.Screen
import android.database.SQLException
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * SPEC 4.1 / 6.2, keyfile without database, shown right after the unlock. An empty database is created only when the
 * user chooses it; locking again changes nothing on disk.
 */
@Composable
fun DatabaseMissingScreen(busy: Boolean, errorCode: String?, onCreate: () -> Unit, onLock: () -> Unit) {
    Screen(stringResource(R.string.db_missing_title), tag = UiTags.DB_MISSING) {
        Text(stringResource(R.string.db_missing_body), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.db_missing_detail))
        errorCode?.let { ErrorText(stringResource(R.string.db_missing_failed, it), UiTags.DB_MISSING_ERROR) }
        Button(
            onClick = onCreate,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.DB_MISSING_CREATE),
        ) { Text(stringResource(R.string.db_missing_create)) }
        OutlinedButton(
            onClick = onLock,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.DB_MISSING_LOCK),
        ) { Text(stringResource(R.string.db_missing_lock)) }
    }
}

/** Creates the empty database off the main thread; a failure becomes an error code on screen, never a crash. */
class DatabaseMissingViewModel(
    private val database: DiaryDatabaseFile,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var errorCode by mutableStateOf<String?>(null)
        private set

    fun create(onDone: () -> Unit) {
        if (busy) return
        busy = true
        errorCode = null
        viewModelScope.launch {
            val ok = try {
                withContext(io) { database.createEmpty() }
                true
            } catch (expected: SessionLockedException) {
                false // locked meanwhile: the lock screen takes over
            } catch (expected: SQLException) {
                errorCode = errorCodeOf(expected)
                false
            } catch (expected: IOException) {
                errorCode = errorCodeOf(expected)
                false
            } finally {
                busy = false
            }
            if (ok) onDone()
        }
    }
}
