package app.privatediary.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import app.privatediary.security.SessionState
import app.privatediary.ui.calendar.CalendarNav
import app.privatediary.ui.calendar.CalendarScreen
import app.privatediary.ui.calendar.CalendarViewModel
import app.privatediary.ui.components.PickerLockNotice
import app.privatediary.ui.photos.PhotosStoppedNotice
import app.privatediary.ui.search.SearchScreen
import app.privatediary.ui.search.SearchViewModel
import app.privatediary.ui.settings.SettingsNav
import app.privatediary.ui.settings.SettingsScreen
import app.privatediary.ui.settings.SettingsSources
import app.privatediary.ui.stats.StatsScreen
import app.privatediary.ui.stats.StatsViewModel
import app.privatediary.ui.timeline.TimelineNav
import app.privatediary.ui.timeline.TimelineScreen
import app.privatediary.ui.timeline.TimelineViewModel

/** The five main screens (SPEC 4.3), each with the tabs around it. */
internal fun NavGraphBuilder.tabsGraph(nav: NavHostController, deps: Deps, state: SessionState) {
    val open: (String) -> Unit = { nav.navigate(EntryView(it)) }
    composable<Home> {
        Protected(state) {
            val vm = viewModel { TimelineViewModel(deps.entries, deps.tags, deps.insights) }
            TabFrame(MainTab.DIARY, nav::openTab) {
                TimelineScreen(
                    vm,
                    TimelineNav(
                        onOpen = open,
                        onNew = { nav.navigate(Editor()) },
                        onTags = { nav.navigate(Tags) },
                        onTrash = { nav.navigate(Trash) },
                    ),
                    deps.photoLoader,
                ) {
                    // The first screen after an unlock: a picker or photos left by the lock are reported here, once.
                    PickerLockNotice()
                    PhotosStoppedNotice(deps.photos::takeStoppedNotice)
                }
            }
        }
    }
    composable<Calendar> {
        Protected(state) {
            val vm = viewModel { CalendarViewModel(deps.insights) }
            TabFrame(MainTab.CALENDAR, nav::openTab) {
                val calendarNav = CalendarNav(open, onWrite = { nav.navigate(Editor(date = it.toString())) })
                CalendarScreen(vm, deps.photoLoader, calendarNav)
            }
        }
    }
    composable<Search> {
        Protected(state) {
            val vm = viewModel { SearchViewModel(deps.entries, deps.tags) }
            TabFrame(MainTab.SEARCH, nav::openTab) { SearchScreen(vm, deps.photoLoader, onOpen = open) }
        }
    }
    composable<Stats> {
        Protected(state) {
            val vm = viewModel { StatsViewModel(deps.insights) }
            TabFrame(MainTab.STATS, nav::openTab) { StatsScreen(vm) }
        }
    }
    composable<Settings> {
        Protected(state) { TabFrame(MainTab.SETTINGS, nav::openTab) { SettingsTab(nav, deps) } }
    }
}

/** Settings (SPEC 4.15). */
@Composable
private fun SettingsTab(nav: NavHostController, deps: Deps) = SettingsScreen(
    SettingsSources(
        deps.bio,
        deps.themes,
        backupInterrupted = deps.manualBackup::hasInterrupted,
        restoreInterrupted = deps.restore::takeInterrupted,
        importInterrupted = deps.importPackage::takeInterrupted,
        lastBackup = deps.autoBackup::lastBackup,
        display = deps.display,
        reminders = deps.reminders,
        lock = deps.lockSettings,
        secure = deps.secureSettings,
    ),
    SettingsNav(
        onBackup = { nav.navigate(Backup) },
        onLock = { deps.session.lock() },
        onChangePassword = { nav.navigate(ChangePassword) },
        onEnableBio = { nav.navigate(EnableBiometricSettings) },
        onTags = { nav.navigate(Tags) },
        onTrash = { nav.navigate(Trash) },
        onImport = { nav.navigate(ImportTransferPackage) },
        onTemplates = { nav.navigate(Templates) },
        onNewRecoveryKey = { nav.navigate(CreateRecoveryKey) },
        onWipeAfterFailures = { nav.navigate(WipeAfterFailures) },
        onDeleteAll = { nav.navigate(DeleteAll) },
        onExport = { nav.navigate(Export()) },
        onAbout = { nav.navigate(About) },
    ),
)
