package app.privatediary.domain

/*
 * Ports of the photos of an entry (SPEC 3.2, 3.4, 4.4, phase 3a), behind interfaces so the rules run in JVM tests
 * (no ImageDecoder, libsodium or SQLCipher there): the system picker's documents, the image codec, the
 * `attachments` rows.
 */

/** A photo of an entry as screens list it: no key, no file name. */
data class PhotoInfo(
    val id: String,
    val entryId: String,
    val mime: String,
    val width: Int?,
    val height: Int?,
    val position: Int,
)

/**
 * A photo after the pipeline of SPEC 4.4: upright, long edge at most 2560 px, re-encoded (no EXIF, no GPS).
 * Security: [bytes] is the plaintext image; the caller wipes it once it is encrypted. toString holds no image data.
 */
class NormalizedPhoto(val bytes: ByteArray, val format: PhotoFormat, val width: Int, val height: Int) {
    override fun toString() = "NormalizedPhoto(${format.mime}, ${width}x$height)"
}

/** Why one photo could not be added. Messages hold no data and no path. */
sealed class PhotoException(message: String) : Exception(message) {
    /** Not a picture the decoder understands, or a damaged one. */
    class NotAnImage : PhotoException("Not a readable image")

    /** Above the limits of [PhotoSizing]: bytes, edges or pixels. */
    class TooLarge : PhotoException("Image too large")

    /** The picked document could not be read (gone, permission revoked, I/O error). */
    class Unreadable : PhotoException("Photo not readable")
}

/** The bytes of a picked document (a Photo Picker `content://` URI). Blocking. */
fun interface PhotoSource {
    /**
     * Reads [uri] into RAM, at most [maxBytes]; [check] runs before every read (throws to stop: lock, cancellation).
     * Throws [PhotoException.TooLarge] past [maxBytes] and [PhotoException.Unreadable] on an I/O error; every
     * partial buffer is wiped before it throws. Security: the caller wipes the returned plaintext.
     */
    fun read(uri: String, maxBytes: Int, check: () -> Unit): ByteArray
}

/** The image codec of the pipeline (Android: ImageDecoder and Bitmap.compress). Blocking. */
fun interface PhotoCodec {
    /**
     * Decodes [input] (not wiped here) upright, shrinks it to [PhotoSizing.targetSize] and re-encodes it to
     * [PhotoSizing.format]. Throws [PhotoException.NotAnImage] or [PhotoException.TooLarge]. Writes nothing to disk.
     */
    fun normalize(input: ByteArray): NormalizedPhoto
}

/** A new `attachments` row. Security: [fileKey] is a secret: the caller wipes it after the insert. */
class NewPhoto(
    val id: String,
    val entryId: String,
    val mime: String,
    val fileName: String,
    val fileKey: ByteArray,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val sha256: String,
    val createdAt: Long,
) {
    override fun toString() = "NewPhoto(id=$id)"
}

/** The file of a photo and a copy of its key. Security: the caller wipes [fileKey]. */
class PhotoFile(val fileName: String, val fileKey: ByteArray) {
    override fun toString() = "PhotoFile(***)"
}

/** What [PhotoStore.insert] did. */
enum class PhotoInsert {
    INSERTED,

    /** The entry already has [PhotoSizing.MAX_PER_ENTRY] photos: nothing inserted. */
    FULL,

    /** The entry is gone or in the trash: nothing inserted. */
    NO_ENTRY,
}

/** The `attachments` rows of the photos (SPEC 3.2). Throws `SessionLockedException` while locked. */
interface PhotoStore {
    /** The photos of [entryId] in their order (position, then id). */
    suspend fun photos(entryId: String): List<PhotoInfo>

    suspend fun count(entryId: String): Int

    /**
     * In ONE transaction: runs [check] (it throws to roll back: lock, cancellation), then inserts [photo] as the last
     * photo of its entry only if that entry exists, is not in the trash and has fewer than [max] photos. The limit
     * is enforced here, not only by the picker.
     */
    suspend fun insert(photo: NewPhoto, max: Int, check: () -> Unit): PhotoInsert

    /** Deletes the row of photo [id] (committed when this returns); its file name, or null when there was none. */
    suspend fun deleteRow(id: String): String?

    /** The file of photo [id], or null when there is no such row. */
    suspend fun file(id: String): PhotoFile?
}
