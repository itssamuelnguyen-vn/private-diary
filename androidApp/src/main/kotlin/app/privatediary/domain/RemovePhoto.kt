package app.privatediary.domain

/**
 * Removes a photo from its entry (SPEC 3.4: delete the row, so the key is gone, then the file). The row is deleted
 * and committed first; the file after. A file that cannot be deleted (or a process killed in between) is an orphan,
 * removed by the open-time sweep (SPEC 7.5). [forget] drops the decoded image from the RAM cache.
 */
class RemovePhoto(
    private val store: PhotoStore,
    private val files: AttachmentStore,
    private val forget: (photoId: String) -> Unit,
) {
    /** Throws `SessionLockedException` while locked (nothing deleted then). */
    suspend fun remove(photoId: String) {
        val fileName = store.deleteRow(photoId) ?: return
        forget(photoId)
        files.delete(fileName)
    }
}
