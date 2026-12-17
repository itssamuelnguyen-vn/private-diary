package app.privatediary.ui.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.ui.UiTags
import app.privatediary.ui.components.DiaryTopBar
import app.privatediary.ui.components.IconAction
import app.privatediary.ui.components.NoticeBox
import app.privatediary.ui.components.NoticeKind
import app.privatediary.ui.components.rememberDateLabels
import app.privatediary.ui.photos.PhotoLoader
import app.privatediary.ui.theme.DiaryIcons
import app.privatediary.ui.theme.LocalDisplaySettings
import java.time.LocalDate
import java.time.YearMonth

private const val MAX_WIDTH_DP = 640

/** Where the calendar leads: an entry, or a new one about a chosen day. */
class CalendarNav(val onOpen: (String) -> Unit, val onWrite: (LocalDate) -> Unit)

/**
 * SPEC 4.6, docs/design/android-ui.md section 5.7: one month, a dot on the days with entries; a day opens the sheet
 * with its entries and "write for this day". Scrolls when the month does not fit (landscape, large fonts).
 */
@Composable
fun CalendarScreen(vm: CalendarViewModel, loader: PhotoLoader, nav: CalendarNav) {
    LaunchedEffect(vm) { vm.refresh() }
    val dates = rememberDateLabels()
    val today = vm.today()
    Scaffold(
        topBar = {
            DiaryTopBar(stringResource(R.string.calendar_title), onBack = null) {
                if (vm.month != YearMonth.from(today)) {
                    TextButton({ vm.show(YearMonth.from(today)) }, Modifier.testTag(UiTags.CALENDAR_TODAY)) {
                        Text(stringResource(R.string.calendar_today))
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = MAX_WIDTH_DP.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MonthBar(dates.month(vm.month.atDay(1)), { vm.show(vm.month.plusMonths(it)) })
                if (vm.failed) {
                    NoticeBox(stringResource(R.string.insights_failed), NoticeKind.WARNING, tag = UiTags.INSIGHTS_ERROR)
                }
                val settings = LocalDisplaySettings.current
                val marks =
                    if (settings.moodEnabled) vm.marks else vm.marks.mapValues { (_, mark) -> mark.copy(mood = null) }
                MonthGrid(MonthView(vm.month, marks, today, settings.weekStart), dates, vm::open)
            }
        }
    }
    vm.day?.let { day ->
        DaySheet(dates.long(day), vm.dayEntries, dates, loader, vm::closeDay, nav.onOpen) { nav.onWrite(day) }
    }
}

/** ‹ THÁNG 12, 2026 › */
@Composable
private fun MonthBar(label: String, onMove: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconAction(
            DiaryIcons.Back,
            stringResource(R.string.calendar_previous),
            { onMove(-1) },
            UiTags.CALENDAR_PREVIOUS,
        )
        Text(
            label,
            Modifier.weight(1f).testTag(UiTags.CALENDAR_MONTH),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        IconAction(DiaryIcons.ChevronRight, stringResource(R.string.calendar_next), { onMove(1) }, UiTags.CALENDAR_NEXT)
    }
}
