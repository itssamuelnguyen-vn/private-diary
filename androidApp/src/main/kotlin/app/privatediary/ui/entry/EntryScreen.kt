package app.privatediary.ui.entry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.db.TagEntity
import app.privatediary.domain.PhotoInfo
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ActionFailed
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.DiaryTopBar
import app.privatediary.ui.components.IconAction
import app.privatediary.ui.components.MarkdownView
import app.privatediary.ui.components.MenuEntry
import app.privatediary.ui.components.MoodMoon
import app.privatediary.ui.components.OverflowMenu
import app.privatediary.ui.components.moodName
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.photos.EncryptedPhoto
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.photos.PhotoSizes
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.LocalDisplaySettings

private const val MAX_WIDTH_DP = 640
private const val GRID_COLUMNS = 3

/** Where the entry view leads. [onPhoto] opens the full-screen viewer at a photo's index. */
class EntryNav(
    val onEdit: () -> Unit,
    val onBack: () -> Unit,
    val onPhoto: (Int) -> Unit,
    val onExport: () -> Unit = {},
)

/**
 * SPEC 4.5, docs/design/android-ui.md section 5.4: rendered Markdown in Lora, then the photo grid (tap: full screen,
 * phase 3a); top bar with back, favourite, edit and a ⋮ menu holding Delete (to the trash, after a confirmation that
 * survives rotation). No "share" (1.0); "export this entry" is in the ⋮ menu (phase 3e-2).
 */
@Composable
fun EntryScreen(vm: EntryViewModel, loader: PhotoLoader, nav: EntryNav) {
    val onEdit = nav.onEdit
    val onBack = nav.onBack
    LaunchedEffect(vm) { vm.reload() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val e = vm.entry
    Scaffold(
        topBar = {
            DiaryTopBar("", onBack = onBack) {
                val favorite = e?.isFavorite == true
                IconAction(
                    if (favorite) DiaryIcons.StarFilled else DiaryIcons.Star,
                    stringResource(if (favorite) R.string.view_unfavorite else R.string.editor_favorite_on),
                    vm::toggleFavorite,
                    UiTags.VIEW_FAVORITE,
                    tint = if (favorite) Diary.colors.gold else Diary.colors.text,
                )
                IconAction(DiaryIcons.Edit, stringResource(R.string.view_edit), onEdit, UiTags.VIEW_EDIT)
                OverflowMenu(
                    listOf(
                        MenuEntry(
                            stringResource(R.string.export_one_title),
                            UiTags.VIEW_EXPORT,
                            onClick = nav.onExport,
                        ),
                        MenuEntry(stringResource(R.string.view_delete), UiTags.VIEW_DELETE, danger = true) {
                            confirmDelete = true
                        },
                    ),
                )
            }
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).testTag(UiTags.VIEW_SCREEN),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (e != null) EntryBody(e, vm.tags) { PhotoGrid(vm.photos, loader, nav.onPhoto) }
            if (vm.failed) ActionFailed()
        }
    }
    if (confirmDelete) DeleteDialog(onConfirm = { vm.moveToTrash(onBack) }, onDismiss = { confirmDelete = false })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryBody(e: EntryEntity, tags: List<TagEntity>, photos: @Composable () -> Unit) {
    val dates = rememberDateLabels()
    val c = Diary.colors
    Column(
        Modifier.widthIn(max = MAX_WIDTH_DP.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                DateLabels.parse(e.entryDate)?.let { dates.long(it) }.orEmpty(),
                style = MaterialTheme.typography.labelLarge,
                color = c.muted,
                modifier = Modifier.weight(1f, fill = false),
            )
            e.mood?.takeIf { LocalDisplaySettings.current.moodEnabled }?.let {
                MoodMoon(it)
                Text(moodName(it), style = MaterialTheme.typography.labelLarge, color = c.muted)
            }
        }
        if (e.title.isNotBlank()) Text(e.title, style = Diary.styles.entryTitle)
        if (tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tags.forEach { tag ->
                    Surface(color = c.accentSoft, contentColor = c.accentInk, shape = MaterialTheme.shapes.extraLarge) {
                        Text(
                            tag.name,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
        MarkdownView(e.body, Modifier.fillMaxWidth(), scrollable = false)
        photos()
        EntryFooter(e)
    }
}

/**
 * The photos, three to a row, square, in their order (SPEC 4.5); a tap opens the viewer at that photo. The page is one
 * scrolling column, so every row exists, but only the rows on screen load and hold their images (review phase-3a #2).
 */
@Composable
private fun PhotoGrid(photos: List<PhotoInfo>, loader: PhotoLoader, onPhoto: (Int) -> Unit) {
    if (photos.isEmpty()) return
    val open = stringResource(R.string.view_photo_open)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        photos.chunked(GRID_COLUMNS).forEachIndexed { row, cells ->
            var onScreen by remember { mutableStateOf(false) }
            Row(
                // Clipped by the scrolling page: empty while the row is outside it.
                Modifier.onGloballyPositioned { onScreen = !it.boundsInWindow().isEmpty },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                cells.forEachIndexed { column, photo ->
                    val index = row * GRID_COLUMNS + column
                    EncryptedPhoto(
                        photo.id,
                        PhotoSizes.GRID,
                        loader,
                        stringResource(R.string.photo_description, index + 1),
                        Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = open, role = Role.Button) { onPhoto(index) }
                            .testTag(UiTags.VIEW_PHOTO_PREFIX + index),
                        visible = onScreen,
                    )
                }
                repeat(GRID_COLUMNS - cells.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun EntryFooter(e: EntryEntity) {
    val c = Diary.colors
    Row(
        Modifier.padding(top = 8.dp, bottom = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            pluralStringResource(R.plurals.editor_words, e.wordCount, e.wordCount),
            style = MaterialTheme.typography.bodySmall,
            color = c.muted,
        )
        if (e.origin == ORIGIN_DESKTOP) {
            Icon(DiaryIcons.Laptop, contentDescription = null, tint = c.muted, modifier = Modifier.size(14.dp))
            Text(
                stringResource(R.string.timeline_from_laptop),
                style = MaterialTheme.typography.bodySmall,
                color = c.muted,
            )
        }
    }
}

@Composable
private fun DeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    SecureAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = Diary.colors.danger),
                modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
            ) { Text(stringResource(R.string.view_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
        icon = { Icon(DiaryIcons.Delete, contentDescription = null, tint = Diary.colors.danger) },
        text = { Text(stringResource(R.string.view_delete_confirm)) },
    )
}

private const val ORIGIN_DESKTOP = "desktop"
