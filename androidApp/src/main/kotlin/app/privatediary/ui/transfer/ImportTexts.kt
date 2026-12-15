package app.privatediary.ui.transfer

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.privatediary.R
import app.privatediary.domain.ImportPackage
import app.privatediary.shared.transfer.PackageSummary
import app.privatediary.ui.backup.entriesText
import app.privatediary.ui.components.DateLabels
import app.privatediary.ui.components.rememberDateLabels

/** "12 bài, 3 ảnh, từ 01/12/2026 đến 14/12/2026". Never the sender's device id (not authenticated). */
@Composable
internal fun summaryText(summary: PackageSummary): String {
    val dates = rememberDateLabels()
    val unknown = stringResource(R.string.date_unknown)
    fun day(iso: String?) = iso?.let { DateLabels.parse(it) }?.let { dates.numeric(it) } ?: unknown
    return stringResource(
        R.string.import_summary,
        entriesText(summary.items),
        pluralStringResource(R.plurals.count_photos, summary.attachments, summary.attachments),
        day(summary.firstDate),
        day(summary.lastDate),
    )
}

private const val BYTES_PER_MB = 1024L * 1024

/** Needed space rounded up, available rounded down: "cần 65 MB, còn 64 MB" never reads as enough. */
internal fun Long.megabytesUp(): Long = (this + BYTES_PER_MB - 1) / BYTES_PER_MB

internal fun Long.megabytesDown(): Long = this / BYTES_PER_MB


internal fun refusedText(why: ImportPackage.Inspected): Int = when (why) {
    ImportPackage.Inspected.ForPairedPhone -> R.string.import_for_paired_phone
    ImportPackage.Inspected.NewerVersion -> R.string.import_newer
    ImportPackage.Inspected.Unreadable -> R.string.import_unreadable
    ImportPackage.Inspected.Damaged, ImportPackage.Inspected.NeedsPassword -> R.string.import_damaged
}

internal fun openErrorText(result: ImportPackage.OpenResult): Int = when (result) {
    ImportPackage.OpenResult.WrongPassword -> R.string.import_wrong_password
    ImportPackage.OpenResult.NotEnoughMemory -> R.string.import_no_memory
    ImportPackage.OpenResult.ForPairedPhone -> R.string.import_for_paired_phone
    ImportPackage.OpenResult.NewerVersion -> R.string.import_newer
    ImportPackage.OpenResult.Unreadable -> R.string.import_unreadable
    ImportPackage.OpenResult.Damaged, is ImportPackage.OpenResult.Ready -> R.string.import_damaged
}

internal fun failedText(failure: ImportPackage.Failure?): Int = when (failure) {
    ImportPackage.Failure.DAMAGED -> R.string.import_failed_damaged
    ImportPackage.Failure.UNREADABLE -> R.string.import_unreadable
    ImportPackage.Failure.STORAGE, null -> R.string.import_failed_storage
}
