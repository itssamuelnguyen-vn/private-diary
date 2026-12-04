package app.privatediary.shared.transfer

import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageManifest
import java.io.InputStream

/**
 * Where [PackageWriter] reads the drafts from (5b: the desktop outbox). Items and attachments are streamed, never
 * all in memory.
 */
interface PackageSource {
    /** The manifest, listing every attachment with its size and SHA-256 (hex, of the plaintext). */
    fun manifest(): PackageManifest

    /** The items, in the order they are written; their count must equal `manifest().counts.items`. */
    fun items(): Sequence<OutboxItem>

    /** The plaintext of attachment [id]; read once (at most 32 MiB) and closed by the writer. */
    fun openAttachment(id: String): InputStream
}
