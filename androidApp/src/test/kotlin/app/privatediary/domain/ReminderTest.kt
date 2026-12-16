package app.privatediary.domain

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** SPEC 4.12: one reminder a day at a time of day, planned one day at a time, at most two hours late. */
class ReminderTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val evening = LocalTime.of(21, 30)
    private var now = at("2026-12-16T20:00")
    private val times = FakeTimes()
    private val plan = FakePlan()
    private val reminders = Reminders(times, plan) { now }

    private fun at(text: String, zone: ZoneId = this.zone) = java.time.LocalDateTime.parse(text).atZone(zone)

    private class FakeTimes : ReminderTimes {
        var value: LocalTime? = null
        override suspend fun time() = value
        override suspend fun set(time: LocalTime?) {
            value = time
        }
    }

    private class FakePlan : ReminderPlan {
        var at: Instant? = null
        val calls = mutableListOf<String>()
        override suspend fun planned() = at
        override fun replace(at: Instant) {
            this.at = at
            calls += "replace"
        }

        override suspend fun planAfterThis(at: Instant) {
            this.at = at
            calls += "after"
        }

        override fun cancel() {
            at = null
            calls += "cancel"
        }
    }

    @Test
    fun `the next time is later today, or tomorrow`() {
        assertEquals(at("2026-12-16T21:30"), ReminderTime.next(now, evening))
        assertEquals(at("2026-12-17T21:30"), ReminderTime.next(at("2026-12-16T21:30"), evening))
        assertEquals(at("2027-01-01T06:00"), ReminderTime.next(at("2026-12-31T23:59"), LocalTime.of(6, 0)))
    }

    @Test
    fun `an hour that a clock change skips still gives one reminder that day`() {
        val berlin = ZoneId.of("Europe/Berlin")
        val next = ReminderTime.next(at("2027-03-28T00:00", berlin), LocalTime.of(2, 30))
        assertEquals(at("2027-03-28T03:30", berlin), next)
    }

    @Test
    fun `a reminder is shown up to two hours late, never early`() {
        val due = Instant.parse("2026-12-16T14:30:00Z")
        assertFalse(ReminderTime.isDue(due, due.minusSeconds(1)))
        assertTrue(ReminderTime.isDue(due, due))
        assertTrue(ReminderTime.isDue(due, due.plusSeconds(7200)))
        assertFalse(ReminderTime.isDue(due, due.plusSeconds(7201)))
    }

    @Test
    fun `turning it on plans the next one, turning it off forgets the time`() = runBlocking {
        reminders.turnOn(evening)
        assertEquals(at("2026-12-16T21:30").toInstant(), plan.at)
        reminders.turnOff()
        assertNull(times.value)
        assertNull(plan.at)
    }

    @Test
    fun `another time zone means the same time of day there`() = runBlocking {
        reminders.turnOn(evening)
        now = at("2026-12-16T15:00", ZoneId.of("Europe/Berlin"))
        reminders.planAgain()
        assertEquals(at("2026-12-16T21:30", ZoneId.of("Europe/Berlin")).toInstant(), plan.at)
    }

    @Test
    fun `planning again keeps a reminder that is due and not shown yet`() = runBlocking {
        reminders.turnOn(evening)
        now = at("2026-12-16T22:00") // the phone was off at 21:30
        reminders.planAgain()
        assertEquals(at("2026-12-16T21:30").toInstant(), plan.at)
        now = at("2026-12-17T08:00") // off all night: too late for that one
        reminders.planAgain()
        assertEquals(at("2026-12-17T21:30").toInstant(), plan.at)
    }

    @Test
    fun `planning again without a reminder plans nothing`() = runBlocking {
        reminders.planAgain()
        assertEquals(listOf("cancel"), plan.calls)
    }

    @Test
    fun `each run plans the next day without cancelling itself`() = runBlocking {
        reminders.turnOn(evening)
        now = at("2026-12-16T21:41")
        assertTrue(reminders.onRun())
        assertEquals(at("2026-12-17T21:30").toInstant(), plan.at)
        assertEquals(listOf("replace", "after"), plan.calls)
    }

    @Test
    fun `a run that comes too late shows nothing but plans the next one`() = runBlocking {
        reminders.turnOn(evening)
        now = at("2026-12-17T07:00")
        assertFalse(reminders.onRun())
        assertEquals(at("2026-12-17T21:30").toInstant(), plan.at)
    }

    @Test
    fun `a run after the reminder was turned off does nothing`() = runBlocking {
        assertFalse(reminders.onRun())
        assertEquals(emptyList(), plan.calls)
    }

    @Test
    fun `a work meant for another moment still reminds at today's time`() = runBlocking {
        reminders.turnOn(evening)
        // The run of a plan that went wrong, a day after it was due.
        now = at("2026-12-18T21:32")
        assertTrue(reminders.onRun())
        assertEquals(at("2026-12-19T21:30").toInstant(), plan.at)
        // Just after midnight, the last one is yesterday's.
        times.value = LocalTime.of(23, 50)
        now = at("2026-12-20T00:20")
        assertTrue(reminders.onRun())
    }

    @Test
    fun `a reminder that is on and has lost its plan gets one, a plan that is there stays`() = runBlocking {
        reminders.repair()
        assertEquals(emptyList(), plan.calls, "off: nothing to repair")
        times.value = evening
        reminders.repair()
        assertEquals(at("2026-12-16T21:30").toInstant(), plan.at)
        reminders.repair()
        assertEquals(listOf("replace"), plan.calls)
    }
}
