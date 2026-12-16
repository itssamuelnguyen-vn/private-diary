package app.privatediary.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.db.TagEntity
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
import app.privatediary.ui.theme.Diary
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.LocalDisplaySettings

private const val MAX_WIDTH_DP = 640

/**
 * SPEC 4.5, docs/design/android-ui.md section 5.4: rendered Markdown in Lora; top bar with back, favourite, edit and a
 * ⋮ menu holding Delete (to the trash, after a confirmation that survives rotation). No "share" (1.0); export in
 * phase 3.
 */
@Composable
fun EntryScreen(vm: EntryViewModel, onEdit: () -> Unit, onBack: () -> Unit, onExport: () -> Unit = {}) {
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
                        MenuEntry(stringResource(R.string.export_one_title), UiTags.VIEW_EXPORT, onClick = onExport),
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
            if (e != null) EntryBody(e, vm.tags)
            if (vm.failed) ActionFailed()
        }
    }
    if (confirmDelete) DeleteDialog(onConfirm = { vm.moveToTrash(onBack) }, onDismiss = { confirmDelete = false })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryBody(e: EntryEntity, tags: List<TagEntity>) {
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
        EntryFooter(e)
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
