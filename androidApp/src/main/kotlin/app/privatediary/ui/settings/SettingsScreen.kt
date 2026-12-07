package app.privatediary.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.AutoBackupSetup
import app.privatediary.ui.backup.dateTime
import app.privatediary.domain.BiometricInteractor
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings tab (phase 2b; the full SPEC 4.15 page comes in phase 3): lock now, change password, the
 * fingerprint switch (needed to enable it again after a new fingerprint invalidated the key, SPEC 6.3). Turning it
 * on opens the password check first (review finding 2).
 */
@Composable
fun SettingsScreen(
    bio: BiometricInteractor,
    backupInterrupted: suspend () -> Boolean,
    restoreInterrupted: suspend () -> Boolean,
    lastBackup: suspend () -> Long?,
    onBackup: () -> Unit,
    onLock: () -> Unit,
    onChangePassword: () -> Unit,
    onEnableBio: () -> Unit,
    onTags: () -> Unit,
    onTrash: () -> Unit,
) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var bioEnabled by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val bioAvailable = activity != null && BiometricUnlock.isStrongAvailable(activity)
    LaunchedEffect(Unit) { bioEnabled = withContext(Dispatchers.IO) { bio.isEnabled() } }

    Screen(stringResource(R.string.settings_title), tag = UiTags.HOME) {
        BackupEntry(backupInterrupted, restoreInterrupted, lastBackup, onBackup)
        OutlinedButton(onClick = onTags, modifier = Modifier.fillMaxWidth().testTag(UiTags.SETTINGS_TAGS)) {
            Text(stringResource(R.string.tags_title))
        }
        OutlinedButton(onClick = onTrash, modifier = Modifier.fillMaxWidth().testTag(UiTags.SETTINGS_TRASH)) {
            Text(stringResource(R.string.trash_title))
        }
        Button(onClick = onLock, modifier = Modifier.fillMaxWidth().testTag(UiTags.HOME_LOCK)) {
            Text(stringResource(R.string.home_lock))
        }
        OutlinedButton(
            onClick = onChangePassword,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.HOME_CHANGE_PASSWORD),
        ) {
            Text(stringResource(R.string.home_change_password))
        }
        val enabled = bioEnabled
        if (bioAvailable && enabled != null) {
            OutlinedButton(
                onClick = {
                    if (enabled) {
                        // Turning it off needs no password: it only takes a credential away.
                        busy = true
                        error = null
                        scope.launch {
                            error = withContext(Dispatchers.IO) { bio.disable() }
                            bioEnabled = withContext(Dispatchers.IO) { bio.isEnabled() }
                            busy = false
                        }
                    } else {
                        onEnableBio() // the current password first (review finding 2)
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().testTag(UiTags.HOME_BIO_TOGGLE),
            ) { Text(stringResource(if (enabled) R.string.home_bio_disable else R.string.home_bio_enable)) }
        }
        error?.let { ErrorText(stringResource(R.string.home_bio_disable_failed, it), UiTags.BIO_ERROR) }
    }
}

/** SPEC 4.13: the way to backups, with a reminder when a backup was left unfinished (SPEC 7.3). */
@Composable
private fun BackupEntry(
    backupInterrupted: suspend () -> Boolean,
    restoreInterrupted: suspend () -> Boolean,
    lastBackup: suspend () -> Long?,
    onBackup: () -> Unit,
) {
    var interrupted by remember { mutableStateOf(false) }
    var restoreStopped by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf<LastBackup?>(null) }
    LaunchedEffect(Unit) {
        interrupted = falseWhenLocked(backupInterrupted)
        // Reported once: the restore that stopped changed nothing (SPEC 7.5).
        restoreStopped = falseWhenLocked(restoreInterrupted)
        last = try {
            LastBackup(lastBackup())
        } catch (expected: SessionLockedException) {
            null
        }
    }
    last?.let { LastBackupLine(it.at) }
    if (restoreStopped) {
        ErrorText(stringResource(R.string.settings_restore_interrupted), UiTags.SETTINGS_RESTORE_INTERRUPTED)
    }
    if (interrupted) {
        ErrorText(stringResource(R.string.settings_backup_interrupted), UiTags.SETTINGS_BACKUP_INTERRUPTED)
    }
    OutlinedButton(onClick = onBackup, modifier = Modifier.fillMaxWidth().testTag(UiTags.SETTINGS_BACKUP)) {
        Text(stringResource(R.string.settings_backup))
    }
}

private suspend fun falseWhenLocked(check: suspend () -> Boolean): Boolean = try {
    check()
} catch (expected: SessionLockedException) {
    false
}

/** Loaded (null inside: there was no backup). */
private class LastBackup(val at: Long?)

/** SPEC 7.3: "Lần backup gần nhất: …", and a reminder after 14 days without a backup (or with none). */
@Composable
private fun LastBackupLine(at: Long?) {
    if (at == null) {
        ErrorText(stringResource(R.string.settings_no_backup), UiTags.SETTINGS_BACKUP_REMINDER)
        return
    }
    Text(stringResource(R.string.settings_last_backup, dateTime(at)), Modifier.testTag(UiTags.SETTINGS_LAST_BACKUP))
    if (System.currentTimeMillis() - at > AutoBackupSetup.REMINDER_MS) {
        ErrorText(stringResource(R.string.settings_backup_reminder), UiTags.SETTINGS_BACKUP_REMINDER)
    }
}
