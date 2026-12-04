package app.privatediary.desktop.outbox

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

/**
 * What one `.pdpkg` export wrote: the file and, for every draft in it, the revision that was exported. Only
 * [OutboxExporter] makes one. "Mark as sent" destroys a draft only if it is still Ready at that revision.
 */
class ExportReceipt internal constructor(
    val target: Path,
    /** (item id, revision), sorted by item id. */
    val items: List<Pair<String, Long>>,
    internal val deviceId: String,
    /** Size and modification time of [target] right after it was written: tells whether it is still our file. */
    internal val stamp: PackageStamp?,
) {
    override fun toString(): String = "ExportReceipt(items=${items.size})"
}

/** What identifies the package file this export wrote; a file replaced or rewritten since no longer matches. */
internal class PackageStamp(private val size: Long, private val modified: FileTime) {
    fun matches(file: Path): Boolean = of(file)?.let { it.size == size && it.modified == modified } ?: false

    companion object {
        /** The stamp of [file] if it is a regular file (not a link), else null. */
        fun of(file: Path): PackageStamp? = try {
            val attributes = Files.readAttributes(file, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (attributes.isRegularFile) PackageStamp(attributes.size(), attributes.lastModifiedTime()) else null
        } catch (expectedGone: IOException) {
            null
        }
    }
}

/**
 * The question shown before "mark as sent" (SPEC 5.4: the laptop gets no ACK for a file, so the user confirms):
 * [toDestroy] will be destroyed; [changedSinceExport] (edited or moved back to Draft since) and [alreadyGone] stay as
 * they are. Only [OutboxExporter.prepareMarkSent] makes one, and [OutboxExporter.confirmMarkSent] uses it once.
 *
 * [packageFile] is the exported package if it is still where it was written and unchanged (same size and time):
 * the UI offers to delete it with the drafts, since it holds them all under the transfer password (SPEC 5.4). Null
 * when it was moved, replaced or deleted: then nothing is deleted, and copies elsewhere are the user's to delete.
 */
class MarkSentConfirmation internal constructor(
    val toDestroy: List<String>,
    val changedSinceExport: List<String>,
    val alreadyGone: List<String>,
    val packageFile: Path?,
    internal val revisions: Map<String, Long>,
    internal val deviceId: String,
    internal val stamp: PackageStamp?,
) {
    internal var used: Boolean = false

    override fun toString(): String =
        "MarkSentConfirmation(destroy=${toDestroy.size}, changed=${changedSinceExport.size}, gone=${alreadyGone.size})"
}
