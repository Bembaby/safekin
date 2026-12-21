package dev.safekin.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyRuleTests {
    private val zone = ZoneId.of("America/New_York")
    private val date = LocalDate.of(2026, 12, 2)
    private val today = date.plusDays(6)
    private val source = Source("a", Recording.AUTOMATIC, "example")

    private fun at(hour: Int): Instant =
        date.atStartOfDay(zone).plusHours(hour.toLong()).toInstant()

    private fun sleepReading(a: Int, b: Int) = Reading("id$a", Metric.SLEEP, source, at(a), at(b))

    @Test
    fun clockBoundaries() {
        for ((day, hours) in listOf("2026-03-08" to 23L, "2026-11-01" to 25L)) {
            val p = Period(LocalDate.parse(day), LocalDate.parse(day))
            assertEquals(hours, Duration.between(p.start(zone), p.end(zone)).toHours())
        }
        val step = Reading("s", Metric.STEPS, source, at(-1), at(0), steps = 0)
        assertEquals(setOf(date.minusDays(1)), step.dates(zone))
        assertEquals(2, step.copy(end = at(1)).dates(zone).size)
        assertEquals(setOf(date), sleepReading(-5, 0).dates(zone))
        assertThrows(IllegalArgumentException::class.java) { Period(today, date) }
    }

    @Test
    fun doNotMixSourcesOrInventWearTime() {
        val r =
            Reading(
                "id",
                Metric.HEART,
                source,
                at(5),
                at(21),
                pulses = listOf(Pulse(at(6), 72), Pulse(at(12), 88), Pulse(at(20), 76))
            )
        val other =
            r.copy(
                id = "other",
                source = source.copy(writer = "b"),
                pulses = listOf(Pulse(at(12), 89))
            )
        val day = heart(date, listOf(r, other), zone, today)
        assertEquals(setOf(date), r.dates(zone))
        assertEquals(2, day.heart.size)
        val stats = day.heart.first()
        assertEquals(72L, stats.low)
        assertEquals(88L, stats.high)
        assertEquals(76.0, stats.median, 0.0)
        assertEquals(3, stats.count)
        assertEquals(Duration.ofHours(14), stats.span)
        assertNull(day.total)
        assertEquals(Issue.MISSING, heart(date, emptyList(), zone, today).reason)
        assertEquals(Issue.PROVISIONAL, heart(date, listOf(r), zone, date).reason)
        assertThrows(IllegalArgumentException::class.java) {
            r.copy(pulses = listOf(Pulse(at(4), 10)))
        }
    }

    @Test
    fun keepDeviceMethodAndContextDistinctWithinOneWriter() {
        val variants =
            listOf(
                source.copy(device = null),
                source.copy(context = Context.GENERAL),
                source.copy(context = Context.EXERCISE),
                source.copy(method = Recording.ACTIVE),
                source.copy(device = "second")
            )
        val readings = variants.mapIndexed { i, origin ->
            Reading(
                "pulse-$i",
                Metric.HEART,
                origin,
                at(1),
                at(3),
                pulses = listOf(Pulse(at(2), 70L + i))
            )
        }
        val first = heart(date, readings.reversed(), zone, today)
        assertEquals(first, heart(date, readings, zone, today))
        assertEquals(listOf(70L, 71L, 72L, 73L, 74L), first.heart.map { it.low })
        assertTrue(first.heart.all { it.count == 1 })
    }

    @Test
    fun overlapsAndWriters() {
        val night = sleepReading(-1, 6)
        val nap = sleepReading(12, 13).copy(end = at(12).plusSeconds(1800))
        val readings = listOf(night, nap)
        val day = sleep(date, readings, zone, today)
        assertEquals(2, day.sessions)
        assertEquals(27000L, day.total)
        val overlap = sleepReading(3, 5)
        assertEquals(Issue.OVERLAP, sleep(date, readings + overlap, zone, today).reason)
        assertNull(sleep(date, readings + overlap, zone, today).total)
        val other = nap.copy(source = source.copy(writer = "b"))
        assertEquals(Issue.MULTIPLE_WRITERS, sleep(date, readings + other, zone, today).reason)
        assertEquals(day, sleep(date, readings + other, zone, today, "a"))
        assertEquals(Issue.PROVISIONAL, sleep(date, readings, zone, date).reason)
        assertEquals(Issue.MISSING, sleep(today, readings, zone, today).reason)
        assertEquals(
            Issue.UNVERIFIED,
            sleep(date, listOf(night, nap.copy(source = source.copy(device = "two"))), zone, today)
                .reason
        )
    }

    @Test
    fun stagesDoNotOverrideSessionSpan() {
        val night = sleepReading(-1, 6)
        val a = Stage(at(0), at(1), SleepPhase.LIGHT)
        val b = Stage(at(1), at(2), SleepPhase.REM)
        val unknown = Stage(at(4), at(5), SleepPhase.UNKNOWN)
        val good = stages(night.copy(stages = listOf(b, a, unknown)))
        assertEquals(3600L, good.seconds[SleepPhase.REM])
        assertEquals(18000L, good.unclassified)
        assertEquals(25200L, stages(night).unclassified)
        assertEquals(Issue.OVERLAP, stages(night.copy(stages = listOf(a, a))).issue)
        assertEquals(
            Issue.INVALID,
            stages(night.copy(stages = listOf(a.copy(start = at(-2))))).issue
        )
        assertEquals(Issue.INVALID, stages(night.copy(stages = listOf(b.copy(end = at(7))))).issue)
        assertEquals(Issue.INVALID, stages(night.copy(stages = listOf(b.copy(end = at(1))))).issue)
    }

    @Test
    fun eligibilityAndCutoffs() {
        val aggregate = StepTotal(0, setOf("a"))
        assertEquals(0L, steps(date, aggregate, today).total)
        assertEquals(Issue.INCOMPLETE, steps(date, aggregate.copy(complete = false), today).reason)
        assertEquals(Issue.PROVISIONAL, steps(today, aggregate, today).reason)
        assertEquals(
            Issue.UNVERIFIED,
            steps(date, aggregate.copy(writers = emptySet()), today).reason
        )
        assertEquals(Issue.MISSING, steps(date, aggregate.copy(count = null), today).reason)
        val earlier = Period.closed(date, 10).dates.map { steps(it, aggregate, today) }
        val recent =
            listOf(date, date.plusDays(1)).map { steps(it, aggregate.copy(count = 30), today) }
        assertNull(
            comparePeriods(
                earlier.take(6) + earlier.drop(6).map { it.copy(reason = Issue.INCOMPLETE) },
                recent
            )
                .difference
        )
        assertNull(comparePeriods(earlier, recent.map { it.copy(sources = setOf("b")) }).difference)
        assertNull(comparePeriods(earlier, recent.map { it.copy(rule = 2) }).percent)
        assertNull(comparePeriods(earlier, recent).percent)
        assertEquals(30.0, comparePeriods(earlier, recent).difference!!, 0.01)
        assertEquals(date.minusYears(1), Retention(12).cutoff(date))
        assertEquals(date, Retention(null, date).cutoff(today))
        assertEquals(date, Retention(24, date).cutoff(today))
    }

    @Test
    fun selectedScopeOnly() {
        val period = Period.closed(today, 35)
        val profile =
            LocalProfile(
                zone,
                4,
                setOf(Metric.STEPS),
                null,
                null,
                0,
                false,
                false,
                emptyMap(),
                null,
                true
            )
        val note = Note(at(0), ZoneOffset.UTC, at(1), "Fictional entry")
        val cuff = Cuff(at(0), ZoneOffset.UTC, 120, 80, CuffMethod.UPPER_ARM)
        val history =
            History(
                profile,
                emptyList(),
                Metric.entries.associateWith { ImportState(it) },
                listOf(note),
                listOf(cuff),
                emptySet()
            )
        val plan = Selection(period, Template.ACTIVITY)
        val visit = buildVisit(history, plan, at(160), true, listOf(sleepReading(1, 3)))
        assertEquals(35, visit.days.size)
        assertTrue(visit.notes.isEmpty() && visit.cuffs.isEmpty() && visit.observations.isEmpty())
        assertTrue(visit.comparisons.containsKey(Metric.STEPS))
        assertEquals(setOf(Metric.STEPS), visit.imports.keys)
        val selected = plan.copy(noteIds = setOf(note.id), includeCuff = true)
        assertEquals(listOf(note), buildVisit(history, selected, at(160), true, emptyList()).notes)
        assertThrows(IllegalArgumentException::class.java) {
            buildVisit(
                history,
                selected.copy(noteIds = setOf(UUID.randomUUID())),
                at(160),
                true,
                emptyList()
            )
        }
        val short = plan.copy(period = Period.closed(today, 7))
        assertTrue(buildVisit(history, short, at(160), true, emptyList()).comparisons.isEmpty())
    }
}
