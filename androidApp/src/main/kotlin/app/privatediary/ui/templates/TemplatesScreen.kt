package app.privatediary.ui.templates

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.db.TemplateEntity
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.EmptyState
import app.privatediary.ui.components.IconAction
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.Screen
import app.privatediary.ui.tags.ConfirmDialog
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.timeline.PlainExcerpt

/**
 * Templates (SPEC 4.4, 4.15; docs/design/android-ui.md section 5.9a): in the user's order, none to begin with.
 * [onEdit] opens one, or a new one (null).
 */
@Composable
fun TemplatesScreen(vm: TemplatesViewModel, onBack: () -> Unit, onEdit: (String?) -> Unit) {
    LaunchedEffect(vm) { vm.refresh() }
    // Only the id, and not across a recreation: the question is asked again.
    var deleting by remember { mutableStateOf<String?>(null) }
    Screen(stringResource(R.string.templates_title), onBack = onBack) {
        Button({ onEdit(null) }, Modifier.fillMaxWidth().testTag(UiTags.TEMPLATE_NEW)) {
            Text(stringResource(R.string.templates_new))
        }
        if (vm.failed) {
            NoticeBox(stringResource(R.string.insights_failed), NoticeKind.WARNING, tag = UiTags.INSIGHTS_ERROR)
        }
        val list = vm.list.orEmpty()
        if (vm.list?.isEmpty() == true) EmptyState(DiaryIcons.Book, stringResource(R.string.templates_empty))
        list.forEachIndexed { i, template ->
            TemplateCard(
                template,
                canMoveUp = i > 0,
                canMoveDown = i < list.lastIndex,
                onOpen = { onEdit(template.id) },
                onMove = { up -> vm.move(template.id, up) },
                onDelete = { deleting = template.id },
            )
        }
    }
    deleting?.let { id ->
        ConfirmDialog(
            stringResource(R.string.templates_delete_ask),
            stringResource(R.string.templates_delete),
            onConfirm = { vm.delete(id) },
            onClose = { deleting = null },
        )
    }
}

@Composable
private fun TemplateCard(
    template: TemplateEntity,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onOpen: () -> Unit,
    onMove: (up: Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val c = Diary.colors
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().testTag(UiTags.TEMPLATE_ITEM_PREFIX + template.id),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = c.surface, contentColor = c.text),
        border = BorderStroke(1.dp, c.border),
    ) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(templateName(template), style = MaterialTheme.typography.titleMedium)
                Text(
                    PlainExcerpt.of(template.body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconAction(
                DiaryIcons.Up,
                stringResource(R.string.templates_up),
                { onMove(true) },
                UiTags.TEMPLATE_UP_PREFIX + template.id,
                enabled = canMoveUp,
            )
            IconAction(
                DiaryIcons.Down,
                stringResource(R.string.templates_down),
                { onMove(false) },
                UiTags.TEMPLATE_DOWN_PREFIX + template.id,
                enabled = canMoveDown,
            )
            IconAction(
                DiaryIcons.Delete,
                stringResource(R.string.templates_delete),
                onDelete,
                UiTags.TEMPLATE_DELETE_PREFIX + template.id,
            )
        }
    }
}

/** Its name, else the start of its text. */
@Composable
internal fun templateName(template: TemplateEntity): String =
    template.name.ifBlank { PlainExcerpt.of(template.body) }.ifBlank { stringResource(R.string.templates_unnamed) }
