package app.privatediary.ui.components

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.UiTags
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.model.NoOpImageTransformerImpl

/**
 * Rendered Markdown (SPEC 4.5), Compose only (no WebView, SPEC 9.1).
 *
 * Nothing is ever fetched from the network while rendering: an image written as `![](https://…)` is shown as a
 * "[remote image: not loaded]" frame (block and inline images), and the image transformer is the no-op one, so
 * adding an image loader to the app later does not turn remote images on by accident. Links are not previewed;
 * [onOpenLink] (the system browser by default) runs only when the user taps a link, and only for http(s).
 */
@Composable
fun MarkdownView(text: String, modifier: Modifier = Modifier, onOpenLink: ((String) -> Unit)? = null) {
    val system = LocalUriHandler.current
    val open = onOpenLink ?: { uri: String -> system.openUri(uri) }
    val handler = remember(open) { WebLinksOnly(open) }
    val components = remember {
        markdownComponents(
            image = { BlockedImage() },
            inlineImage = { BlockedImage() },
        )
    }
    CompositionLocalProvider(LocalUriHandler provides handler) {
        Column(modifier.verticalScroll(rememberScrollState())) {
            Markdown(content = text, components = components, imageTransformer = NoOpImageTransformerImpl())
        }
    }
}

@Composable
private fun BlockedImage() {
    Text(
        stringResource(R.string.markdown_remote_image),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline)
            .padding(8.dp)
            .testTag(UiTags.MARKDOWN_BLOCKED_IMAGE),
    )
}

/** Opens a tapped link only if it is http(s); other schemes (intent:, file:, content:…) are ignored. */
private class WebLinksOnly(private val open: (String) -> Unit) : UriHandler {
    override fun openUri(uri: String) {
        val scheme = uri.substringBefore(':', "").lowercase()
        if (scheme == "http" || scheme == "https") open(uri)
    }
}
