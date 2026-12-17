package app.privatediary.ui.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.domain.AutoBackupSetup
import app.privatediary.data.DisplaySettingsStore
import app.privatediary.data.LockSettings
import app.privatediary.domain.BiometricInteractor
import app.privatediary.domain.Reminders
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.security.BiometricUnlock
import app.privatediary.security.RootCheck
import app.privatediary.security.SecureAlertDialog
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.UiTags
import app.privatediary.ui.backup.dateTime
import app.privatediary.ui.components.ChoiceRow
import app.privatediary.ui.components.ErrorText
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.PickerLockNotice
import app.privatediary.ui.components.Screen
import app.privatediary.ui.components.SettingsGroup
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.components.SettingsSwitch
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.ThemeMode
import app.privatediary.ui.theme.ThemePreferenceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings tab (phase 2b; the full SPEC 4.15 page comes in phase 3): lock now, change password, the
 * fingerprint switch (needed to enable it again after a new fingerprint invalidated the key, SPEC 6.3). Turning it
 * on opens the password check first (review finding 2).
 */
/** What Settings leads to (SPEC 4.15); every action is a callback, the screen reads no repository itself. */
class SettingsNav(
    val onBackup: () -> Unit,
    val onLock: () -> Unit,
    val onChangePassword: () -> Unit,
    val onEnableBio: () -> Unit,
    val onTags: () -> Unit,
    val onTrash: () -> Unit,
    val onImport: () -> Unit = {},
    val onTemplates: () -> Unit = {},
    val onNewRecoveryKey: () -> Unit = {},
    val onWipeAfterFailures: () -> Unit = {},
    val onDeleteAll: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onAbout: () -> Unit = {},
)

/** What Settings reads (backup state, the theme choice). */
class SettingsSources(
    val bio: BiometricInteractor,
    val themes: ThemePreferenceStore,
    val backupInterrupted: suspend () -> Boolean,
    val restoreInterrupted: suspend () -> Boolean,
    val lastBackup: suspend () -> Long?,
    /** An import of a transfer package stopped half-way (SPEC 5.4): true once. */
    val importInterrupted: suspend () -> Boolean = { false },
    val display: DisplaySettingsStore,
    val reminders: Reminders,
    val lock: LockSettings,
    val secure: SecureSettingsStore,
)

/**
 * SPEC 4.15, docs/design/android-ui.md section 5.9: grouped list rows instead of a column of buttons. Security (lock
 * now, auto-lock time, fingerprint, password, recovery key, deleting after 20 wrong passwords), display (theme,
 * language on API 33+, text size, first day of the week), writing
 * (templates, moods, "on this day"), the reminder, data (backups, export, tags, trash), privacy and "about". Items are
 * not shown until they exist.
 */
@Composable
fun SettingsScreen(sources: SettingsSources, nav: SettingsNav) {
    Screen(stringResource(R.string.settings_title), tag = UiTags.HOME, topBar = true) {
        SettingsGroup(stringResource(R.string.settings_group_security)) {
            SettingsItem(DiaryIcons.Lock, stringResource(R.string.home_lock), UiTags.HOME_LOCK, nav.onLock)
            LockTimeRow(sources.lock)
            BiometricRow(sources.bio, nav.onEnableBio)
            SettingsItem(
                DiaryIcons.Key,
                stringResource(R.string.home_change_password),
                UiTags.HOME_CHANGE_PASSWORD,
                nav.onChangePassword,
            )
            SettingsItem(
                DiaryIcons.Key,
                stringResource(R.string.new_key_title),
                UiTags.SETTINGS_NEW_KEY,
                nav.onNewRecoveryKey,
            )
            WipeAfterFailuresRow(sources.lock, nav.onWipeAfterFailures)
        }
        SettingsGroup(stringResource(R.string.settings_group_display)) {
            ThemeRow(sources.themes)
            if (AppLanguage.isSupported) LanguageRow()
            FontSizeRow(sources.display)
            WeekStartRow(sources.display)
        }
        SettingsGroup(stringResource(R.string.settings_group_writing)) {
            WritingRows(sources.display, nav.onTemplates)
        }
        SettingsGroup(stringResource(R.string.settings_group_reminder)) { ReminderRows(sources.reminders) }
        DataGroup(sources, nav)
        PrivacyGroup(sources.secure, rooted = remember { RootCheck.looksRooted() })
        SettingsGroup(stringResource(R.string.settings_group_about)) {
            SettingsItem(DiaryIcons.Info, stringResource(R.string.about_title), UiTags.SETTINGS_ABOUT, nav.onAbout)
        }
    }
}

