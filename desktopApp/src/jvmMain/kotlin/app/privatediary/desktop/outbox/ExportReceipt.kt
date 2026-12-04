package app.privatediary.desktop.outbox

import java.nio.file.Path

/**
 * What one `.pdpkg` export wrote: the file and, for every draft in it, the revision that was exported. Only
 * [OutboxExporter] makes one. "Mark as sent" destroys a draft only if it is still Ready at that revision.
 */
class ExportReceipt internal constructor(
    val target: Path,
    /** (item id, revision), sorted by item id. */
    val items: List<Pair<String, Long>>,
    internal val deviceId: String,
) {
    override fun toString(): String = "ExportReceipt(items=${items.size})"
}

/**
 * The question shown before "mark as sent" (SPEC 5.4: the laptop gets no ACK for a file, so the user confirms):
 * [toDestroy] will be destroyed; [changedSinceExport] (edited or moved back to Draft since) and [alreadyGone] stay as
 * they are. Only [OutboxExporter.prepareMarkSent] makes one, and [OutboxExporter.confirmMarkSent] uses it once.
 */
class MarkSentConfirmation internal constructor(
    val toDestroy: List<String>,
    val changedSinceExport: List<String>,
    val alreadyGone: List<String>,
    internal val revisions: Map<String, Long>,
    internal val deviceId: String,
) {
    internal var used: Boolean = false

    override fun toString(): String =
        "MarkSentConfirmation(destroy=${toDestroy.size}, changed=${changedSinceExport.size}, gone=${alreadyGone.size})"
}
