package app.privatediary.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.DraftSummary
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags


/** Left column of the main screen (SPEC 5.2, 5.3): the drafts with their state, and the outbox actions. */
@Composable
fun OutboxList(
    drafts: List<DraftSummary>,
    selectedId: String?,
    readyCount: Int,
    canMarkSent: Boolean,
    actions: OutboxListActions,
) {
    Column(
        Modifier.width(LIST_WIDTH).fillMaxHeight().padding(8.dp).testTag(UiTags.OUTBOX_LIST),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(onClick = actions.onNew, modifier = Modifier.fillMaxWidth().testTag(UiTags.NEW_DRAFT)) {
            Text(S.NEW_DRAFT.text)
        }
        if (drafts.isEmpty()) Text(S.OUTBOX_EMPTY.text, style = MaterialTheme.typography.bodySmall)
        LazyColumn(Modifier.weight(1f)) {
            items(drafts, key = { it.itemId }) { draft ->
                DraftRow(draft, draft.itemId == selectedId) { actions.onSelect(draft.itemId) }
                HorizontalDivider()
            }
        }
        OutlinedButton(
            onClick = actions.onExport,
            enabled = readyCount > 0,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.EXPORT),
        ) { Text(S.EXPORT_BUTTON.format(readyCount)) }
        OutlinedButton(
            onClick = actions.onMarkSent,
            enabled = canMarkSent,
            modifier = Modifier.fillMaxWidth().testTag(UiTags.MARK_SENT),
        ) { Text(S.MARK_SENT.text) }
        TextButton(onClick = actions.onSettings, modifier = Modifier.testTag(UiTags.SETTINGS)) { Text(S.SETTINGS.text) }
        TextButton(onClick = actions.onLock, modifier = Modifier.testTag(UiTags.LOCK)) { Text(S.LOCK_NOW.text) }
    }
}

@Composable
private fun DraftRow(draft: DraftSummary, selected: Boolean, onClick: () -> Unit) {
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
    Column(
        Modifier.fillMaxWidth().background(background).clickable(onClick = onClick).padding(8.dp)
            .testTag(UiTags.draftRow(draft.itemId)),
    ) {
        Text(
            draft.title.ifBlank { S.UNTITLED.text },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall,
        )
        val state = when {
            draft.damaged -> S.STATE_DAMAGED.text
            draft.state == DraftState.READY -> S.STATE_READY.text
            else -> S.STATE_DRAFT.text
        }
        Text("${draft.entryDate} · $state", style = MaterialTheme.typography.bodySmall)
    }
}

private val LIST_WIDTH = 280.dp
