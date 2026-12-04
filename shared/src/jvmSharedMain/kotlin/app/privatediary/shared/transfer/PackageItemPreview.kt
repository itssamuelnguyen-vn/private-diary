package app.privatediary.shared.transfer

/**
 * One line of the confirmation list shown before an import (SPEC 5.4), built in pass 1 and returned only once the
 * whole package authenticated and passed every check. [title] is cut to [MAX_TITLE_CHARS] characters; [tagCount]
 * counts tags after merging. toString never prints the title (diary content).
 */
class PackageItemPreview(
    val itemId: String,
    val entryDate: String,
    val title: String,
    val tagCount: Int,
    val attachmentCount: Int,
) {
    override fun toString(): String = "PackageItemPreview(itemId=$itemId)"

    companion object {
        /** Characters (code points) of a title kept for the list. */
        const val MAX_TITLE_CHARS: Int = 80
    }
}
