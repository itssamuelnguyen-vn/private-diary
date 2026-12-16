package app.privatediary.ui.export

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.privatediary.domain.ExportMarkdown
import app.privatediary.domain.ExportReport
import app.privatediary.domain.Reauthenticated
import app.privatediary.ui.components.SaveKind
import app.privatediary.ui.components.launchUnlocked
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

sealed interface ExportStep {
    /** The warning and the password. */
    data object Start : ExportStep

    /** The last question; [proof] is the password just typed. */
    class Confirm(val proof: Reauthenticated) : ExportStep

    /** The user said yes, and chooses where to save. */
    class Pick(val proof: Reauthenticated) : ExportStep

    data object Running : ExportStep

    /** Cancelled, until the unfinished document is dealt with: only then can another export begin. */
    data object Stopping : ExportStep

    data class Done(val report: ExportReport) : ExportStep

    data class Failed(val name: String?, val left: ExportMarkdown.Leftover) : ExportStep

    /** The entry could not be read before anything was chosen. */
    data object Unreadable : ExportStep
}

/**
 * Export of the whole diary, or of [entryId] (SPEC 4.5, 4.15). Leaving the screen, by the user or by a lock, cancels
 * the export, which then deletes its document.
 */
class ExportViewModel(
    private val export: ExportMarkdown,
    private val entryId: String?,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {
    var step by mutableStateOf<ExportStep>(ExportStep.Start)
        private set

    /** What is created; a Markdown file until it is known that the entry has photos. */
    var kind by mutableStateOf(if (entryId == null) SaveKind.ZIP else SaveKind.MARKDOWN)
        private set
    private var job: Job? = null

    val wholeDiary: Boolean get() = entryId == null

    /** Says nothing of the content: the name is seen by whoever sees the folder. */
    val suggestedName: String
        get() = "PrivateDiary-" + today() + if (kind == SaveKind.ZIP) "-markdown.zip" else ".md"

    fun verified(proof: Reauthenticated) {
        launchUnlocked(onFailed = { step = ExportStep.Unreadable }) {
            if (entryId != null && export.hasPhotos(entryId)) kind = SaveKind.ZIP
            step = ExportStep.Confirm(proof)
        }
    }

    fun confirmed() {
        val asked = step as? ExportStep.Confirm ?: return
        step = ExportStep.Pick(asked.proof)
    }

    /** Back to the start, from the question or the picker; the password is asked again. */
    fun cancel() {
        val running = job?.takeIf { it.isActive }
        if (running == null) {
            step = ExportStep.Start
            return
        }
        step = ExportStep.Stopping
        viewModelScope.launch {
            running.cancelAndJoin()
            // Otherwise it had finished just before: the document is there, and the screen says so.
            if (step == ExportStep.Stopping) step = ExportStep.Start
        }
    }

    /** The picker answered; null: cancelled, and nothing was created. */
    fun picked(uri: String?) {
        val asked = step as? ExportStep.Pick ?: return
        if (uri == null) return cancel()
        step = ExportStep.Running
        job = viewModelScope.launch {
            step = when (val result = export.run(uri, entryId, asked.proof)) {
                is ExportMarkdown.Result.Done -> ExportStep.Done(result.report)
                is ExportMarkdown.Result.Failed -> ExportStep.Failed(result.name, result.left)
            }
        }
    }
}