@Composable
private fun DataGroup(sources: SettingsSources, nav: SettingsNav) {
    SettingsGroup(stringResource(R.string.settings_group_data)) {
        PickerLockNotice()
        BackupEntry(sources.backupInterrupted, sources.restoreInterrupted, sources.lastBackup, nav.onBackup)
        ImportEntry(sources.importInterrupted, nav.onImport)
        SettingsItem(
            DiaryIcons.Book,
            stringResource(R.string.export_title),
            UiTags.SETTINGS_EXPORT,
            nav.onExport,
            supporting = stringResource(R.string.export_supporting),
        )
        SettingsItem(DiaryIcons.Tag, stringResource(R.string.tags_title), UiTags.SETTINGS_TAGS, nav.onTags)
        SettingsItem(DiaryIcons.Delete, stringResource(R.string.trash_title), UiTags.SETTINGS_TRASH, nav.onTrash)
        SettingsItem(
            DiaryIcons.Alert,
            stringResource(R.string.delete_all_title),
            UiTags.SETTINGS_DELETE_ALL,
            nav.onDeleteAll,
        )
    }
}

/** Fingerprint on/off (SPEC 4.15). On needs the current password first (review finding 2); off needs nothing. */
@Composable
private fun BiometricRow(bio: BiometricInteractor, onEnableBio: () -> Unit) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var bioEnabled by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val bioAvailable = activity != null && BiometricUnlock.isStrongAvailable(activity)
    LaunchedEffect(Unit) { bioEnabled = withContext(Dispatchers.IO) { bio.isEnabled() } }
    val enabled = bioEnabled
    if (bioAvailable && enabled != null) {
        SettingsSwitch(
            DiaryIcons.Fingerprint,
            stringResource(R.string.settings_bio),
            UiTags.HOME_BIO_TOGGLE,
            checked = enabled,
            enabled = !busy,
        ) {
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
                onEnableBio()
            }
        }
    }
    error?.let { ErrorText(stringResource(R.string.home_bio_disable_failed, it), UiTags.BIO_ERROR) }
}

private val THEME_LABELS = mapOf(
    ThemeMode.SYSTEM to R.string.theme_system,
    ThemeMode.LIGHT to R.string.theme_light,
    ThemeMode.DARK to R.string.theme_dark,
)

/** Theme: system, light or dark (SPEC 4.15); applied at once, kept in the plain `ui_settings` DataStore. */
@Composable
private fun ThemeRow(themes: ThemePreferenceStore) {
    val mode by themes.mode.collectAsState(initial = ThemeMode.SYSTEM)
    var choosing by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingsItem(
        DiaryIcons.Theme,
        stringResource(R.string.settings_theme),
        UiTags.SETTINGS_THEME,
        { choosing = true },
        supporting = stringResource(THEME_LABELS.getValue(mode)),
    )
    if (choosing) {
        ChoiceDialog(stringResource(R.string.settings_theme), onDismiss = { choosing = false }) {
            ThemeMode.entries.forEach { m ->
                ChoiceRow(stringResource(THEME_LABELS.getValue(m)), m == mode, UiTags.THEME_PREFIX + m.key) {
                    scope.launch { themes.set(m) }
                    choosing = false
                }
            }
        }
    }
}

