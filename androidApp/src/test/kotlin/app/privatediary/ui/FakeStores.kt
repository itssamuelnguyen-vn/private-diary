package app.privatediary.ui

import androidx.paging.PagingSource
import androidx.paging.PagingState
import app.privatediary.data.EntryDraft
import app.privatediary.data.EntryStore
import app.privatediary.data.TagStore
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.data.wordCount
import app.privatediary.domain.AddPhotos
import app.privatediary.domain.PhotoActions
import app.privatediary.domain.PhotoInfo
import app.privatediary.ui.photos.PhotoLoader
import java.time.LocalDate

/** In-memory stores for JVM UI tests (Robolectric cannot load SQLCipher). Content is test data. */
class FakeEntryStore(var now: Long = 1_800_000_000_000L, val tags: FakeTagStore? = null) : EntryStore {
    val rows = linkedMapOf<String, EntryEntity>()

    /** The first photo of an entry, by entry id (what the timeline shows as its thumbnail). */
    val firstPhotos = mutableMapOf<String, String>()
    val saves = mutableListOf<EntryDraft>()
    private var nextId = 0

    override fun timeline(filter: TimelineFilter): PagingSource<Int, EntrySummary> {
        val items = rows.values.filter { !it.isDeleted }
            .filter { !filter.favoritesOnly || it.isFavorite }
            .filter { e -> filter.tagId == null || tags?.links?.contains(e.id to filter.tagId) == true }
            .filter { e -> !filter.withPhotos || e.id in firstPhotos }
            .sortedWith(compareByDescending<EntryEntity> { it.entryDate }.thenByDescending { it.createdAt })
            .map { it.summary() }
        return ListPagingSource(items)
    }

    override suspend fun create(
        title: String,
        body: String,
        entryDate: LocalDate?,
        mood: Int?,
        isFavorite: Boolean,
    ): EntryEntity {
        val id = "e" + nextId++
        val e = EntryEntity(
            id, (entryDate ?: LocalDate.of(2026, 12, 3)).toString(), 420, now + nextId, now, title, body, mood,
            isFavorite, wordCount = wordCount(title) + wordCount(body), origin = "android",
        )
        rows[id] = e
        return e
    }

    override suspend fun get(id: String) = rows[id]

    override suspend fun save(draft: EntryDraft) {
        val e = checkNotNull(rows[draft.id])
        saves += draft
        rows[draft.id] = e.copy(
            entryDate = draft.entryDate, title = draft.title, body = draft.body, mood = draft.mood,
            isFavorite = draft.isFavorite, version = e.version + 1, updatedAt = now,
        )
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) {
        rows[id] = checkNotNull(rows[id]).copy(isFavorite = favorite)
    }

    override suspend fun moveToTrash(id: String) {
        rows[id] = checkNotNull(rows[id]).copy(isDeleted = true, deletedAt = now)
    }

    override suspend fun restore(id: String) {
        rows[id] = checkNotNull(rows[id]).copy(isDeleted = false, deletedAt = null)
    }

    override suspend fun trash() = rows.values.filter { it.isDeleted }.map { it.summary() }

    override suspend fun deleteForever(id: String) {
        check(rows[id]?.isDeleted == true)
        rows.remove(id)
    }

    private fun EntryEntity.summary() = EntrySummary(
        id, entryDate, createdAt, title, body.take(200), mood, isFavorite, wordCount, origin, deletedAt,
        firstPhotos[id],
    )
}

class FakeTagStore : TagStore {
    val tags = linkedMapOf<String, TagEntity>()
    val links = mutableSetOf<Pair<String, String>>()
    private var nextId = 0

    override suspend fun all() = tags.values.sortedBy { it.name }

    override suspend fun getOrCreate(name: String, color: Int?): TagEntity =
        tags.values.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
            ?: TagEntity("t" + nextId++, name.trim(), color).also { tags[it.id] = it }

    override suspend fun attach(entryId: String, tagId: String) {
        links += entryId to tagId
    }

    override suspend fun detach(entryId: String, tagId: String) {
        links -= entryId to tagId
    }

    override suspend fun tagsOf(entryId: String) =
        links.filter { it.first == entryId }.mapNotNull { tags[it.second] }.sortedBy { it.name }

    override suspend fun rename(id: String, name: String): Boolean {
        if (tags.values.any { it.id != id && it.name.equals(name, ignoreCase = true) }) return false
        tags[id] = checkNotNull(tags[id]).copy(name = name)
        return true
    }

    override suspend fun setColor(id: String, color: Int?) {
        tags[id] = checkNotNull(tags[id]).copy(color = color)
    }

    override suspend fun merge(fromId: String, intoId: String) {
        links.filter { it.second == fromId }.forEach { links += it.first to intoId }
        delete(fromId)
    }

    override suspend fun delete(id: String) {
        tags.remove(id)
        links.removeAll { it.second == id }
    }
}

/** A one-page PagingSource over a list. */
class ListPagingSource<T : Any>(private val items: List<T>) : PagingSource<Int, T>() {
    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
        val start = params.key ?: 0
        val end = minOf(items.size, start + params.loadSize)
        return LoadResult.Page(items.subList(start, end), null, if (end < items.size) end else null)
    }

    override fun getRefreshKey(state: PagingState<Int, T>): Int? = null
}

/** Photos of entries for JVM UI tests: ids only, [add] stores one photo per URI up to 20. */
class FakePhotoActions : PhotoActions {
    val photos = mutableListOf<PhotoInfo>()
    val added = mutableListOf<List<String>>()
    var notice = false
    private var next = 0

    override suspend fun photos(entryId: String) = photos.filter { it.entryId == entryId }

    override suspend fun add(entryId: String, uris: List<String>): AddPhotos.Result {
        added += uris
        val room = 20 - photos.count { it.entryId == entryId }
        uris.take(room).forEach { photos += PhotoInfo("ph" + next++, entryId, "image/jpeg", 10, 10, photos.size) }
        return AddPhotos.Result.Done(minOf(room, uris.size), 0, 0, maxOf(0, uris.size - room))
    }

    override suspend fun remove(photoId: String) {
        photos.removeAll { it.id == photoId }
    }

    override fun takeStoppedNotice(): Boolean = notice.also { notice = false }

    /** Gives entry [entryId] [n] photos. */
    fun fill(entryId: String, n: Int) = repeat(n) {
        photos += PhotoInfo("ph" + next++, entryId, "image/jpeg", 10, 10, photos.size)
    }
}

/** No image at all: every photo shows its placeholder. */
val NoPhotoLoader = PhotoLoader { _, _ -> null }
