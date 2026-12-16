package app.privatediary.ui.trash

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.db.EntrySummary
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ActionFailed
import app.privatediary.ui.components.EmptyState
import app.privatediary.ui.components.Screen
import app.privatediary.ui.tags.ConfirmDialog
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.timeline.PlainExcerpt

/** SPEC 4.11: deleted entries with the days left; restore; delete for good (asks first). */
@Composable
fun TrashScreen(vm: TrashViewModel, onBack: () -> Unit) {
    var toDelete by rememberSaveable { mutableStateOf<String?>(null) }
    Screen(stringResource(R.string.trash_title), onBack = onBack) {
        if (vm.failed) ActionFailed()
        if (vm.items.isEmpty()) EmptyState(DiaryIcons.Delete, stringResource(R.string.trash_empty))
        vm.items.forEach { e -> TrashCard(e, vm, onDelete = { toDelete = e.id }) }
    }
    toDelete?.let { id ->
        ConfirmDialog(
            stringResource(R.string.trash_delete_confirm),
            confirmLabel = stringResource(R.string.trash_delete_forever),
            onConfirm = { vm.deleteForever(id) },
            onClose = { toDelete = null },
        )
    }
}

/** A deleted entry (docs/design/android-ui.md section 5.11): title, days left (red when 3 or fewer), the actions. */
@Composable
private fun TrashCard(e: EntrySummary, vm: TrashViewModel, onDelete: () -> Unit) {
    val c = Diary.colors
    val days = daysLeft(e.deletedAt ?: vm.now(), vm.now())
    Surface(
        color = c.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, c.border),
        modifier = Modifier.fillMaxWidth().testTag(UiTags.TRASH_ITEM_PREFIX + e.id),
    ) {
        Column(Modifier.padding(top = 12.dp, start = 16.dp, end = 8.dp, bottom = 4.dp)) {
            Text(
                e.title.ifBlank { PlainExcerpt.of(e.preview) },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                pluralStringResource(R.plurals.trash_days_left, days.toInt(), days),
                style = MaterialTheme.typography.bodySmall,
                color = if (days <= SOON_DAYS) c.danger else c.muted,
                modifier = Modifier.testTag(UiTags.TRASH_DAYS_PREFIX + e.id),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { vm.restore(e.id) },
                    modifier = Modifier.testTag(UiTags.TRASH_RESTORE_PREFIX + e.id),
                ) { Text(stringResource(R.string.trash_restore)) }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = c.danger),
                    modifier = Modifier.testTag(UiTags.TRASH_DELETE_PREFIX + e.id),
                ) { Text(stringResource(R.string.trash_delete_forever)) }
            }
        }
    }
}

private const val SOON_DAYS = 3L
