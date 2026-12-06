package app.privatediary.desktop.outbox

import java.nio.file.Files
import java.nio.file.Path

/**
 * A destruction the user confirmed and the outbox has not done yet (SPEC 5.3 "Huỷ và khoá app", 5.4 "Đánh dấu đã
 * gửi", 5.2 "Bỏ" an image): ids, a revision and the path of an exported package only, never diary content.
 * [carryOut] does it.
 */
sealed interface PendingDestroy {
    /** Does it in [store] now. Throws what the store or the file system throws; what is already gone counts as done. */
    fun carryOut(store: OutboxStore)

    /**
     * Destroys draft [itemId] (crypto-shredding, [OutboxStore.discard]). With [readyAt] ("mark as sent"), only if it
     * is still Ready at that revision: a draft changed since the export is kept, and that counts as done.
     */
    data class Draft(val itemId: String, val readyAt: Long? = null) : PendingDestroy {
        override fun carryOut(store: OutboxStore) {
            if (readyAt != null) {
                store.discardIfUnchanged(itemId, readyAt)
                return
            }
            try {
                store.discard(itemId)
            } catch (ignored: OutboxException.NotFound) {
                // Already gone: nothing left to destroy.
            }
        }
    }

    /** Removes image [attachmentId] from draft [itemId] (SPEC 5.2 "Bỏ"); a draft or image gone counts as done. */
    data class Attachment(val itemId: String, val attachmentId: String) : PendingDestroy {
        override fun carryOut(store: OutboxStore) {
            try {
                store.removeAttachment(itemId, attachmentId)
            } catch (ignored: OutboxException.NotFound) {
                // Already gone: nothing left to remove.
            }
        }
    }

    /** Deletes the exported package [file], only if it is still the unchanged file that export wrote. */
    class Package internal constructor(val file: Path, internal val stamp: PackageStamp) : PendingDestroy {
        override fun carryOut(store: OutboxStore) {
            if (stamp.matches(file)) Files.deleteIfExists(file)
        }

        /** The user's path is not printed. */
        override fun toString(): String = "Package(***)"
    }
}
