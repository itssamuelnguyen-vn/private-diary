package app.privatediary.ui

import app.privatediary.shared.container.TagNames
import androidx.paging.PagingSource
import androidx.paging.PagingState
import app.privatediary.data.wellFormed
import app.privatediary.data.DayMark
import app.privatediary.data.DiaryStats
import app.privatediary.data.EntryDraft
import app.privatediary.data.EntryStore
import app.privatediary.data.InsightsStore
import app.privatediary.data.KnownEntry
import app.privatediary.data.MATCH_END
import app.privatediary.data.MATCH_START
import app.privatediary.data.MoodPeriod
import app.privatediary.data.MoodPoint
import app.privatediary.data.SEARCH_LIMIT
import app.privatediary.data.SaveResult
import app.privatediary.data.SearchHit
import app.privatediary.data.SearchQuery
import app.privatediary.data.SearchResults
import app.privatediary.data.Streaks
import app.privatediary.data.TagStore
import app.privatediary.data.TemplateStore
import app.privatediary.data.TaggedEntry
import app.privatediary.data.TimelineFilter
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.photo.PhotoImage
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.data.db.TemplateEntity
import app.privatediary.data.moodSeries
import app.privatediary.data.wordCount
import app.privatediary.domain.AddPhotos
import app.privatediary.domain.PhotoActions
import app.privatediary.domain.PhotoInfo
import app.privatediary.ui.photos.PhotoLoader
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** In-memory stores for JVM UI tests (Robolectric cannot load SQLCipher). Content is test data. */
class FakeEntryStore(var now: Long = 1_800_000_000_000L, val tags: FakeTagStore? = null) : EntryStore {
    val rows = linkedMapOf<String, EntryEntity>()

    /** The first photo of an entry, by entry id (what the timeline shows as its thumbnail). */
    val firstPhotos = mutableMapOf<String, String>()
    val saves = mutableListOf<EntryDraft>()

    /** Runs before every create and save: throws or waits, as a full disk or a busy database would. */
    var beforeWrite: suspend () -> Unit = {}

    /** Runs once a create or save is in the database, before the caller hears of it. */
    var afterWrite: suspend () -> Unit = {}

