package app.privatediary.desktop.ui.main

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.privatediary.desktop.outbox.DraftAttachment
import app.privatediary.desktop.ui.S
import app.privatediary.desktop.ui.UiTags
import app.privatediary.desktop.ui.dashedBorder
import app.privatediary.desktop.ui.focusOutline
import app.privatediary.desktop.ui.icons.AppIcons
import app.privatediary.desktop.ui.theme.AppTheme

/**
 * The draft's images as 168×116 tiles that wrap, then a dashed "Thêm ảnh" tile (docs/design/desktop-ui.md section 5).
 * "Bỏ" appears on a tile while the pointer is on it or while it has the keyboard focus (Tab reaches it, with a
 * focus outline); it is always there for screen readers.
 */
@OptIn(ExperimentalLayoutApi::class) // FlowRow
@Composable
fun AttachmentGrid(
    attachments: List<DraftAttachment>,
    thumbnails: Map<String, ImageBitmap>,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (att in attachments) ImageTile(att.id, thumbnails[att.id]) { onRemove(att.id) }
            AddImageTile(onAdd)
        }
        Text(S.DROP_IMAGES_HINT.text, style = AppTheme.type.caption, color = AppTheme.colors.muted)
    }
}

@Composable
private fun ImageTile(attachmentId: String, bitmap: ImageBitmap?, onRemove: () -> Unit) {
    val c = AppTheme.colors
    val tile = remember { MutableInteractionSource() }
    val button = remember { MutableInteractionSource() }
    val hovered by tile.collectIsHoveredAsState()
    val focused by button.collectIsFocusedAsState()
    Box(
        Modifier.size(TILE_WIDTH, TILE_HEIGHT).clip(RoundedCornerShape(TILE_RADIUS)).background(c.side).hoverable(tile),
    ) {
        if (bitmap != null) {
            Image(
                bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val shape = RoundedCornerShape(8.dp)
        Text(
            S.REMOVE.text,
            style = AppTheme.type.caption,
            color = c.text,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .alpha(if (hovered || focused) 1f else 0f)
                .focusOutline(button, shape)
                .clip(shape)
                .background(c.surface)
                .clickable(interactionSource = button, indication = null, role = Role.Button, onClick = onRemove)
                .padding(horizontal = 8.dp, vertical = 3.dp)
                .testTag(UiTags.removeImage(attachmentId)),
        )
    }
}

@Composable
private fun AddImageTile(onAdd: () -> Unit) {
    val c = AppTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(TILE_RADIUS)
    Column(
        Modifier
            .size(TILE_WIDTH, TILE_HEIGHT)
            .focusOutline(interaction, shape)
            .clip(shape)
            .dashedBorder(c.border, TILE_RADIUS)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onAdd)
            .testTag(UiTags.ADD_IMAGES),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(AppIcons.Image, contentDescription = null, tint = c.muted, modifier = Modifier.size(22.dp))
        Text(S.ADD_IMAGES.text, style = AppTheme.type.small, color = c.muted, modifier = Modifier.padding(top = 6.dp))
    }
}

private val TILE_WIDTH = 168.dp
private val TILE_HEIGHT = 116.dp
private val TILE_RADIUS = 12.dp
