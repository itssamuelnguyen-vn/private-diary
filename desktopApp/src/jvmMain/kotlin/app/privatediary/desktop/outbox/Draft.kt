package app.privatediary.desktop.outbox

/**
 * Persisted states of a draft (SPEC 5.3). "Sent" is not stored: marking a draft sent destroys it at once
 * (crypto-shredding), after the ACK (phase 6) or after the user confirms a `.pdpkg` export.
 */
enum class DraftState { DRAFT, READY }

/**
 * What the user edits (SPEC 5.2, the fields of SPEC 4.4). [tags] are free-text names; the phone matches them to its
 * tags by `TagNames.key`. toString never prints diary content.
 */
data class DraftContent(
    val entryDate: String,
    val tzOffsetMin: Int,
    val title: String = "",
    val body: String = "",
    val mood: Int? = null,
    val isFavorite: Boolean = false,
    val tags: List<String> = emptyList(),
) {
    override fun toString(): String = "DraftContent(***)"
}

/** An image of a draft, already re-encoded (SPEC 4.4); [sha256] is lower-case hex of the plaintext. */
data class DraftAttachment(
    val id: String,
    val mime: String,
    val size: Long,
    val sha256: String,
    val width: Int?,
    val height: Int?,
    val position: Int,
    val createdAt: Long,
)

/**
 * A draft as read from the outbox. [revision] grows with every change of content or attachments; an export records
 * it so "mark as sent" never destroys text written after the export.
 */
class Draft(
    val itemId: String,
    val state: DraftState,
    val createdAt: Long,
    val updatedAt: Long,
    val revision: Long,
    val content: DraftContent,
    val attachments: List<DraftAttachment>,
) {
    override fun toString(): String = "Draft(itemId=$itemId, state=$state)"
}

/**
 * One line of the outbox list (docs/design/desktop-ui.md section 5). [damaged]: the draft's file cannot be read; it
 * can only be discarded. [excerpt] is the start of the body without Markdown ([DraftExcerpt]); [wordCount] counts
 * the title and the body as the editor does. Held in RAM only; toString never prints the title, excerpt or tags.
 */
class DraftSummary(
    val itemId: String,
    val state: DraftState,
    val damaged: Boolean,
    val entryDate: String,
    val title: String,
    val updatedAt: Long,
    val attachmentCount: Int,
    val excerpt: String = "",
    val tags: List<String> = emptyList(),
    val wordCount: Int = 0,
) {
    override fun toString(): String = "DraftSummary(itemId=$itemId, state=$state, damaged=$damaged)"
}
