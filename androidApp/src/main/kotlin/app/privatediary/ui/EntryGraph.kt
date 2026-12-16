package app.privatediary.ui

import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.privatediary.security.SessionState
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.editor.EditorScreen
import app.privatediary.ui.editor.EditorViewModel
import app.privatediary.ui.editor.recoveredTitle
import app.privatediary.ui.entry.EntryNav
import app.privatediary.ui.entry.EntryScreen
import app.privatediary.ui.entry.EntryViewModel
import app.privatediary.ui.photos.PhotoViewerScreen
import app.privatediary.ui.photos.PhotoViewerViewModel

/** One entry: view, its photos full screen, editor (SPEC 4.4, 4.5). */
internal fun NavGraphBuilder.entryGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    composable<EntryView> { entry ->
        Protected(state) {
            val id = entry.toRoute<EntryView>().id
            val vm = viewModel { EntryViewModel(id, deps.entries, deps.tags, deps.photos) }
            EntryScreen(
                vm,
                deps.photoLoader,
                EntryNav(
                    onEdit = { nav.navigate(Editor(id)) },
                    onBack = { nav.back(entry) },
                    onPhoto = { nav.navigate(PhotoViewer(id, it)) },
                    onExport = { nav.navigate(Export(id)) },
                ),
            )
        }
    }
    composable<PhotoViewer> { entry ->
        Protected(state) {
            val route = entry.toRoute<PhotoViewer>()
            val vm = viewModel { PhotoViewerViewModel(route.entryId, deps.photos) }
            PhotoViewerScreen(vm, route.index, deps.photoLoader, onBack = { nav.back(entry) })
        }
    }
    composable<Editor> { entry ->
        Protected(state) {
            val route = entry.toRoute<Editor>()
            val vm = viewModel {
                EditorViewModel(
                    route.id,
                    deps.entries,
                    deps.tags,
                    deps.autosave,
                    createSavedStateHandle(),
                    deps.photos,
                    initialDate = route.date?.let(DateLabels::parse),
                    resumeUnsaved = route.unsaved,
                    recoveredTitle = recoveredTitle(nav.context),
                    templateStore = deps.templates,
                )
            }
            EditorScreen(vm, deps.photoLoader, onDone = { nav.back(entry) })
        }
    }
}
