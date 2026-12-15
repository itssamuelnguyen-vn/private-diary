package app.privatediary.ui.backup

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.privatediary.R
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.rememberDateLabels

/** A checkbox with its label; tapping the label toggles it too (phone run 2026-12-14 finding). */
@Composable
internal fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, label: Int, tag: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(stringResource(label), modifier = Modifier.padding(start = 12.dp))
    }
}

/** "14 bài, 0 ảnh, từ 14/12/2025 đến 14/12/2026": counts with plurals, dates in the app's language (never ISO). */
@Composable
internal fun summaryText(summary: BackupSummary, format: Int): String {
    val dates = rememberDateLabels()
    val unknown = stringResource(R.string.date_unknown)
    fun day(iso: String?) = iso?.let { DateLabels.parse(it) }?.let { dates.numeric(it) } ?: unknown
    return stringResource(
        format,
        entriesText(summary.entries),
        pluralStringResource(R.plurals.count_photos, summary.attachments, summary.attachments),
        day(summary.firstDate),
        day(summary.lastDate),
    )
}

/** "3 bài" / "3 entries". */
@Composable
internal fun entriesText(count: Int): String = pluralStringResource(R.plurals.count_entries, count, count)
