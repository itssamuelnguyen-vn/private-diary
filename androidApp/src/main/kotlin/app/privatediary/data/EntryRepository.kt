package app.privatediary.data

import androidx.paging.PagingSource
import androidx.room.withTransaction
import app.privatediary.data.db.EntryEntity
import app.privatediary.data.db.EntrySummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What an editor saves (SPEC 4.4). The id is the only thing an editor may keep in saved state. */
data class EntryDraft(
    val id: String,
    val entryDate: String,
    val title: String,
    val body: String,
    val mood: Int?,
    val isFavorite: Boolean,
) {
    override fun toString() = "EntryDraft(id=$id)"
}

fun EntryEntity.toDraft() = EntryDraft(id, entryDate, title, body, mood, isFavorite)

/** A new row (SPEC 3.1, 3.2): written on this phone, version 1. */
internal fun newEntry(
    id: String,
    entryDate: String,
    now: Long,
    title: String,
    body: String,
    tzOffsetMin: Int = 0,
    mood: Int? = null,
    isFavorite: Boolean = false,
) = EntryEntity(
    id = id,
    entryDate = entryDate,
    tzOffsetMin = tzOffsetMin,
    createdAt = now,
    updatedAt = now,
    title = title,
    body = body,
    mood = mood,
    isFavorite = isFavorite,
    wordCount = wordCount(title) + wordCount(body),
    origin = ORIGIN_ANDROID,
)

private const val ORIGIN_ANDROID = "android"
private const val MIN_MOOD = 1
private const val MAX_MOOD = 5
private const val SECONDS_PER_MINUTE = 60

private fun checkMood(mood: Int?) {
    require(mood == null || mood in MIN_MOOD..MAX_MOOD) { "mood is 1..5 or none" }
}

/**
 * Entries (SPEC 3, 4.4, 4.11). Every call runs on IO through [DatabaseHolder] and fails with
 * `SessionLockedException` while the app is locked. Nothing here logs titles, bodies or tags.
 */
