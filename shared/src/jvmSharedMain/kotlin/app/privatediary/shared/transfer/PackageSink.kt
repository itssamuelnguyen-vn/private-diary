package app.privatediary.shared.transfer

import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageManifest
import java.io.InputStream

/**
 * Where [PackageReader.read] puts the drafts (phase 5d: Room, in ONE transaction, after the user confirmed the list).
 *
 * Security: data arrives before the end of the file is authenticated. The sink keeps everything provisional until
 * [commit], called only after TAG_FINAL, no trailing bytes and every check passed; on any error [abort] is called
 * and the sink drops everything it received.
 *
 * Calls come in this order (the reader refuses an archive in any other order, SPEC 5.4): [begin], every [item],
 * every [attachment], then [commit] or [abort]. So an item arrives before its attachments.
 */
interface PackageSink {
    /** First call, with the checked manifest. */
    fun begin(manifest: PackageManifest)

    /** One checked item, its tag names normalized (trimmed, merged ignoring case). */
    fun item(item: OutboxItem)

    /**
     * [data] holds exactly the bytes whose size and SHA-256 matched the manifest. The sink MUST read all of [data]
     * before it returns (phase 5d: encrypt it to its provisional file now): the buffer behind it is wiped as soon as
     * this call returns, and a later read throws `IOException`.
     */
    fun attachment(info: PackageAttachmentInfo, data: InputStream)

    /** The whole package authenticated and checked: make the import permanent. */
    fun commit()

    /** Something failed: drop everything received since [begin]. */
    fun abort()
}