    /** A save was refused because the entry had changed. */
    var changedSeen = false
        private set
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
        beforeWrite()
        return insert(newId(), title, body, entryDate, mood, isFavorite)
    }

    private suspend fun insert(
        id: String,
        title: String,
        body: String,
        entryDate: LocalDate?,
        mood: Int?,
        isFavorite: Boolean,
    ): EntryEntity {
        val e = EntryEntity(
            id, (entryDate ?: LocalDate.of(2026, 12, 3)).toString(), 420, now + nextId, now, title, body, mood,
            isFavorite, wordCount = wordCount(title) + wordCount(body), origin = "android",
        )
        rows[id] = e
        afterWrite()
        return e
    }

    override suspend fun get(id: String) = rows[id]

    override val newId = { "e" + nextId++ }

    override suspend fun save(draft: EntryDraft, known: KnownEntry?): SaveResult {
        beforeWrite()
        val e = rows[draft.id]
        return when {
            e == null -> create(draft, checkNotNull(known))
            known != null && !known.isMine(e) -> SaveResult.Changed(e.title).also { changedSeen = true }
            else -> update(e, draft)
        }
    }

    private suspend fun update(e: EntryEntity, draft: EntryDraft): SaveResult {
        saves += draft
        rows[draft.id] = e.copy(
            entryDate = draft.entryDate, title = draft.title, body = draft.body, mood = draft.mood,
            isFavorite = draft.isFavorite, version = e.version + 1, updatedAt = now,
        )
        afterWrite()
        return SaveResult.Saved
    }

    private suspend fun create(draft: EntryDraft, known: KnownEntry): SaveResult {
        if (known.content != null) return SaveResult.Changed("")
        insert(draft.id, draft.title, draft.body, LocalDate.parse(draft.entryDate), draft.mood, draft.isFavorite)
        return SaveResult.Saved
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) {
        beforeWrite()
        rows[id] = checkNotNull(rows[id]).copy(isFavorite = favorite)
    }

    override suspend fun moveToTrash(id: String) {
        rows[id] = checkNotNull(rows[id]).copy(isDeleted = true, deletedAt = now)
    }

    override suspend fun restore(id: String) {
        beforeWrite()
        rows[id] = checkNotNull(rows[id]).copy(isDeleted = false, deletedAt = null)
    }

    override suspend fun trash() = rows.values.filter { it.isDeleted }.map { it.summary() }

    override suspend fun deleteForever(id: String) {
        check(rows[id]?.isDeleted == true)
        rows.remove(id)
    }

    val searches = mutableListOf<SearchQuery>()
    var searchError: Exception? = null
    var searchLimit = SEARCH_LIMIT

    /** The whole text as one string, ignoring case; the FTS index itself is tested on the phone. */
    override suspend fun search(query: SearchQuery): SearchResults {
        searches += query
        searchError?.let { throw it }
        val text = query.text.trim()
        val found = rows.values.filter { !it.isDeleted && matches(it, query, text) }.sortedByDescending { it.entryDate }
        val hits = found.take(searchLimit).map { e ->
            val marks = text.isNotEmpty()
            SearchHit(
                e.summary(),
                tags?.tagsOf(e.id).orEmpty(),
                if (marks) mark(e.title, text) else null,
                if (marks) mark(e.body, text) else null,
            )
        }
        return SearchResults(hits, more = found.size > searchLimit)
    }

    private fun matches(e: EntryEntity, query: SearchQuery, text: String): Boolean = listOf(
        e.title.contains(text, ignoreCase = true) || e.body.contains(text, ignoreCase = true),
        query.from == null || e.entryDate >= query.from.toString(),
        query.to == null || e.entryDate <= query.to.toString(),
        query.mood == null || e.mood == query.mood,
        query.tagId == null || tags?.links?.contains(e.id to query.tagId) == true,
        !query.favoritesOnly || e.isFavorite,
        !query.withPhotos || e.id in firstPhotos,
    ).all { it }

    private fun mark(value: String, text: String): String =
        value.replace(Regex(Regex.escape(text), RegexOption.IGNORE_CASE)) { "$MATCH_START${it.value}$MATCH_END" }

    private fun EntryEntity.summary() = EntrySummary(
        id, entryDate, createdAt, title, body.take(200), mood, isFavorite, wordCount, origin, deletedAt,
        firstPhotos[id],
    )
}

/** Calendar, "on this day" and statistics as the test sets them. */
class FakeInsightsStore : InsightsStore {
    val byDay = mutableMapOf<LocalDate, List<TaggedEntry>>()
    var earlier: List<TaggedEntry> = emptyList()
    var stats = DiaryStats(0, 0, Streaks(0, 0), emptyList())
    var series: (LocalDate, MoodPeriod) -> List<MoodPoint> = { today, period -> moodSeries(emptyList(), today, period) }
    val weekStarts = mutableListOf<DayOfWeek>()
    var error: Exception? = null
    val months = mutableListOf<YearMonth>()

    private fun <T> read(value: T): T = error?.let { throw it } ?: value

    override suspend fun month(month: YearMonth): Map<LocalDate, DayMark> {
        months += month
        val days = byDay.filterKeys { YearMonth.from(it) == month }.filterValues { it.isNotEmpty() }
        return read(days.mapValues { (_, list) -> DayMark(list.size, list.firstNotNullOfOrNull { it.entry.mood }) })
    }

    override suspend fun entriesOn(day: LocalDate) = read(byDay[day].orEmpty())

    override suspend fun onThisDay(today: LocalDate) = read(earlier)

    override suspend fun stats(today: LocalDate) = read(stats)

    override suspend fun moods(today: LocalDate, period: MoodPeriod, weekStart: DayOfWeek): List<MoodPoint> {
        weekStarts += weekStart
        return read(series(today, period))
    }

    companion object {
        fun entry(id: String, date: String, title: String, mood: Int? = null) =
            TaggedEntry(EntrySummary(id, date, 0, title, "", mood, false, 1), emptyList())
    }
}

class FakeTemplateStore : TemplateStore {
    var list = listOf<TemplateEntity>()

    /** Runs before a template is read, as a slow phone would. */
    var beforeRead: suspend () -> Unit = {}

    /** Runs before every create and save: throws as a full disk would. */
    var beforeWrite: suspend () -> Unit = {}