class EntryRepository(
    private val holder: DatabaseHolder,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val newId: () -> String = { Uuid7.generate(clock()) },
) : EntryStore {
    override fun timeline(filter: TimelineFilter): PagingSource<Int, EntrySummary> =
        holder.pagingSource { it.entryDao().timeline(filter.favoritesOnly, filter.tagId, filter.withPhotos) }

    override suspend fun create(
        title: String,
        body: String,
        entryDate: LocalDate?,
        mood: Int?,
        isFavorite: Boolean,
    ): EntryEntity {
        checkMood(mood)
        val now = clock()
        val instant = Instant.ofEpochMilli(now)
        val zoneId = zone()
        val date = entryDate ?: instant.atZone(zoneId).toLocalDate()
        val offsetMin = zoneId.rules.getOffset(instant).totalSeconds / SECONDS_PER_MINUTE
        val entry = newEntry(newId(), date.toString(), now, title, body, offsetMin, mood, isFavorite)
        holder.withDb { it.entryDao().insert(entry) }
        return entry
    }

    override suspend fun get(id: String): EntryEntity? = holder.withDb { it.entryDao().get(id) }

    /** Saves an editor's state: bumps `version` and `updated_at`, recounts the words (SPEC 3.2). */
    override suspend fun save(draft: EntryDraft) {
        checkMood(draft.mood)
        LocalDate.parse(draft.entryDate) // 'YYYY-MM-DD' only
        holder.withDb { db ->
            db.withTransaction {
                val current = checkNotNull(db.entryDao().get(draft.id)) { "no such entry" }
                db.entryDao().update(
                    current.copy(
                        entryDate = draft.entryDate,
                        title = draft.title,
                        body = draft.body,
                        mood = draft.mood,
                        isFavorite = draft.isFavorite,
                        wordCount = wordCount(draft.title) + wordCount(draft.body),
                        updatedAt = clock(),
                        version = current.version + 1,
                    ),
                )
            }
        }
    }

    /** Timeline, newest first; pass the last row of a page as [after] for the next one. */
    suspend fun page(after: EntrySummary? = null, limit: Int = DEFAULT_PAGE): List<EntrySummary> = holder.withDb {
        if (after == null) {
            it.entryDao().page(limit)
        } else {
            it.entryDao().pageAfter(after.entryDate, after.createdAt, after.id, limit)
        }
    }

    override suspend fun setFavorite(id: String, favorite: Boolean) {
        holder.withDb { it.entryDao().setFavorite(id, favorite, clock()) }
    }

    override suspend fun moveToTrash(id: String) {
        holder.withDb { it.trashDao().moveToTrash(id, clock()) }
    }

    override suspend fun restore(id: String) {
        holder.withDb { it.trashDao().restore(id, TrashPolicy.purgeCutoff(clock())) }
    }

    override suspend fun trash(): List<EntrySummary> =
        holder.withDb { it.trashDao().trash(TrashPolicy.purgeCutoff(clock())) }

    /** Deletes an entry for good; only from the trash (its tags and attachments rows cascade). */
    override suspend fun deleteForever(id: String) {
        val deleted = holder.withDb { it.trashDao().deleteTrashed(id) }
        check(deleted == 1) { "only an entry in the trash can be deleted for good" }
    }

    /** Full-text search without diacritics (SPEC 3.3). The text typed is never FTS syntax. */
    suspend fun search(text: String, limit: Int = DEFAULT_PAGE): List<EntrySummary> {
        val match = ftsMatch(text) ?: return emptyList()
        return holder.withDb { it.searchDao().search(match, limit) }
    }

    companion object {
        const val DEFAULT_PAGE = 50

        /**
         * Each word becomes a quoted FTS5 string, joined by AND (all words must match); quotes inside are dropped.
         * The tokenizer removes diacritics but keeps đ, a letter of its own (SPEC 3.3), so each d or đ of a word (the
         * first [MAX_STROKE_EXPANSIONS]) is tried both ways: "duong" → ("duong" OR "đuong"), which finds "đường".
         * Only the first [MAX_WORDS] words count, each cut to [MAX_WORD_LENGTH] code points.
         */
        internal fun ftsMatch(text: String): String? {
            val words = text.split(Regex("\\s+"))
                .map { it.replace("\"", "") }
                .filter { it.isNotBlank() }
                .take(MAX_WORDS)
                .map { it.takeCodePoints(MAX_WORD_LENGTH) }
            if (words.isEmpty()) return null
            // Explicit AND: FTS5 refuses an implicit AND next to a parenthesized OR group.
            return words.joinToString(" AND ") { word ->
                val variants = strokeVariants(word.lowercase())
                if (variants.size == 1) "\"${variants[0]}\"" else variants.joinToString(" OR ", "(", ")") { "\"$it\"" }
            }
        }

        private fun strokeVariants(word: String): List<String> {
            var variants = listOf("")
            var expanded = 0
            for (ch in word) {
                val options = if ((ch == 'd' || ch == 'đ') && expanded < MAX_STROKE_EXPANSIONS) {
                    expanded++
                    listOf('d', 'đ')
                } else {
                    listOf(ch)
                }
                variants = variants.flatMap { prefix -> options.map { prefix + it } }
            }
            return variants
        }

        private fun String.takeCodePoints(n: Int): String =
            if (codePointCount(0, length) <= n) this else substring(0, offsetByCodePoints(0, n))

        /** At most 2^3 = 8 strings per word; a Vietnamese syllable has one đ at most. */
        private const val MAX_STROKE_EXPANSIONS = 3

        /** The MATCH string stays bounded: at most 10 words of 50 characters, 80 quoted strings, under 5,000 chars. */
        private const val MAX_WORDS = 10
        private const val MAX_WORD_LENGTH = 50
    }
}
