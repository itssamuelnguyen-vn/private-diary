package app.privatediary.shared.transfer

import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageManifest
import java.io.InputStream

/**
 * Where [PackageReader.read] puts the drafts (5b: Room, in ONE transaction, after the user confirmed the list).
 *
 * Security: data arrives before the end of the file is authenticated. The sink keeps everything provisional until
 * [commit], called only after TAG_FINAL, no trailing bytes and every check passed; on any error [abort] is called
 * and the sink drops everything it received.
 */
interface PackageSink {
    /** First call, with the checked manifest. */
    fun begin(manifest: PackageManifest)

    /** One checked item, its tag names normalized (trimmed, merged ignoring case). */
    fun item(item: OutboxItem)

    /** [data] holds exactly the bytes whose size and SHA-256 matched the manifest. */
    fun attachment(info: PackageAttachmentInfo, data: InputStream)

    /** The whole package authenticated and checked: make the import permanent. */
    fun commit()

    /** Something failed: drop everything received since [begin]. */
    fun abort()
}
