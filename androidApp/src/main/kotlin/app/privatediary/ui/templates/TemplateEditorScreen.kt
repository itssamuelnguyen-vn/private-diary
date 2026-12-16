package app.privatediary.ui.templates

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.ActionFailed
import app.privatediary.ui.components.ContentTextField
import app.privatediary.ui.components.DiaryTopBar
import app.privatediary.ui.editor.LeaveUnsaved
import app.privatediary.ui.editor.SaveFailed
import app.privatediary.ui.theme.Diary

private const val MAX_WIDTH_DP = 720

/** One template (SPEC 4.15): a name and a Markdown text, saved by itself like an entry. */
@Composable
fun TemplateEditorScreen(vm: TemplateEditorViewModel, onDone: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val leave = { if (vm.saveFailed) asking = true else vm.saveAndLeave(onDone = onDone) }
    BackHandler(onBack = leave)
    if (asking) {
        LeaveUnsaved(onLeave = { vm.saveAndLeave(dropUnsaved = true, onDone = onDone) }, onStay = { asking = false })
    }
    Scaffold(topBar = { DiaryTopBar(stringResource(R.string.templates_edit_title), onBack = leave) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = MAX_WIDTH_DP.dp)) {
                if (vm.saveFailed) {
                    val text =
                        if (vm.fromBeforeLock) R.string.template_unsaved_after_lock else R.string.template_save_failed
                    SaveFailed(text, vm::retrySave)
                }
                if (vm.loadFailed) ActionFailed(R.string.insights_failed)
                // Not before it is read: what is typed until then would be replaced by it.
                if (vm.loaded) TemplateFields(vm)
            }
        }
    }
}

@Composable
private fun TemplateFields(vm: TemplateEditorViewModel) {
    ContentTextField(
        vm.name,
        UiTags.TEMPLATE_NAME,
        Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.templates_name_hint),
        singleLine = true,
        textStyle = Diary.styles.entryTitle.copy(color = Diary.colors.text),
        imeAction = ImeAction.Next,
        plain = true,
    )
    ContentTextField(
        vm.body,
        UiTags.TEMPLATE_BODY,
        Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.templates_body_hint),
        textStyle = Diary.styles.body.copy(color = Diary.colors.text),
        plain = true,
    )
}
