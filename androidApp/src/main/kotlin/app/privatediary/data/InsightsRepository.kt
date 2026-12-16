package app.privatediary.data

import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.EntrySummary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

/** Calendar, "on this day" and statistics (SPEC 4.6, 4.8, 4.9), computed on the phone from the open database. */
class InsightsRepository(private val holder: DatabaseHolder) : InsightsStore {
    override suspend fun month(month: YearMonth): Map<LocalDate, DayMark> = holder.withDb { it.month(month) }

    override suspend fun entriesOn(day: LocalDate): List<TaggedEntry> =
        holder.withDb { it.tagged(it.insightsDao().entriesOn(day.toString())) }

    override suspend fun onThisDay(today: LocalDate): List<TaggedEntry> = holder.withDb { it.onThisDay(today) }

    override suspend fun stats(today: LocalDate): DiaryStats = holder.withDb { it.stats(today) }

    override suspend fun moods(today: LocalDate, period: MoodPeriod, weekStart: DayOfWeek): List<MoodPoint> =
        holder.withDb { it.moods(today, period, weekStart) }
}

private const val TOP_TAGS = 8

internal suspend fun DiaryDatabase.month(month: YearMonth): Map<LocalDate, DayMark> =
    insightsDao().days(month.atDay(1).toString(), month.atEndOfMonth().toString())
        .mapNotNull { row -> parseDay(row.date)?.let { it to DayMark(row.entries, row.mood?.roundToInt()) } }
        .toMap()

internal suspend fun DiaryDatabase.onThisDay(today: LocalDate): List<TaggedEntry> =
    tagged(insightsDao().onThisDay(onThisDayKeys(today), today.withDayOfYear(1).toString()))

internal suspend fun DiaryDatabase.stats(today: LocalDate): DiaryStats {
    val totals = insightsDao().totals()
    val days = insightsDao().writtenDays(today.toString()).mapNotNull(::parseDay)
    return DiaryStats(totals.entries, totals.words, streaks(days, today), insightsDao().topTags(TOP_TAGS))
}

internal suspend fun DiaryDatabase.moods(
    today: LocalDate,
    period: MoodPeriod,
    weekStart: DayOfWeek = DayOfWeek.MONDAY,
): List<MoodPoint> {
    val from = period.starts(today, weekStart).first()
    return moodSeries(insightsDao().moods(from.toString(), today.toString()), today, period, weekStart)
}

/** [entries] with their tags, read with two queries however many there are. */
internal suspend fun DiaryDatabase.tagged(entries: List<EntrySummary>): List<TaggedEntry> {
    if (entries.isEmpty()) return emptyList()
    val links = entries.map { it.id }.chunked(MAX_IDS).flatMap { backupDao().tagLinks(it) }
        .groupBy({ it.entryId }, { it.tagId })
    val tags = if (links.isEmpty()) emptyList() else tagDao().all()
    return entries.map { e ->
        val ids = links[e.id].orEmpty().toSet()
        TaggedEntry(e, tags.filter { it.id in ids })
    }
}

/** Below the number of values SQLite accepts in one statement. */
private const val MAX_IDS = 500
