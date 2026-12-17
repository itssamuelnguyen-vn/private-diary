package app.privatediary.ui.settings

import android.database.SQLException
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.privatediary.R
import app.privatediary.domain.SecureSettingsStore
import app.privatediary.security.AccessibilityServices
import app.privatediary.security.RootCheck
import app.privatediary.security.SecureAlertDialog
import app.privatediary.security.SessionLockedException
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.SettingsGroup
import app.privatediary.ui.components.SettingsItem
import app.privatediary.ui.theme.DiaryIcons

/** settings_secure: the services the user has said are fine, one id per line (SPEC 9.1). Not carried by a backup. */
internal const val TRUSTED_SERVICES_KEY = "accessibility_trusted"

/** Private Space exists from Android 15. */
private const val PRIVATE_SPACE_SDK = 35

/** The services of other apps that can read the screen, read again each time the app is in front. */
@Composable
internal fun rememberOtherAccessibilityServices(): List<AccessibilityServices.Running> {
    val context = LocalContext.current
    var running by remember { mutableStateOf(emptyList<AccessibilityServices.Running>()) }
    LifecycleResumeEffect(context) {
        running = AccessibilityServices.ofOtherApps(context)
        onPauseOrDispose { }
    }
    return running
}

/**
 * SPEC 4.15 "Privacy": who can read the screen, a phone that looks rooted ([RootCheck], SPEC 9.1), and Private Space.
 * Nothing to say, no group.
 */
@Composable
internal fun PrivacyGroup(settings: SecureSettingsStore, rooted: Boolean) {
    val running = rememberOtherAccessibilityServices()
    var trusted by remember { mutableStateOf<Set<String>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(settings) {
        trusted = try {
            settings.get(TRUSTED_SERVICES_KEY).orEmpty().lines().filter(String::isNotEmpty).toSet()
        } catch (expected: SessionLockedException) {
            null // this screen is being removed
        } catch (expected: SQLException) {
            emptySet() // not known to be trusted: warn
        }
    }
    val known = trusted ?: return
    val warned = running.filterNot { it.id in known }
    val privateSpace = Build.VERSION.SDK_INT >= PRIVATE_SPACE_SDK
    if (warned.isEmpty() && !privateSpace && !rooted) return
    SettingsGroup(stringResource(R.string.settings_group_privacy)) {
        if (rooted) NoticeBox(stringResource(R.string.root_warning), NoticeKind.WARNING, tag = UiTags.ROOT_WARNING)
        warned.forEach { service ->
            ServiceWarning(service) {
                val next = known + service.id
                scope.launchSetting {
                    settings.put(TRUSTED_SERVICES_KEY, next.joinToString("\n"))
                    trusted = next
                }
            }
        }
        if (privateSpace) PrivateSpaceRow()
    }
}

@Composable
private fun ServiceWarning(service: AccessibilityServices.Running, onTrust: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        NoticeBox(
            stringResource(R.string.accessibility_warning, service.name, service.app),
            NoticeKind.WARNING,
            tag = UiTags.ACCESSIBILITY_PREFIX + service.id,
        )
        TextButton(onTrust, Modifier.testTag(UiTags.ACCESSIBILITY_TRUST_PREFIX + service.id)) {
            Text(stringResource(R.string.accessibility_trust))
        }
    }
}

/**
 * While a recovery key is on the screen (SPEC 9.1): every service that can read it, also one the user trusts with the
 * diary. Nothing when there is none.
 */
@Composable
internal fun RecoveryKeyReaders() {
    val names = rememberOtherAccessibilityServices().joinToString(", ") { "${it.name} (${it.app})" }
    if (names.isEmpty()) return
    NoticeBox(
        stringResource(R.string.accessibility_recovery_key, names),
        NoticeKind.WARNING,
        tag = UiTags.ACCESSIBILITY_KEY,
    )
}

/** Only advice: the app cannot put itself there. */
@Composable
private fun PrivateSpaceRow() {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingsItem(
        DiaryIcons.Shield,
        stringResource(R.string.private_space_title),
        UiTags.SETTINGS_PRIVATE_SPACE,
        { open = true },
        supporting = stringResource(R.string.private_space_supporting),
    )
    if (open) {
        SecureAlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.action_understood)) } },
            title = { Text(stringResource(R.string.private_space_title)) },
            text = { Text(stringResource(R.string.private_space_body)) },
        )
    }
}
