package app.privatediary.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.theme.Diary

/** Widest column of a form screen (docs/design/android-ui.md section 4); the lock screen uses [LOCK_WIDTH]. */
val FORM_WIDTH: Dp = 560.dp

/** The lock screen's column (docs/design/android-ui.md section 5.1). */
val LOCK_WIDTH: Dp = 380.dp

/**
 * Common screen frame (docs/design/android-ui.md section 4), edge-to-edge (SPEC 1.5), scrollable for large font
 * sizes, centred with a maximum width for large screens (no orientation lock).
 *
 * - With [onBack]: a top bar with the back arrow and [title] (backup and the other inner screens); with only [topBar],
 *   the same without the arrow (Settings, a tab).
 * - Without: the title in Lora above the content (lock, onboarding, startup checks). [hero] adds the app icon and
 *   centres the column vertically when there is room; [step] is a small "Bước 2/5" line above the title.
 */
@Composable
fun Screen(
    title: String,
    tag: String? = null,
    onBack: (() -> Unit)? = null,
    topBar: Boolean = onBack != null,
    hero: Boolean = false,
    step: String? = null,
    maxWidth: Dp = FORM_WIDTH,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tagged = if (tag != null) Modifier.testTag(tag) else Modifier
    if (topBar) {
        Scaffold(modifier = tagged, topBar = { DiaryTopBar(title, onBack) }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.widthIn(max = maxWidth).fillMaxWidth().padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    content = content,
                )
            }
        }
        return
    }
    BoxWithConstraints(tagged.fillMaxSize().safeDrawingPadding().imePadding()) {
        val minHeight = maxHeight
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = maxWidth).fillMaxWidth().heightIn(min = if (hero) minHeight else 0.dp)
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(
                    16.dp,
                    if (hero) Alignment.CenterVertically else Alignment.Top,
                ),
            ) {
                if (hero) AppIcon(Modifier.align(Alignment.CenterHorizontally))
                if (step != null) {
                    Text(
                        step,
                        style = MaterialTheme.typography.labelMedium,
                        color = Diary.colors.muted,
                        modifier = if (hero) Modifier.align(Alignment.CenterHorizontally) else Modifier,
                    )
                }
                Text(
                    title,
                    style = if (hero) MaterialTheme.typography.displaySmall else Diary.styles.entryTitle,
                    modifier = if (hero) Modifier.align(Alignment.CenterHorizontally) else Modifier,
                )
                content()
            }
        }
    }
}

/** The app icon (the launcher's two layers), 72 dp with rounded corners. Decorative: TalkBack skips it. */
@Composable
fun AppIcon(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.ic_launcher_foreground),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(72.dp)
            .clip(RoundedCornerShape(20.dp))
            .paint(painterResource(R.drawable.ic_launcher_background), contentScale = ContentScale.Crop),
    )
}

@Composable
fun ErrorText(text: String, tag: String) {
    Text(
        text,
        color = Diary.colors.danger,
        style = MaterialTheme.typography.bodyMedium,
        // Read out by TalkBack as it appears, not only when the user moves to it.
        modifier = Modifier.testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
    )
}
