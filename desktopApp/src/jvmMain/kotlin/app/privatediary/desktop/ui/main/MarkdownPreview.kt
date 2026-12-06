package app.privatediary.desktop.ui.main

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.theme.AppTheme
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.NoOpImageTransformerImpl

/**
 * Markdown preview (SPEC 5.2), Compose only, as on Android (`MarkdownView`): nothing is fetched from the network,
 * a remote image shows as a "not loaded" frame, and a link opens only when clicked and only for http(s). The text
 * uses the writing type (Lora 18 / 1.75; docs/design/desktop-ui.md section 5). It does not scroll by itself: the
 * writing column around it does.
 */
@Composable
fun MarkdownPreview(text: String, modifier: Modifier = Modifier, onOpenLink: ((String) -> Unit)? = null) {
    val system = LocalUriHandler.current
    val open = onOpenLink ?: { uri: String -> system.openUri(uri) }
    val handler = remember(open) { WebLinksOnly(open) }
    val components = remember {
        markdownComponents(image = { BlockedImage() }, inlineImage = { BlockedImage() })
    }
    val c = AppTheme.colors
    val body = AppTheme.type.entryBody.copy(color = c.text)
    CompositionLocalProvider(LocalUriHandler provides handler) {
        Column(modifier.testTag(UiTags.MARKDOWN_PREVIEW)) {
            Markdown(
                content = text,
                colors = markdownColor(text = c.text),
                typography = markdownTypography(
                    h1 = body.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
                    h2 = body.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
                    h3 = body.copy(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
                    h4 = body.copy(fontWeight = FontWeight.SemiBold),
                    h5 = body.copy(fontWeight = FontWeight.SemiBold),
                    h6 = body.copy(fontWeight = FontWeight.SemiBold),
                    text = body,
                    paragraph = body,
                    quote = body.copy(color = c.muted),
                    ordered = body,
                    bullet = body,
                    list = body,
                ),
                components = components,
                imageTransformer = NoOpImageTransformerImpl(),
            )
        }
    }
}

@Composable
private fun BlockedImage() {
    Text(
        S.MARKDOWN_REMOTE_IMAGE.text,
        style = AppTheme.type.caption,
        color = AppTheme.colors.muted,
        modifier = Modifier
            .padding(vertical = 4.dp)
            .border(1.dp, AppTheme.colors.border)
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
