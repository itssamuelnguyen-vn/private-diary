package app.privatediary.ui

import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.privatediary.security.SessionState
import app.privatediary.ui.editor.recoveredTitle
import app.privatediary.ui.templates.TemplateEditorScreen
import app.privatediary.ui.templates.TemplateEditorViewModel
import app.privatediary.ui.templates.TemplatesScreen
import app.privatediary.ui.templates.TemplatesViewModel

/** The templates (SPEC 4.4, 4.15), opened from Settings. */
internal fun NavGraphBuilder.templatesGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    composable<Templates> { entry ->
        Protected(state) {
            val vm = viewModel { TemplatesViewModel(deps.templates) }
            TemplatesScreen(vm, onBack = { nav.back(entry) }, onEdit = { nav.navigate(TemplateEdit(it)) })
        }
    }
    composable<TemplateEdit> { entry ->
        Protected(state) {
            val route = entry.toRoute<TemplateEdit>()
            val vm = viewModel {
                TemplateEditorViewModel(
                    route.id,
                    deps.templates,
                    deps.autosave,
                    createSavedStateHandle(),
                    resumeUnsaved = route.unsaved,
                    recoveredName = recoveredTitle(nav.context),
                )
            }
            TemplateEditorScreen(vm, onDone = { nav.back(entry) })
        }
    }
}