/** Language (API 33+): follow the phone, Vietnamese or English, through Android's per-app language. */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    val current = remember { AppLanguage.current(context) }
    val labels = mapOf(
        AppLanguage.SYSTEM to stringResource(R.string.language_system),
        "vi" to stringResource(R.string.language_vi),
        "en" to stringResource(R.string.language_en),
    )
    SettingsItem(
        DiaryIcons.Language,
        stringResource(R.string.settings_language),
        UiTags.SETTINGS_LANGUAGE,
        { choosing = true },
        supporting = labels.getValue(current),
    )
    if (choosing) {
        ChoiceDialog(stringResource(R.string.settings_language), onDismiss = { choosing = false }) {
            labels.forEach { (tag, label) ->
                ChoiceRow(label, tag == current, UiTags.LANGUAGE_PREFIX + tag.ifEmpty { "system" }) {
                    choosing = false
                    AppLanguage.set(context, tag)
                }
            }
        }
    }
}

/** A single-choice dialog; the rows apply the choice themselves. */
@Composable
internal fun ChoiceDialog(title: String, onDismiss: () -> Unit, rows: @Composable () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(title) },
        text = { Column { rows() } },
    )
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
    SettingsItem(
        DiaryIcons.Backup,
        stringResource(R.string.settings_backup),
        UiTags.SETTINGS_BACKUP,
        onBackup,
        supporting = last?.at?.let { stringResource(R.string.settings_last_backup, dateTime(it)) },
        supportingTag = UiTags.SETTINGS_LAST_BACKUP,
    )
    last?.let { LastBackupReminder(it.at) }
    if (restoreStopped) {
        NoticeBox(
            stringResource(R.string.settings_restore_interrupted),
            NoticeKind.WARNING,
            tag = UiTags.SETTINGS_RESTORE_INTERRUPTED,
        )
    }
    if (interrupted) {
        NoticeBox(
            stringResource(R.string.settings_backup_interrupted),
            NoticeKind.WARNING,
            tag = UiTags.SETTINGS_BACKUP_INTERRUPTED,
        )
    }
}

private suspend fun falseWhenLocked(check: suspend () -> Boolean): Boolean = try {
    check()
} catch (expected: SessionLockedException) {
    false
}

/** Loaded (null inside: there was no backup). */
private class LastBackup(val at: Long?)

/** SPEC 7.3: a reminder after 14 days without a backup, or when there is none; the date itself is on the row. */
@Composable
private fun LastBackupReminder(at: Long?) {
    if (at == null) {
        NoticeBox(
            stringResource(R.string.settings_no_backup),
            NoticeKind.REMINDER,
            tag = UiTags.SETTINGS_BACKUP_REMINDER,
        )
        return
    }
    if (System.currentTimeMillis() - at > AutoBackupSetup.REMINDER_MS) {
        NoticeBox(
            stringResource(R.string.settings_backup_reminder),
            NoticeKind.REMINDER,
            tag = UiTags.SETTINGS_BACKUP_REMINDER,
        )
    }
}

/** "Nhập gói chuyển" (SPEC 5.4, phase 5d), in both flavors; and, once, an import that stopped half-way. */
@Composable
private fun ImportEntry(importInterrupted: suspend () -> Boolean, onImport: () -> Unit) {
    var stopped by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { stopped = falseWhenLocked(importInterrupted) }
    SettingsItem(
        DiaryIcons.Backup,
        stringResource(R.string.settings_import),
        UiTags.SETTINGS_IMPORT,
        onImport,
        supporting = stringResource(R.string.settings_import_supporting),
    )
    if (stopped) {
        NoticeBox(
            stringResource(R.string.settings_import_interrupted),
            NoticeKind.WARNING,
            tag = UiTags.SETTINGS_IMPORT_INTERRUPTED,
        )
    }
}
