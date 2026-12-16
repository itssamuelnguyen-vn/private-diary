package app.privatediary.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.privatediary.R
import app.privatediary.data.reminder.ReminderNotification
import app.privatediary.domain.Reminders
import app.privatediary.security.SecureTimePickerDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.components.SettingsSwitch
import app.privatediary.ui.theme.DiaryIcons
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/** Suggested when the reminder is turned on. */
private val DEFAULT_TIME: LocalTime = LocalTime.of(21, 30)

/**
 * The daily reminder (SPEC 4.12, 4.15): on or off, and its time. Android's permission to show notifications is asked
 * for here and only here, when the user turns the reminder on; refused, it stays off and the row says where to allow
 * it.
 */
@Composable
internal fun ReminderRows(reminders: Reminders) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var time by remember { mutableStateOf<LocalTime?>(null) }
    var blocked by remember { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    // Every time the app is in front again: the user may come from Android's notification settings.
    LifecycleResumeEffect(reminders) {
        val read = scope.launch {
            val before = blocked
            time = reminders.time()
            blocked = (time != null || before) && !ReminderNotification.isAllowed(context)
            reminders.repair()
        }
        onPauseOrDispose { read.cancel() }
    }
    fun turnOn(at: LocalTime) {
        scope.launch {
            reminders.turnOn(at)
            time = at
            blocked = !ReminderNotification.isAllowed(context)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) turnOn(DEFAULT_TIME) else blocked = true
    }
    SettingsSwitch(
        DiaryIcons.Info,
        stringResource(R.string.settings_reminder),
        UiTags.SETTINGS_REMINDER,
        checked = time != null,
        enabled = true,
    ) {
        when {
            time != null -> scope.launch {
                reminders.turnOff()
                time = null
                blocked = false
            }
            mustAsk(context) -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            !ReminderNotification.isAllowed(context) -> blocked = true
            else -> turnOn(DEFAULT_TIME)
        }
    }
    time?.let { at ->
        val format = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            .withLocale(LocalConfiguration.current.locales[0])
        SettingsItem(
            DiaryIcons.Calendar,
            stringResource(R.string.settings_reminder_time),
            UiTags.SETTINGS_REMINDER_TIME,
            { picking = true },
            supporting = at.format(format),
        )
        if (picking) PickTime(at, onPicked = ::turnOn, onClose = { picking = false })
    }
    if (blocked) Blocked(context)
}

/** Android 13 and later ask the user; before that the permission comes with the app. */
private fun mustAsk(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

@Composable
private fun Blocked(context: Context) {
    Column(horizontalAlignment = Alignment.End) {
        NoticeBox(
            stringResource(R.string.settings_reminder_blocked),
            NoticeKind.WARNING,
            tag = UiTags.SETTINGS_REMINDER_BLOCKED,
        )
        TextButton({
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }) { Text(stringResource(R.string.settings_reminder_allow)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickTime(at: LocalTime, onPicked: (LocalTime) -> Unit, onClose: () -> Unit) {
    val state = rememberTimePickerState(at.hour, at.minute, DateFormat.is24HourFormat(LocalContext.current))
    SecureTimePickerDialog(
        title = { Text(stringResource(R.string.settings_reminder_time)) },
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(
                onClick = {
                    onPicked(LocalTime.of(state.hour, state.minute))
                    onClose()
                },
                modifier = Modifier.testTag(UiTags.TIME_PICKER_CONFIRM),
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        TimePicker(state)
    }
}
