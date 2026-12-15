package app.privatediary.domain

/** What the screens do with the photos of an entry (SPEC 4.4, 4.5; phase 3a). */
interface PhotoActions {
    /** The photos of [entryId] in their order. Throws `SessionLockedException` while locked. */
    suspend fun photos(entryId: String): List<PhotoInfo>

    /** See [AddPhotos.add]. */
    suspend fun add(entryId: String, uris: List<String>): AddPhotos.Result

    /** See [RemovePhoto.remove]. */
    suspend fun remove(photoId: String)

    /** True once after a lock stopped adding photos (RAM only). */
    fun takeStoppedNotice(): Boolean
}

/** [PhotoActions] of the app. */
class EntryPhotos(
    private val store: PhotoStore,
    private val adder: AddPhotos,
    private val remover: RemovePhoto,
) : PhotoActions {
    override suspend fun photos(entryId: String): List<PhotoInfo> = store.photos(entryId)

    override suspend fun add(entryId: String, uris: List<String>): AddPhotos.Result = adder.add(entryId, uris)

    override suspend fun remove(photoId: String) = remover.remove(photoId)

    override fun takeStoppedNotice(): Boolean = adder.takeNotice()
}
