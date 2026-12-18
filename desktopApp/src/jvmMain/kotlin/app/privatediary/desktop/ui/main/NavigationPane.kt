package app.privatediary.desktop.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.AppLogo
import app.privatediary.desktop.ui.CONTROL_RADIUS
import app.privatediary.desktop.ui.DISABLED_ALPHA
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.SecureTooltip
import app.privatediary.desktop.ui.TooltipSide
import app.privatediary.desktop.ui.Strings
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.endBorder
import app.privatediary.desktop.ui.focusOutline
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme

/** Width of the navigation column, and of the icon rail it becomes in a narrow window. */
val NAV_WIDTH: Dp = 232.dp
val RAIL_WIDTH: Dp = 64.dp

/**
 * The navigation column (docs/design/desktop-ui.md section 5): logo, "+ Bài mới", the two lists (all drafts, Ready),
 * the export button with the number of Ready drafts, "mark as sent" while this session has an export, Settings and
 * Lock. As a [rail] (window narrower than 1100 dp) only icons remain, each named for screen readers and in a tooltip.
 */
@Composable
fun NavigationPane(
    rail: Boolean,
    filter: OutboxFilter,
    allCount: Int,
    readyCount: Int,
    canMarkSent: Boolean,
    actions: NavigationActions,
) {
    val c = AppTheme.colors
    Column(
        Modifier
            .width(if (rail) RAIL_WIDTH else NAV_WIDTH)
            .fillMaxHeight()
            .background(c.side)
            .endBorder(c.border)
            .padding(vertical = 20.dp, horizontal = if (rail) 10.dp else 14.dp)
            .testTag(UiTags.NAVIGATION),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = if (rail) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Brand(rail)
        Spacer(Modifier.height(14.dp))
        NewDraftButton(rail, actions.onNew)
        Spacer(Modifier.height(14.dp))
        if (!rail) GroupLabel(S.OUTBOX_GROUP.text)
        NavItem(AppIcons.Drafts, S.NAV_ALL_DRAFTS.text, UiTags.NAV_ALL, rail, allCount, filter == OutboxFilter.ALL) {
            actions.onFilter(OutboxFilter.ALL)
        }
        NavItem(AppIcons.Send, S.NAV_READY.text, UiTags.NAV_READY, rail, readyCount, filter == OutboxFilter.READY) {
            actions.onFilter(OutboxFilter.READY)
        }
        Spacer(Modifier.weight(1f))
        ExportButton(rail, readyCount, actions.onExport)
        if (canMarkSent) MarkSentButton(rail, actions.onMarkSent)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        Spacer(Modifier.height(6.dp))
        NavItem(AppIcons.Settings, S.SETTINGS.text, UiTags.SETTINGS, rail, onClick = actions.onSettings)
        NavItem(
            AppIcons.Lock,
            S.LOCK_NOW.text,
            UiTags.LOCK,
            rail,
            hint = S.SHORTCUT_LOCK.text,
            onClick = actions.onLock,
        )
    }
}

@Composable
private fun Brand(rail: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppLogo(size = LOGO, corner = LOGO_CORNER)
        if (!rail) Text(S.APP_TITLE.text, style = AppTheme.type.brand, color = AppTheme.colors.text)
    }
}

@Composable
private fun NewDraftButton(rail: Boolean, onNew: () -> Unit) {
    val c = AppTheme.colors
    val label = S.NEW_DRAFT.text
    val colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)
    val shape = RoundedCornerShape(CONTROL_RADIUS)
    if (rail) {
        SecureTooltip(side = TooltipSide.END, text = S.WITH_SHORTCUT.format(label, S.SHORTCUT_NEW.text)) {
            Button(
                onClick = onNew,
                shape = shape,
                colors = colors,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .size(RAIL_BUTTON)
                    .testTag(UiTags.NEW_DRAFT)
                    .semantics { contentDescription = label },
            ) { Icon(AppIcons.Plus, contentDescription = null, modifier = Modifier.size(20.dp)) }
        }
    } else {
        Button(
            onClick = onNew,
            shape = shape,
            colors = colors,
            contentPadding = PaddingValues(horizontal = 14.dp),
            modifier = Modifier.fillMaxWidth().height(42.dp).testTag(UiTags.NEW_DRAFT),
        ) {
            Icon(AppIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = AppTheme.type.button, modifier = Modifier.weight(1f))
            Text(
                S.SHORTCUT_NEW.text,
                style = AppTheme.type.tiny,
                color = c.onAccent.copy(alpha = HINT_ALPHA),
                modifier = Modifier.clearAndSetSemantics { },
            )
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text.uppercase(Strings.locale),
        style = AppTheme.type.groupLabel,
        color = AppTheme.colors.muted,
        modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
    )
}

