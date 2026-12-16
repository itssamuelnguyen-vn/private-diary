package app.privatediary.ui

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.privatediary.security.SessionState
import app.privatediary.ui.export.ExportScreen
import app.privatediary.ui.export.ExportViewModel
import app.privatediary.ui.settings.AboutScreen
import app.privatediary.ui.settings.LicensesScreen
import app.privatediary.ui.settings.ReauthViewModel
import kotlinx.serialization.Serializable

/** "Export as Markdown" (SPEC 4.5, 4.15): the entry [entryId], or the whole diary. */
@Serializable internal data class Export(val entryId: String? = null)

/** "About" and the open source licences (SPEC 4.15). */
@Serializable internal data object About
@Serializable internal data object Licenses

/** Export and "about", opened from Settings (and the export of one entry from that entry). */
internal fun NavGraphBuilder.exportAndAboutGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    composable<Export> { entry ->
        Protected(state) {
            val vm = viewModel { ExportViewModel(deps.export, entry.toRoute<Export>().entryId) }
            val reauth = viewModel { ReauthViewModel(deps.unlock) }
            ExportScreen(vm, reauth, onBack = { nav.back(entry) })
        }
    }
    composable<About> { entry ->
        Protected(state) { AboutScreen(onLicenses = { nav.navigate(Licenses) }, onBack = { nav.back(entry) }) }
    }
    composable<Licenses> { entry ->
        Protected(state) { LicensesScreen(onBack = { nav.back(entry) }) }
    }
}
