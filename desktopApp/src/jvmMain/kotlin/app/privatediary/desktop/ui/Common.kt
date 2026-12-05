package app.privatediary.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** A centred column of at most 520 dp for the setup, lock and startup screens. */
@Composable
fun CenteredPanel(tag: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize().testTag(tag)) {
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 520.dp).padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
fun Heading(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall)

/** A warning paragraph in the error colour. */
@Composable
fun Warning(text: String, tag: String) = Text(
    text,
    color = MaterialTheme.colorScheme.error,
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.testTag(tag),
)

@Composable
fun ErrorLine(text: String, tag: String = UiTags.ERROR) = Text(
    text,
    color = MaterialTheme.colorScheme.error,
    style = MaterialTheme.typography.bodySmall,
    modifier = Modifier.testTag(tag),
)

/** "1 min 30 s" style countdown text for a lockout of [ms]. */
fun lockoutText(ms: Long): String {
    val seconds = (ms + MS_PER_SECOND - 1) / MS_PER_SECOND
    return S.LOCKED_OUT.format(seconds / SECONDS_PER_MINUTE, seconds % SECONDS_PER_MINUTE)
}

private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
