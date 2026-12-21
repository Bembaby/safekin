package dev.safekin.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VisitDisclosureTests {
    private val zone = ZoneId.of("America/New_York")
    private val date = LocalDate.parse("2026-11-01")
    private val period = Period(date, date)
    private val start = period.start(zone)
    private val end = period.end(zone)
    private val source = Source("synthetic", Recording.AUTOMATIC)
    private val history =
        History(
            LocalProfile(
                zone,
                8,
                Metric.entries.toSet(),
                null,
                null,
                0,
                false,
                false,
                emptyMap(),
                null,
                true
            ),
            emptyList(),
            Metric.entries.associateWith { ImportState(it) },
            emptyList(),
            emptyList(),
            emptySet()
        )

    private fun visit(records: List<Reading>, detail: Boolean = true) =
        buildVisit(history, Selection(period, detail = detail), end, true, records)

    @Test
    fun neverDiscloseOrProrateAnIntervalThatExtendsOutsideTheGrantedPeriod() {
        val full = Reading("full", Metric.STEPS, source, start, end, steps = 500)
        val records =
            listOf(
                full.copy(id = "early", start = start.minusNanos(1)),
                full.copy(id = "late", end = end.plusNanos(1)),
                full.copy(id = "next", start = end, end = end.plusSeconds(90)),
                full
            )
        assertEquals(listOf(full), visit(records).observations)
        assertTrue(visit(records, false).observations.isEmpty())
    }

    @Test
    fun includeOnlySelectedPulsesAcrossARepeatedClockHour() {
        val early = start.minusNanos(1)
        val late = end.plusSeconds(1)
        val inside =
            listOf(
                Pulse(start, 70),
                Pulse(Instant.parse("2026-11-01T05:30:00Z"), 71),
                Pulse(Instant.parse("2026-11-01T06:30:00Z"), 72),
                Pulse(end.minusNanos(1), 74)
            )
        val outside = listOf(Pulse(early, 60), Pulse(end, 81), Pulse(late, 82))
        val records =
            listOf(
                Reading("mixed", Metric.HEART, source, early, late, pulses = inside + outside),
                Reading("outside", Metric.HEART, source, early, late, pulses = outside)
            )
        val result = visit(records)
        assertEquals(date.plusDays(1), result.today)
        assertEquals(inside, result.observations.single().pulses)
        assertEquals(7, records.first().pulses.size)
        assertTrue(result.comparisons.isEmpty())
    }

    @Test
    fun sleepIsAssignedByEndDateAndNeverSplitAtMidnight() {
        val overnight = Reading("sleep", Metric.SLEEP, source, start.minusSeconds(7200), start)
        assertEquals(
            listOf(overnight),
            visit(listOf(overnight, overnight.copy(id = "later", end = end))).observations
        )
    }

    @Test
    fun reportNeverRevealsASourceEndOutsideSelectedVerifiedDates() {
        fun latest(at: Instant, boundary: LocalDate? = null): Instant? {
            val input =
                ImportState(
                    Metric.HEART,
                    RefreshStatus.COMPLETE,
                    completed = end,
                    latest = at,
                    repairBefore = boundary
                )
            val result =
                buildVisit(
                    history.copy(imports = mapOf(Metric.HEART to input)),
                    Selection(period),
                    end,
                    true,
                    emptyList()
                )
            val freshness = result.imports.getValue(Metric.HEART)
            assertEquals(end, freshness.completed)
            return freshness.latestInRange
        }
        assertNull(latest(start.minusNanos(1)))
        assertEquals(start, latest(start, date))
        assertEquals(end.minusNanos(1), latest(end.minusNanos(1)))
        assertNull(latest(end))
        assertNull(latest(start, date.plusDays(1)))
    }

    @Test
    fun permissionAndRetentionDefaultsDoNotSilentlyOptIn() {
        val local = Access(available = true)
        assertTrue(local.granted.isEmpty())
        assertFalse(local.background || local.history)
        assertEquals(
            mapOf(Category.DETAILS to 12),
            Category.entries.associateWith { it.defaultMonths }.filterValues { it != null }
        )
        assertThrows(IllegalArgumentException::class.java) { Retention(0) }
        assertThrows(IllegalArgumentException::class.java) { Retention(121) }
    }
}