/** One entry of the column: icon, label, count or shortcut hint at the end; `selected` background when chosen. */
@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    tag: String,
    rail: Boolean,
    count: Int? = null,
    selected: Boolean = false,
    hint: String? = null,
    onClick: () -> Unit,
) {
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(10.dp)
    val background = when {
        selected -> c.selected
        hovered -> c.selected.copy(alpha = HOVER_ALPHA)
        else -> Color.Transparent
    }
    val item = Modifier
        .then(if (rail) Modifier.size(RAIL_BUTTON) else Modifier.fillMaxWidth().height(ITEM_HEIGHT))
        .focusOutline(interaction, shape)
        .clip(shape)
        .background(background)
        .hoverable(interaction)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .semantics { this.selected = selected }
        .testTag(tag)
    val tooltip = listOfNotNull(label, count?.toString(), hint).joinToString(" · ")
    val iconTint = if (selected) c.text else c.muted
    if (rail) {
        SecureTooltip(side = TooltipSide.END, text = tooltip) {
            Box(item.semantics { contentDescription = tooltip }, contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
        }
    } else {
        Row(item.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                label,
                style = AppTheme.type.body,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            (count?.toString() ?: hint)?.let { Text(it, style = AppTheme.type.caption, color = c.muted) }
        }
    }
}

/**
 * "Xuất gói" with the number of Ready drafts on a gold badge; faded and disabled when there is none. Its tooltip and
 * accessible name give the full "Xuất gói sang điện thoại (N)" ([S.EXPORT_BUTTON]).
 */
@Composable
private fun ExportButton(rail: Boolean, readyCount: Int, onExport: () -> Unit) {
    val c = AppTheme.colors
    val name = S.EXPORT_BUTTON.format(readyCount)
    val enabled = readyCount > 0
    val shape = RoundedCornerShape(CONTROL_RADIUS)
    val modifier = Modifier
        .alpha(if (enabled) 1f else DISABLED_ALPHA)
        .semantics { text = AnnotatedString(name) }
        .testTag(UiTags.EXPORT)
    OutlinedButton(
        onClick = onExport,
        enabled = enabled,
        shape = shape,
        border = BorderStroke(1.dp, c.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = c.surface,
            contentColor = c.text,
            disabledContainerColor = c.surface,
            disabledContentColor = c.text,
        ),
        contentPadding = PaddingValues(horizontal = if (rail) 0.dp else 12.dp),
        modifier = if (rail) modifier.size(RAIL_BUTTON) else modifier.fillMaxWidth().height(44.dp),
    ) {
        Box(Modifier.clearAndSetSemantics { }) {
            if (rail) {
                SecureTooltip(side = TooltipSide.END, text = name) {
                    Box {
                        Icon(AppIcons.Phone, contentDescription = null, modifier = Modifier.size(20.dp))
                        if (readyCount > 0) Badge(readyCount, Modifier.align(Alignment.TopEnd).padding(start = 12.dp))
                    }
                }
            } else {
                SecureTooltip(side = TooltipSide.END, text = name) { ExportLabel(readyCount) }
            }
        }
    }
}

/** The export button in the full-width column: phone icon, "Xuất gói", the badge (the full name is in the tooltip). */
@Composable
internal fun ExportLabel(readyCount: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(AppIcons.Phone, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            S.EXPORT_TO_PHONE.text,
            style = AppTheme.type.small,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).testTag(UiTags.EXPORT_LABEL),
        )
        // 7d-D K16c: no "0" on the dimmed button; the badge shows only what is ready (as on the narrow rail).
        if (readyCount > 0) Badge(readyCount)
    }
}

@Composable
private fun MarkSentButton(rail: Boolean, onMarkSent: () -> Unit) {
    val c = AppTheme.colors
    val label = S.MARK_SENT.text
    OutlinedButton(
        onClick = onMarkSent,
        shape = RoundedCornerShape(CONTROL_RADIUS),
        border = BorderStroke(1.dp, c.border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.surface, contentColor = c.text),
        contentPadding = PaddingValues(horizontal = if (rail) 0.dp else 12.dp),
        modifier = (if (rail) Modifier.size(RAIL_BUTTON) else Modifier.fillMaxWidth().height(40.dp))
            .testTag(UiTags.MARK_SENT),
    ) {
        if (rail) {
            SecureTooltip(side = TooltipSide.END, text = label) {
                Icon(AppIcons.Check, contentDescription = label, modifier = Modifier.size(20.dp))
            }
        } else {
            Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = AppTheme.type.small, modifier = Modifier.weight(1f))
        }
    }
}

/** A gold count badge (`goldSoft` / `goldInk`). */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Text(
        count.toString(),
        style = AppTheme.type.tiny,
        color = c.goldInk,
        modifier = modifier
            .clip(RoundedCornerShape(PILL))
            .background(c.goldSoft)
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

private val LOGO = 30.dp
private val LOGO_CORNER = 8.dp
private val RAIL_BUTTON = 44.dp
private val ITEM_HEIGHT = 38.dp
private val PILL = 999.dp
private const val HOVER_ALPHA = 0.6f
private const val HINT_ALPHA = 0.7f
