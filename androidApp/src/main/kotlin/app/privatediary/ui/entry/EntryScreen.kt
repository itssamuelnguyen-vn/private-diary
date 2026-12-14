package app.privatediary.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.security.SecureAlertDialog
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.MarkdownView
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.MoodMoon
import app.privatediary.ui.components.rememberDateLabels

/** SPEC 4.5: rendered Markdown; Edit, Favourite, Delete (to the trash). No "share" (1.0); export in phase 3. */
@Composable
fun EntryScreen(vm: EntryViewModel, onEdit: () -> Unit, onBack: () -> Unit) {
    LaunchedEffect(vm) { vm.reload() }
    var confirmDelete by remember { mutableStateOf(false) }
    val e = vm.entry
    val dates = rememberDateLabels()
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).testTag(UiTags.VIEW_SCREEN),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.action_back)) }
                TextButton(onClick = onEdit, modifier = Modifier.testTag(UiTags.VIEW_EDIT)) {
                    Text(stringResource(R.string.view_edit))
                }
                TextButton(onClick = vm::toggleFavorite, modifier = Modifier.testTag(UiTags.VIEW_FAVORITE)) {
                    Text(stringResource(if (e?.isFavorite == true) R.string.view_unfavorite else R.string.favorite))
                }
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag(UiTags.VIEW_DELETE)) {
                    Text(stringResource(R.string.view_delete))
                }
            }
            if (e != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        DateLabels.parse(e.entryDate)?.let { dates.long(it) }.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    e.mood?.let { MoodMoon(it) }
                }
                if (e.title.isNotBlank()) Text(e.title, style = MaterialTheme.typography.headlineSmall)
                if (vm.tags.isNotEmpty()) Text(vm.tags.joinToString(" · ") { it.name })
                MarkdownView(e.body, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
    if (confirmDelete) {
        SecureAlertDialog(
            onDismissRequest = { confirmDelete = false },
            confirmButton = {
                TextButton(
                    onClick = { vm.moveToTrash(onBack) },
                    modifier = Modifier.testTag(UiTags.DIALOG_CONFIRM),
                ) { Text(stringResource(R.string.view_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
            text = { Text(stringResource(R.string.view_delete_confirm)) },
        )
    }
}
