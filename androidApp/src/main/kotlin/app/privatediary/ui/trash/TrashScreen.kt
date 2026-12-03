package app.privatediary.ui.trash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.Screen

/** SPEC 4.11: deleted entries with the days left; restore; delete for good (asks first). */
@Composable
fun TrashScreen(vm: TrashViewModel, onBack: () -> Unit) {
    var toDelete by remember { mutableStateOf<String?>(null) }
    Screen(stringResource(R.string.trash_title)) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
        if (vm.items.isEmpty()) Text(stringResource(R.string.trash_empty))
        vm.items.forEach { e ->
            Column(Modifier.fillMaxWidth().testTag(UiTags.TRASH_ITEM_PREFIX + e.id)) {
                Text(
                    e.title.ifBlank { e.preview.lineSequence().firstOrNull().orEmpty() },
                    style = MaterialTheme.typography.titleMedium,
                )
                val days = daysLeft(e.deletedAt ?: vm.now(), vm.now())
                Text(
                    pluralStringResource(R.plurals.trash_days_left, days.toInt(), days),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag(UiTags.TRASH_DAYS_PREFIX + e.id),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = { vm.restore(e.id) },
                        modifier = Modifier.testTag(UiTags.TRASH_RESTORE_PREFIX + e.id),
                    ) { Text(stringResource(R.string.trash_restore)) }
                    TextButton(
                        onClick = { toDelete = e.id },
                        modifier = Modifier.testTag(UiTags.TRASH_DELETE_PREFIX + e.id),
                    ) { Text(stringResource(R.string.trash_delete_forever)) }
                }
            }
        }
    }
    toDelete?.let { id ->
        SecureAlertDialog(
            onDismissRequest = { toDelete = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteForever(id)
                        toDelete = null
                    },
                    modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
                ) { Text(stringResource(R.string.trash_delete_forever)) }
            },
            dismissButton = {
                TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
            text = { Text(stringResource(R.string.trash_delete_confirm)) },
        )
    }
}

