package app.privatediary.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme

/** Width of the column of the lock, setup and startup screens (docs/design/desktop-ui.md section 6). */
val PANEL_WIDTH: Dp = 380.dp

/** The lock, setup and startup screens: `bg`, a centred column of at most 380 dp, scrolling when the window is low. */
@Composable
fun CenteredPanel(tag: String, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(AppTheme.colors.bg).verticalScroll(rememberScrollState()).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = PANEL_WIDTH + PANEL_PADDING * 2).padding(PANEL_PADDING),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

/** The app icon, rounded, with a soft shadow when [shadow] (76 dp on the lock screen, 30 dp in the navigation). */
@Composable
fun AppLogo(size: Dp, corner: Dp, modifier: Modifier = Modifier, shadow: Boolean = false) {
    val painter = AppIconImage.painter ?: return
    val shape = RoundedCornerShape(corner)
    val shadowed = if (shadow) {
        val shadowSpec = Shadow(radius = 18.dp, color = AppTheme.colors.dialogShadow, offset = DpOffset(0.dp, 6.dp))
        modifier.dropShadow(shape, shadowSpec)
    } else {
        modifier
    }
    Image(painter, contentDescription = null, modifier = shadowed.size(size).clip(shape))
}

/** A screen title in Lora 32 (lock and setup screens), centred. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = AppTheme.type.lockTitle,
    color = AppTheme.colors.text,
    textAlign = TextAlign.Center,
    modifier = modifier.fillMaxWidth(),
)

/** A muted line under a title, centred. */
@Composable
fun Subtitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = AppTheme.type.body,
    color = AppTheme.colors.muted,
    textAlign = TextAlign.Center,
    modifier = modifier.fillMaxWidth(),
)

/** A heading in the interface typeface (20, 600): startup screens, dialogs. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, style = AppTheme.type.heading, color = AppTheme.colors.text, modifier = modifier)

/** A plain paragraph. */
@Composable
fun Paragraph(text: String, modifier: Modifier = Modifier) =
    Text(text, style = AppTheme.type.body, color = AppTheme.colors.text, modifier = modifier)

/** A warning box: `dangerSoft` background, alert icon and `danger` text (no recovery key, OneDrive…). */
@Composable
fun Warning(text: String, tag: String, modifier: Modifier = Modifier) {
    val c = AppTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CONTROL_RADIUS))
            .background(c.dangerSoft)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(AppIcons.Alert, contentDescription = null, tint = c.danger, modifier = Modifier.size(18.dp))
        Text(text, style = AppTheme.type.small, color = c.danger, modifier = Modifier.testTag(tag))
    }
}

/** An error under a field, in `danger` (wrong password, lockout countdown). */
@Composable
fun ErrorLine(text: String, tag: String = UiTags.ERROR, modifier: Modifier = Modifier) = Text(
    text,
    color = AppTheme.colors.danger,
    style = AppTheme.type.small,
    modifier = modifier.testTag(tag),
)

/** A line with a word in the middle ("hoặc"). */
@Composable
fun OrDivider(text: String) {
    val c = AppTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(c.border))
        Text(text, style = AppTheme.type.caption, color = c.muted, modifier = Modifier.padding(horizontal = 12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(c.border))
    }
}

/** A muted, centred footer line (12). */
@Composable
fun FooterLine(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = AppTheme.type.caption,
    color = AppTheme.colors.muted,
    textAlign = TextAlign.Center,
    modifier = modifier.fillMaxWidth(),
)

/** "1 min 30 s" style countdown text for a lockout of [ms]. */
fun lockoutText(ms: Long): String {
    val seconds = (ms + MS_PER_SECOND - 1) / MS_PER_SECOND
    return S.LOCKED_OUT.format(seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
}

private val PANEL_PADDING = 24.dp
private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
