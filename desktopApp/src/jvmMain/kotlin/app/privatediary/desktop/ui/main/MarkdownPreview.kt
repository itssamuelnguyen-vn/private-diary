package app.privatediary.desktop.ui.main

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.model.NoOpImageTransformerImpl

/**
 * Markdown preview (SPEC 5.2), Compose only, as on Android (`MarkdownView`): nothing is fetched from the network,
 * a remote image shows as a "not loaded" frame, and a link opens only when clicked and only for http(s).
 */
@Composable
fun MarkdownPreview(text: String, modifier: Modifier = Modifier, onOpenLink: ((String) -> Unit)? = null) {
    val system = LocalUriHandler.current
    val open = onOpenLink ?: { uri: String -> system.openUri(uri) }
    val handler = remember(open) { WebLinksOnly(open) }
    val components = remember {
        markdownComponents(image = { BlockedImage() }, inlineImage = { BlockedImage() })
    }
    CompositionLocalProvider(LocalUriHandler provides handler) {
        Column(modifier.verticalScroll(rememberScrollState()).testTag(UiTags.MARKDOWN_PREVIEW)) {
            Markdown(content = text, components = components, imageTransformer = NoOpImageTransformerImpl())
        }
    }
}

@Composable
private fun BlockedImage() {
    Text(
        S.MARKDOWN_REMOTE_IMAGE.text,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline)
            .padding(8.dp)
            .testTag(UiTags.MARKDOWN_BLOCKED_IMAGE),
    )
}

/** Opens a clicked link only if it is http(s); other schemes (file:, ms-settings:…) are ignored. */
private class WebLinksOnly(private val open: (String) -> Unit) : UriHandler {
    override fun openUri(uri: String) {
        val scheme = uri.substringBefore(':', "").lowercase()
        if (scheme == "http" || scheme == "https") open(uri)
    }
}
