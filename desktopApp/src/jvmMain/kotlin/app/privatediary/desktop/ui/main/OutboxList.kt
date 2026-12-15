package app.privatediary.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.outbox.DraftSummary
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.endBorder
import app.privatediary.desktop.ui.focusOutline
import app.privatediary.desktop.ui.theme.AppTheme

/** Width of the list column. */
val LIST_WIDTH: Dp = 320.dp

/**
 * The list column (docs/design/desktop-ui.md section 5): title and count for the [filter], then the drafts grouped
 * by month of their entry date (newest first), each as a card with the day, title, excerpt, state and extras.
 */
@Composable
fun OutboxList(drafts: List<DraftSummary>, selectedId: String?, filter: OutboxFilter, onSelect: (String) -> Unit) {
    val c = AppTheme.colors
    val groups = remember(drafts) { groupByMonth(drafts) }
    Column(
        Modifier
            .width(LIST_WIDTH)
            .fillMaxHeight()
            .background(c.bg)
            .endBorder(c.border)
            .padding(horizontal = 14.dp, vertical = 24.dp)
            .testTag(UiTags.OUTBOX_LIST),
    ) {
        Column(Modifier.padding(horizontal = 10.dp)) {
            val title = if (filter == OutboxFilter.ALL) S.LIST_TITLE_ALL.text else S.NAV_READY.text
            Text(title, style = AppTheme.type.heading, color = c.text, modifier = Modifier.testTag(UiTags.LIST_TITLE))
            val subtitle = if (filter == OutboxFilter.ALL) S.LIST_SUBTITLE_ALL else S.LIST_SUBTITLE_READY
            Text(subtitle.plural(drafts.size), style = AppTheme.type.small, color = c.muted)
        }
        if (drafts.isEmpty()) {
            Text(
                S.OUTBOX_EMPTY.text,
                style = AppTheme.type.small,
                color = c.muted,
                modifier = Modifier.padding(start = 10.dp, top = 24.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((month, items) in groups) {
                item(key = "month-$month-${items.first().itemId}") { MonthLabel(month) }
                items(items, key = { it.itemId }) { draft ->
                    DraftCard(draft, draft.itemId == selectedId) { onSelect(draft.itemId) }
                }
            }
        }
    }
}

/** Newest entry date first (damaged drafts, with no date, last), in runs of one month each. */
internal fun groupByMonth(drafts: List<DraftSummary>): List<Pair<String, List<DraftSummary>>> {
    val sorted = drafts.sortedWith(
        compareByDescending<DraftSummary> { DateLabels.parse(it.entryDate) != null }
            .thenByDescending { it.entryDate }
            .thenByDescending { it.itemId },
    )
    val runs = mutableListOf<Pair<String, MutableList<DraftSummary>>>()
    for (draft in sorted) {
        val month = DateLabels.parse(draft.entryDate)?.let(DateLabels::month).orEmpty()
        if (runs.lastOrNull()?.first == month) runs.last().second += draft else runs += month to mutableListOf(draft)
    }
    return runs
}

@Composable
private fun MonthLabel(month: String) {
    if (month.isEmpty()) return
    Text(
        month,
        style = AppTheme.type.groupLabel,
        color = AppTheme.colors.muted,
        modifier = Modifier.padding(start = 10.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun DraftCard(draft: DraftSummary, selected: Boolean, onClick: () -> Unit) {
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(CARD_RADIUS)
    val background = when {
        selected -> c.selected
        hovered -> c.selected.copy(alpha = HOVER_ALPHA)
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .focusOutline(interaction, shape)
            .clip(shape)
            .background(background)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(UiTags.draftRow(draft.itemId)),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DayColumn(draft.entryDate)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                draft.title.ifBlank { S.UNTITLED.text },
                style = AppTheme.type.cardTitle,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (draft.excerpt.isNotEmpty()) {
                Text(
                    draft.excerpt,
                    style = AppTheme.type.small,
                    color = c.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StateChip(draft)
                extras(draft)?.let {
                    Text(
                        it,
                        style = AppTheme.type.tiny,
                        color = c.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DayColumn(entryDate: String) {
    val date = DateLabels.parse(entryDate)
    Column(Modifier.width(DAY_WIDTH), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            date?.dayOfMonth?.toString() ?: "—",
            style = AppTheme.type.listDay,
            color = AppTheme.colors.text,
            textAlign = TextAlign.Center,
        )
        if (date != null) Text(DateLabels.weekdayShort(date), style = AppTheme.type.tiny, color = AppTheme.colors.muted)
    }
}

/** "Nháp", "Sẵn sàng" or "Bị hỏng" as a pill. */
@Composable
fun StateChip(draft: DraftSummary, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    val (text, background, ink) = when {
        draft.damaged -> Triple(S.STATE_DAMAGED.text, c.dangerSoft, c.danger)
        draft.state == DraftState.READY -> Triple(S.STATE_READY.text, c.chipReady, c.chipReadyInk)
        else -> Triple(S.STATE_DRAFT.text, c.chipDraft, c.chipDraftInk)
    }
    Text(
        text,
        style = AppTheme.type.tiny,
        color = ink,
        modifier = modifier
            .clip(RoundedCornerShape(PILL))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** "2 ảnh · #biển #Đà Lạt": image count and the first tags, or null when there is neither. */
private fun extras(draft: DraftSummary): String? {
    val parts = buildList {
        if (draft.attachmentCount > 0) add(S.IMAGE_COUNT.plural(draft.attachmentCount))
        if (draft.tags.isNotEmpty()) add(draft.tags.take(MAX_TAGS).joinToString(" ") { S.TAG_CHIP.format(it) })
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private val CARD_RADIUS = 12.dp
private val DAY_WIDTH = 40.dp
private val PILL = 999.dp
private const val HOVER_ALPHA = 0.6f
private const val MAX_TAGS = 2
