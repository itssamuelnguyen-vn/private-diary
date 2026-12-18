package app.privatediary.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftState
import app.privatediary.desktop.ui.AppIconButton
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureDatePickerDialog
import app.privatediary.desktop.ui.Strings
import app.privatediary.desktop.ui.SecureDropdownMenu
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.bottomBorder
import app.privatediary.desktop.ui.focusOutline
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The bar above the writing area (docs/design/desktop-ui.md section 5): the date button (opens the date picker), the
 * Draft | Ready buttons (Ctrl+Enter still switches), save state and word count, favourite, preview, and "…" with
 * "Huỷ bản nháp" (still asks for confirmation).
 */
@Composable
fun EditorTopBar(state: EditorState, actions: EditorActions) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 7d-D K5: in the narrowest window the word count gives way, so the short date is never cut to "T…".
        EditorTopBarRow(state, actions, showWords = maxWidth >= COMPACT_BAR)
    }
}

@Composable
private fun EditorTopBarRow(state: EditorState, actions: EditorActions, showWords: Boolean) {
    val c = AppTheme.colors
    var picking by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT)
            .bottomBorder(c.border)
            .padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The date and the Draft | Ready buttons take all the room the right side leaves; the date label shortens
        // only when the long one does not fit there.
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DateButton(state.entryDate, Modifier.weight(1f, fill = false)) { picking = true }
            StateSegments(state.draftState, actions.onSetReady)
        }
        SaveInfo(state, Modifier, showWords)
        AppIconButton(
            icon = if (state.favorite) AppIcons.StarFilled else AppIcons.Star,
            description = S.FAVORITE.text,
            onClick = { actions.onChange(EditorChange.ToggleFavorite) },
            tag = UiTags.FAVORITE,
            tint = if (state.favorite) c.gold else c.muted,
            selected = state.favorite,
        )
        AppIconButton(
            icon = AppIcons.Eye,
            description = S.PREVIEW.text,
            onClick = { actions.onChange(EditorChange.TogglePreview) },
            tag = UiTags.PREVIEW_TOGGLE,
            tint = if (state.preview) c.accent else c.muted,
            selected = state.preview,
        )
        MoreMenu(actions.onDiscard)
    }
    if (picking) DatePickerFor(state.entryDate, { actions.onChange(EditorChange.Date(it)) }) { picking = false }
}

/**
 * The date button: "Chủ Nhật, 6 tháng 12, 2026" when it fits in the room it is given, else "CN, 6/12"; only when even
 * that does not fit is it cut with "…".
 */
@Composable
private fun DateButton(date: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val style = AppTheme.type.label
    val measurer = rememberTextMeasurer()
    val long = DateLabels.long(date)
    BoxWithConstraints(modifier) {
        val longWidth = with(LocalDensity.current) { measurer.measure(long, style, maxLines = 1).size.width.toDp() }
        val label = if (longWidth + DATE_BUTTON_CHROME <= maxWidth) long else DateLabels.short(date)
        DateButtonContent(label, onClick)
    }
}

@Composable
private fun DateButtonContent(label: String, onClick: () -> Unit) {
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .focusOutline(interaction, shape)
            .clip(shape)
            .background(if (hovered) c.selected else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = DATE_PADDING, vertical = 8.dp)
            .testTag(UiTags.DATE),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Calendar, contentDescription = null, tint = c.muted, modifier = Modifier.size(DATE_ICON))
        Spacer(Modifier.width(DATE_GAP))
        Text(
            label,
            style = AppTheme.type.label,
            color = c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "Nháp | Sẵn sàng gửi": `side` behind, the chosen one on `surface` with a light shadow. */
@Composable
fun StateSegments(state: DraftState, onSetReady: (Boolean) -> Unit) {
    val c = AppTheme.colors
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(c.side).padding(3.dp).testTag(UiTags.READY_TOGGLE),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Segment(S.STATE_DRAFT.text, state == DraftState.DRAFT, UiTags.SEGMENT_DRAFT) { onSetReady(false) }
        Segment(S.NAV_READY.text, state == DraftState.READY, UiTags.SEGMENT_READY) { onSetReady(true) }
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    val raised = if (selected) {
        Modifier.dropShadow(shape, Shadow(radius = 3.dp, color = c.toolbarShadowFar, offset = DpOffset(0.dp, 1.dp)))
    } else {
        Modifier
    }
    Box(
        raised
            .focusOutline(interaction, shape)
            .clip(shape)
            .background(if (selected) c.surface else Color.Transparent)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = { if (!selected) onClick() },
            )
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(tag),
    ) {
        Text(label, style = AppTheme.type.label, color = if (selected) c.text else c.muted, maxLines = 1)
    }
}

/** "✓ Đã lưu · 248 từ" (muted, 12); "Không lưu được" in `danger`. */
@Composable
private fun SaveInfo(state: EditorState, modifier: Modifier, showWords: Boolean) {
    val c = AppTheme.colors
    val (text, color) = when (state.saveStatus) {
        SaveStatus.SAVED -> S.SAVED.text to c.muted
        SaveStatus.UNSAVED -> S.UNSAVED.text to c.muted
        SaveStatus.FAILED -> S.SAVE_FAILED.text to c.danger
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (state.saveStatus == SaveStatus.SAVED) {
            Icon(AppIcons.Check, contentDescription = null, tint = c.muted, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text,
            style = AppTheme.type.caption,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).testTag(UiTags.SAVE_STATUS),
        )
        if (showWords) {
            Text(" · ", style = AppTheme.type.caption, color = c.muted)
            Text(
                S.WORD_COUNT.plural(state.wordCount),
                style = AppTheme.type.caption,
                color = c.muted,
                maxLines = 1,
                modifier = Modifier.testTag(UiTags.WORD_COUNT),
            )
        }
    }
}

@Composable
private fun MoreMenu(onDiscard: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppIconButton(AppIcons.More, S.MORE.text, { open = true }, UiTags.MORE_MENU)
        SecureDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(S.DISCARD.text, style = AppTheme.type.body, color = AppTheme.colors.danger) },
                onClick = {
                    open = false
                    onDiscard()
                },
                modifier = Modifier.testTag(UiTags.DISCARD),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class) // DatePicker state is still experimental in Material 3.
@Composable
private fun DatePickerFor(current: LocalDate, onPick: (LocalDate) -> Unit, onClose: () -> Unit) {
    // 7d-D K6: the picker in the app's language, the week starting on Monday (not the system's English).
    val pickerState = remember(current) {
        DatePickerState(
            locale = Strings.calendarLocale,
            initialSelectedDateMillis = current.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
    }
    SecureDatePickerDialog(
        state = pickerState,
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onClose()
            }) { Text(S.OK.text) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(S.CANCEL.text) } },
    )
}

private val BAR_HEIGHT = 64.dp

/** Below this width of the writing area the top bar leaves out the word count (smallest window: 960 - 64 - 320). */
private val COMPACT_BAR = 600.dp
private val DATE_ICON = 18.dp
private val DATE_GAP = 8.dp
private val DATE_PADDING = 10.dp

/** Everything of the date button around its label: padding on both sides, the calendar icon and the gap after it. */
private val DATE_BUTTON_CHROME = DATE_PADDING * 2 + DATE_ICON + DATE_GAP
