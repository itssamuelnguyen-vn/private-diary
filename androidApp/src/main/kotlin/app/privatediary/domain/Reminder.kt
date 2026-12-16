package app.privatediary.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

/** When the daily reminder is due (SPEC 4.12), in the phone's own time zone. */
object ReminderTime {
    /** Later than this it is not shown any more: the phone was off, the next day's reminder comes instead. */
    val MAX_LATE: Duration = Duration.ofHours(2)

    /** The first [at] after [now]: later today, or tomorrow. */
    fun next(now: ZonedDateTime, at: LocalTime): ZonedDateTime {
        val today = now.toLocalDate().atTime(at).atZone(now.zone)
        return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(at).atZone(now.zone)
    }

    /** The last [at] that has come by [now]: today's, or yesterday's. */
    fun last(now: ZonedDateTime, at: LocalTime): ZonedDateTime {
        val today = now.toLocalDate().atTime(at).atZone(now.zone)
        return if (today.isAfter(now)) now.toLocalDate().minusDays(1).atTime(at).atZone(now.zone) else today
    }

    /** [planned] has come, at most [MAX_LATE] ago. */
    fun isDue(planned: Instant, now: Instant): Boolean =
        !planned.isAfter(now) && Duration.between(planned, now) <= MAX_LATE
}

/** Where the time of the reminder is kept, outside the diary: it must be readable while the app is locked. */
interface ReminderTimes {
    /** The chosen time; null: no reminder. */
    suspend fun time(): LocalTime?

    suspend fun set(time: LocalTime?)
}

/** Background work that shows the reminder when it is due (WorkManager). At most one is planned. */
interface ReminderPlan {
    /** When the planned reminder is due; null when none is planned. */
    suspend fun planned(): Instant?

    /** Plans the reminder for [at] instead of the one planned before. */
    fun replace(at: Instant)

    /**
     * Plans the next one from within the one running now, which is not cancelled by it. Nothing when one is waiting
     * already: a run can happen twice, and a second one behind the first would always come a day late.
     */
    suspend fun planAfterThis(at: Instant)

    fun cancel()
}

/**
 * The daily reminder (SPEC 4.12). It knows a time of day and nothing else: not the diary, not whether something was
 * written today, no key. Everything here also runs while the app is locked, or right after the phone started.
 */
class Reminders(
    private val times: ReminderTimes,
    private val plan: ReminderPlan,
    private val now: () -> ZonedDateTime = ZonedDateTime::now,
) {
    suspend fun time(): LocalTime? = times.time()

    suspend fun turnOn(at: LocalTime) {
        times.set(at)
        plan.replace(ReminderTime.next(now(), at).toInstant())
    }

    suspend fun turnOff() {
        times.set(null)
        plan.cancel()
    }

    /**
     * The phone started, or its clock or time zone changed: plans again for the same time of day. A reminder that has
     * just come due and only waits to be shown is left alone, or setting the clock would swallow it.
     */
    suspend fun planAgain() {
        val at = times.time()
        if (at == null) {
            plan.cancel()
            return
        }
        val now = now()
        val waiting = plan.planned()
        if (waiting != null && ReminderTime.isDue(waiting, now.toInstant())) return
        plan.replace(ReminderTime.next(now, at).toInstant())
    }

    /** Settings are open: a reminder that is on but has lost its plan is planned again (review phase-3d #5). */
    suspend fun repair() {
        if (times.time() != null && plan.planned() == null) planAgain()
    }

    /**
     * The planned work runs: plans the next day and says whether to show the reminder now. That follows from the time
     * of day alone, not from when the work was meant to run: a plan that went wrong rights itself at its next run.
     */
    suspend fun onRun(): Boolean {
        val at = times.time() ?: return false
        val now = now()
        plan.planAfterThis(ReminderTime.next(now, at).toInstant())
        return ReminderTime.isDue(ReminderTime.last(now, at).toInstant(), now.toInstant())
    }
}
