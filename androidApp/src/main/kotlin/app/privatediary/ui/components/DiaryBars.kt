package app.privatediary.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import androidx.annotation.StringRes

/**
 * The top bar of every screen but the lock and onboarding screens (docs/design/android-ui.md section 4): back arrow,
 * one-line title, icon actions. Never more than two icon actions: the rest go into a ⋮ menu, so nothing is pushed
 * off screen at 200 % font size.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaryTopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = modifier,
        navigationIcon = {
            if (onBack != null) {
                IconAction(DiaryIcons.Back, stringResource(R.string.action_back), onBack, UiTags.TOP_BAR_BACK)
            }
        },
        actions = actions,
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Diary.colors.bg,
            scrolledContainerColor = Diary.colors.side,
        ),
    )
}

/** An icon-only button (48 dp target) that always tells TalkBack what it does. */
@Composable
fun IconAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Color.Unspecified,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.testTag(tag)) {
        Icon(icon, contentDescription = description, tint = tint.takeOrElse(Diary.colors.text, enabled))
    }
}

@Composable
private fun Color.takeOrElse(default: Color, enabled: Boolean): Color {
    val base = if (this == Color.Unspecified) default else this
    return if (enabled) base else Diary.colors.muted.copy(alpha = DISABLED_ALPHA)
}

private const val DISABLED_ALPHA = 0.6f

/** Kinds of [NoticeBox]. */
enum class NoticeKind { WARNING, NOTE, REMINDER }

/**
 * A boxed message (docs/design/android-ui.md section 4): warnings on `dangerSoft` in `danger`, notes on `noteBg`
 * in `noteInk`, each with its icon, instead of bare red text.
 */
@Composable
fun NoticeBox(text: String, kind: NoticeKind, modifier: Modifier = Modifier, tag: String? = null) {
    val c = Diary.colors
    val (bg, ink, icon) = when (kind) {
        NoticeKind.WARNING -> Triple(c.dangerSoft, c.danger, DiaryIcons.Alert)
        NoticeKind.NOTE -> Triple(c.noteBg, c.noteInk, DiaryIcons.Shield)
        NoticeKind.REMINDER -> Triple(c.goldSoft, c.goldInk, DiaryIcons.Backup)
    }
    Surface(
        color = bg,
        contentColor = ink,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().let { if (tag != null) it.testTag(tag) else it },
    ) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** An empty list (docs/design/android-ui.md section 4): icon, one sentence, an optional action below. */
@Composable
fun EmptyState(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp).testTag(UiTags.EMPTY_STATE),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Diary.colors.muted, modifier = Modifier.size(48.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = Diary.colors.muted,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}

/** A titled card that groups one task of a screen (docs/design/android-ui.md section 5.12). */
@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        color = Diary.colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(1.dp, Diary.colors.border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** Something the user asked for could not be written or read (a full phone, a failing database). */
@Composable
internal fun ActionFailed(@StringRes text: Int = R.string.action_failed) =
    NoticeBox(stringResource(text), NoticeKind.WARNING, tag = UiTags.ACTION_FAILED)