    /** Runs once a create is in the database, before the caller hears of it. */
    var afterWrite: suspend () -> Unit = {}
    private var nextId = 0

    override suspend fun all() = list

    override suspend fun get(id: String): TemplateEntity? {
        beforeRead()
        return list.firstOrNull { it.id == id }
    }

    override fun newId() = "m" + nextId++

    override suspend fun create(name: String, body: String, id: String): TemplateEntity {
        beforeWrite()
        // As SQLite keeps it: half an emoji becomes U+FFFD (BrokenEmojiTest).
        val created = TemplateEntity(id, name.wellFormed(), body.wellFormed(), list.size)
        list = list.filterNot { it.id == id } + created
        afterWrite()
        return created
    }

    override suspend fun save(id: String, name: String, body: String) {
        beforeWrite()
        list = list.map { if (it.id == id) it.copy(name = name.wellFormed(), body = body.wellFormed()) else it }
    }

    override suspend fun delete(id: String) {
        list = list.filterNot { it.id == id }
    }

    override suspend fun move(id: String, up: Boolean) {
        val from = list.indexOfFirst { it.id == id }
        list = list.toMutableList().apply { add(if (up) from - 1 else from + 1, removeAt(from)) }
    }
}

class FakeTagStore : TagStore {
    /** Runs before every query: throws as a database that has just been locked would. */
    var beforeQuery: () -> Unit = {}

    /** Runs before every change: throws as a full disk would. */
    var beforeWrite: () -> Unit = {}
    val tags = linkedMapOf<String, TagEntity>()
    val links = mutableSetOf<Pair<String, String>>()
    private var nextId = 0

    override suspend fun all(): List<TagEntity> {
        beforeQuery()
        return tags.values.sortedBy { it.name }
    }

    override suspend fun getOrCreate(name: String, color: Int?): TagEntity {
        beforeWrite()
        // The comparison of TagRepository.
        return tags.values.firstOrNull { TagNames.key(it.name) == TagNames.key(name) }
            ?: TagEntity("t" + nextId++, name.trim(), color).also { tags[it.id] = it }
    }

    override suspend fun attach(entryId: String, tagId: String) {
        beforeWrite()
        links += entryId to tagId
    }

    override suspend fun detach(entryId: String, tagId: String) {
        beforeWrite()
        links -= entryId to tagId
    }

    override suspend fun tagsOf(entryId: String): List<TagEntity> {
        beforeQuery()
        return links.filter { it.first == entryId }.mapNotNull { tags[it.second] }.sortedBy { it.name }
    }

    override suspend fun rename(id: String, name: String): Boolean {
        if (tags.values.any { it.id != id && it.name.equals(name, ignoreCase = true) }) return false
        tags[id] = checkNotNull(tags[id]).copy(name = name)
        return true
    }

    override suspend fun setColor(id: String, color: Int?) {
        beforeWrite()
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

    /** Thrown by the next calls, as a full disk or a damaged database would. */
    var listError: Exception? = null
    var removeError: Exception? = null
    private var next = 0

    override suspend fun photos(entryId: String): List<PhotoInfo> {
        listError?.let { throw it }
        return photos.filter { it.entryId == entryId }
    }

    override suspend fun add(entryId: String, uris: List<String>): AddPhotos.Result {
        added += uris
        val room = 20 - photos.count { it.entryId == entryId }
        uris.take(room).forEach { photos += PhotoInfo("ph" + next++, entryId, "image/jpeg", 10, 10, photos.size) }
        return AddPhotos.Result.Done(minOf(room, uris.size), 0, 0, maxOf(0, uris.size - room))
    }

    override suspend fun remove(photoId: String) {
        removeError?.let { throw it }
        photos.removeAll { it.id == photoId }
    }

    override fun takeStoppedNotice(): Boolean = notice.also { notice = false }

    /** Gives entry [entryId] [n] photos. */
    fun fill(entryId: String, n: Int) = repeat(n) {
        photos += PhotoInfo("ph" + next++, entryId, "image/jpeg", 10, 10, photos.size)
    }
}

/** No image at all: every photo shows its placeholder. */
val NoPhotoLoader = PhotoLoader { _, _ -> PhotoImage.Gone }
