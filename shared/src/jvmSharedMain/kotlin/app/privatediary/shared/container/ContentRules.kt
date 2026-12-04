package app.privatediary.shared.container

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Value rules shared by the content of `.pdbak` (SPEC 7.1) and `.pdpkg` (SPEC 5.4), from the schema of SPEC 3.2. */
internal object ContentRules {
    /** SPEC 3.2 / 4.4: images are re-encoded to one of these before they are stored. */
    private val MIMES = setOf("image/jpeg", "image/webp")
    private const val KIND = "image"
    private val MOODS = 1..5
    private val DATE = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")

    /** A 'YYYY-MM-DD' date that exists in the calendar (2026-02-31 does not). */
    fun isRealDate(text: String): Boolean = DATE.matches(text) && try {
        LocalDate.parse(text) // ISO_LOCAL_DATE is strict: 2026-02-31 is refused
        true
    } catch (expected: DateTimeParseException) {
        false
    }

    /** No mood, or 1 to 5. */
    fun isMood(mood: Int?): Boolean = mood == null || mood in MOODS

    fun isImageType(kind: String, mime: String): Boolean = kind == KIND && mime in MIMES

    /** Lower-case hex SHA-256, as the writers put it in the manifests. */
    fun isSha256(text: String): Boolean = SHA256.matches(text)

    /** Largest image side accepted: far above the 2560 px images are re-encoded to (SPEC 4.4), well below overflow. */
    const val MAX_IMAGE_SIDE = 16_384

    /** ±18 h, the range of `java.time.ZoneOffset`: every real offset (−12 h … +14 h) fits. */
    const val MAX_TZ_OFFSET_MIN = 18 * 60

    /** Unknown (null), or 1 to [MAX_IMAGE_SIDE] pixels: no division by zero or huge layout from a declared size. */
    fun isImageSide(pixels: Int?): Boolean = pixels == null || pixels in 1..MAX_IMAGE_SIDE

    fun isTzOffset(minutes: Int): Boolean = minutes in -MAX_TZ_OFFSET_MIN..MAX_TZ_OFFSET_MIN

    /** Epoch milliseconds (SPEC 3.1), never before 1970. */
    fun isTimestamp(ms: Long): Boolean = ms >= 0

    /** Width, height, position and creation time of an attachment, as listed in a manifest. */
    fun isAttachmentLayout(width: Int?, height: Int?, position: Int, createdAt: Long): Boolean =
        isImageSide(width) && isImageSide(height) && position >= 0 && isTimestamp(createdAt)
}
