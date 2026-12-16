package app.privatediary.data

import androidx.paging.PagingSource
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.db.EntrySummary
import app.privatediary.data.db.TagEntity
import app.privatediary.data.db.TemplateEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** Timeline filters (SPEC 4.3): favourites, one tag, with photos (phase 3a). */
data class TimelineFilter(
    val favoritesOnly: Boolean = false,
    val tagId: String? = null,
    val withPhotos: Boolean = false,
)

/**
 * What an editor knows of the row it writes (SPEC 4.4): what it loaded or left there ([content]), null when it has not
 * seen the row yet, and the saves that were cut short ([unsure]): they may have been written all the same.
 *
 * The content is compared, not `version`: a save replaces exactly these fields, so nothing is lost while they are as
 * the editor knows them. Adding a photo changes the version too, and is no reason to keep the text apart.
 */
data class KnownEntry(val content: EntryDraft?, val unsure: List<EntryDraft> = emptyList()) {
    /** [row] is as this editor left it: writing it overwrites nothing of anybody else. */
    fun isMine(row: EntryEntity): Boolean {
        val now = row.toDraft()
        return !row.isDeleted && (now == content || now in unsure)
    }

    override fun toString() = "KnownEntry(***)"
}

sealed interface SaveResult {
    data object Saved : SaveResult

    /** Something else changed or deleted the entry, whose title is [title] now; nothing was written. */
    class Changed(val title: String) : SaveResult
}

/**
 * What the UI needs from the entries (SPEC 4.3-4.5, 4.7, 4.11). Implemented by [EntryRepository] (SQLCipher); an
 * interface so the screens can be tested on the JVM, where SQLCipher's native library is not available.
 */
interface EntryStore {
    /** Called on an IO thread by Paging; throws `SessionLockedException` while locked. */
    fun timeline(filter: TimelineFilter): PagingSource<Int, EntrySummary>

    suspend fun create(
        title: String = "",
        body: String = "",
        entryDate: LocalDate? = null,
        mood: Int? = null,
        isFavorite: Boolean = false,
    ): EntryEntity

    suspend fun get(id: String): EntryEntity?

    /** Makes the id of an entry that is about to be written for the first time. */
    val newId: () -> String

    /**
     * Saves an editor's text. With [known], never over a change made by anything else since: that is
     * [SaveResult.Changed], and nothing is written. An entry [known] not to exist yet is created, under the id of
     * [draft]. Without [known] the entry must exist and is written whatever it holds.
     */
    suspend fun save(draft: EntryDraft, known: KnownEntry? = null): SaveResult

    suspend fun setFavorite(id: String, favorite: Boolean)

    suspend fun moveToTrash(id: String)

    suspend fun restore(id: String)

    suspend fun trash(): List<EntrySummary>

    suspend fun deleteForever(id: String)

    /** Search (SPEC 4.7): full text without diacritics, and filters. What is typed is never FTS or SQL syntax. */
    suspend fun search(query: SearchQuery): SearchResults
}

/** Calendar, "on this day" and statistics (SPEC 4.6, 4.8, 4.9). Implemented by [InsightsRepository]. No trash. */
interface InsightsStore {
    /** The days of [month] that have entries. */
    suspend fun month(month: YearMonth): Map<LocalDate, DayMark>

    /** The entries about [day], newest first. */
    suspend fun entriesOn(day: LocalDate): List<TaggedEntry>

    /** The entries about this day in earlier years, newest first. */
    suspend fun onThisDay(today: LocalDate): List<TaggedEntry>

    suspend fun stats(today: LocalDate): DiaryStats

    /** The last [MOOD_COLUMNS] periods, oldest first. */
    suspend fun moods(today: LocalDate, period: MoodPeriod, weekStart: DayOfWeek): List<MoodPoint>
}

/** Templates for new entries (SPEC 4.4). Implemented by [TemplateRepository]. */
interface TemplateStore {
    /** In the order the user gave them. */
    suspend fun all(): List<TemplateEntity>

    suspend fun get(id: String): TemplateEntity?

    /** The id of a template that is about to be created. */
    fun newId(): String

    /** Again under the same [id]: the same template, with this text (a creation that was cut short). */
    suspend fun create(name: String, body: String, id: String = newId()): TemplateEntity

    suspend fun save(id: String, name: String, body: String)

    suspend fun delete(id: String)

    suspend fun move(id: String, up: Boolean)
}

/** Tags (SPEC 4.10). Implemented by [TagRepository]. */
interface TagStore {
    suspend fun all(): List<TagEntity>

    suspend fun getOrCreate(name: String, color: Int? = null): TagEntity

    suspend fun attach(entryId: String, tagId: String)

    suspend fun detach(entryId: String, tagId: String)

    suspend fun tagsOf(entryId: String): List<TagEntity>

    /** False if another tag already has this name (ignoring case). */
    suspend fun rename(id: String, name: String): Boolean

    suspend fun setColor(id: String, color: Int?)

    /** Every entry of [fromId] gets [intoId]; then [fromId] is deleted. */
    suspend fun merge(fromId: String, intoId: String)

    suspend fun delete(id: String)
}
