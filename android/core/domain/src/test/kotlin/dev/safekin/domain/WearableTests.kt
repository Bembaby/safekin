package dev.safekin.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WearableTests {
    private val zone = ZoneId.of("America/New_York")
    private val date = LocalDate.of(2026, 11, 1)
    private val today = date.plusDays(1)
    private val start = date.atStartOfDay(zone).toInstant()
    private val end = today.atStartOfDay(zone).toInstant()
    private val source = Source("example", Recording.AUTOMATIC, "Example watch")
    private val night =
        Reading(
            "night",
            Metric.SLEEP,
            source,
            start.minusSeconds(3600),
            start.plusSeconds(10800),
            ZoneOffset.ofHours(-4),
            ZoneOffset.ofHours(-5),
            stages = listOf(
                Stage(start.minusSeconds(3600), start, SleepPhase.LIGHT),
                Stage(start, start.plusSeconds(1800), SleepPhase.AWAKE),
                Stage(start.plusSeconds(1800), start.plusSeconds(3600), SleepPhase.UNKNOWN),
                Stage(start.plusSeconds(3600), start.plusSeconds(7200), SleepPhase.DEEP),
                Stage(start.plusSeconds(7200), start.plusSeconds(9000), SleepPhase.REM)
            )
        )

    private fun visit(
        records: List<Reading>,
        days: List<Day>,
        selection: Selection,
        writer: String? = null
    ): Visit {
        val profile = LocalProfile(
            zone, 7, selection.metrics, null, writer, 0, false, false,
            emptyMap(), null, true
        )
        val history = History(profile, days, emptyMap(), emptyList(), emptyList(), emptySet())
        return buildVisit(history, selection, end, true, records)
    }

    @Test
    fun stagesUseElapsedTimeIncludingTheRepeatedHourAndLeaveGapsAcrossNaps() {
        val nap =
            Reading("nap", Metric.SLEEP, source, end.minusSeconds(1200), end.minusSeconds(300))
        val day = sleep(date, listOf(night, nap), zone, today)
        assertEquals(15300L, day.total)
        val detail = requireNotNull(day.sleepDetail)
        assertEquals(3600L, detail.seconds[SleepPhase.DEEP])
        assertEquals(1800L, detail.seconds[SleepPhase.REM])
        assertEquals(1800L, detail.seconds[SleepPhase.AWAKE])
        assertEquals(4500L, detail.unclassified)
        assertEquals(day.total, detail.seconds.values.sum() + requireNotNull(detail.unclassified))
        assertEquals("PARTIAL", detail.status)
        assertTrue(detail.hasStages)
        assertTrue(detail.hasSpecificStages)
        assertEquals("Unclassified" to 4500L, detail.durations.last())
        assertEquals(5, detail.durations.size)
        assertEquals("NO_STAGES", nap.stageSummary?.status)
        val full = nap.copy(stages = listOf(Stage(nap.start, nap.end, SleepPhase.SLEEPING)))
        assertEquals("REPORTED", full.stageSummary?.status)
        val unspecified = requireNotNull(full.stageSummary)
        assertFalse(unspecified.hasSpecificStages)
        assertFalse(unspecified.seconds.containsKey(SleepPhase.DEEP))
        val conflict = night.copy(stages = night.stages + night.stages.first())
        val conflicted = sleep(date, listOf(conflict, nap), zone, today)
        assertEquals(day.total, conflicted.total)
        assertEquals("OVERLAP", conflicted.sleepDetail?.status)
        assertTrue(conflicted.sleepDetail!!.seconds.isEmpty())
        assertNull(sleep(date, listOf(night, night.copy(id = "other")), zone, today).sleepDetail)
        val second = nap.copy(source = source.copy(device = "another"))
        assertNull(sleep(date, listOf(night, second), zone, today).sleepDetail)
        assertEquals("Unclassified", SleepPhase.UNKNOWN.label)
    }

    @Test
    fun fractionalBoundariesReconcileToTheElapsedTimeWithoutInventingStages() {
        val edge = start.plusMillis(1440)
        val item = night.copy(
            start = start,
            end = start.plusSeconds(10),
            stages = listOf(
                Stage(start, edge, SleepPhase.AWAKE),
                Stage(edge, start.plusMillis(8900), SleepPhase.SLEEPING)
            )
        )
        val result = requireNotNull(item.stageSummary)
        assertEquals(1L, result.seconds[SleepPhase.AWAKE])
        assertEquals(8L, result.seconds[SleepPhase.SLEEPING])
        assertEquals(1L, result.unclassified)
        assertFalse(result.hasSpecificStages)
        for (phase in listOf(SleepPhase.LIGHT, SleepPhase.DEEP, SleepPhase.REM)) {
            val brief = item.copy(stages = listOf(Stage(start, edge, phase)))
            assertTrue(brief.stageSummary!!.hasSpecificStages)
        }
    }

    @Test
    fun scopeStagesSeparatelyFromRawSessionTimesAndFilterTheChosenWriter() {
        val days = listOf(sleep(date, listOf(night), zone, today))
        val rows = listOf(night, night.copy(source = source.copy(writer = "different")))
        val plan = Selection(Period(date, date), Template.SLEEP)
        val summary = visit(rows, days, plan)
        assertTrue(summary.observations.isEmpty())
        assertEquals(night.stageSummary, summary.days.single().sleepDetail)
        val raw = visit(rows, days, plan.copy(detail = true), source.writer)
        assertEquals(listOf(night), raw.observations)
        val hidden =
            visit(rows, days, plan.copy(detail = true, stageSummary = false), source.writer)
        assertTrue(hidden.observations.single().stages.isEmpty())
        assertNull(hidden.days.single().sleepDetail)
        assertNull(
            visit(
                rows,
                listOf(days.single().copy(detailExpired = true)),
                plan
            ).days.single().sleepDetail
        )
        val general = visit(rows, days, Selection(plan.period))
        assertEquals(Metric.standard, general.selection.metrics)
        assertTrue(general.days.all { it.sleepDetail == null })
    }

    @Test
    fun vitalsRemainSourceSpecificAndARealZeroIsNotMissing() {
        val metric = Metric.OXYGEN
        fun point(id: String, time: Instant, value: Double, writer: Source = source) =
            Reading(id, metric, writer, time, time, samples = listOf(Sample(time, value)))
        val points = listOf(
            point("first", start, 98.75),
            point("second", start, 97.25),
            point("third", start.plusSeconds(31), 97.5),
            point("fourth", end.minusNanos(1), 97.75),
            point("fifth", start, 0.0, source.copy(method = Recording.MANUAL)),
            point("sixth", start, 94.0, source.copy(device = null)),
            point("tomorrow", end, 99.0)
        )
        val day = summarizeSamples(metric, date, points + night, zone, today)
        assertEquals(3, day.readings.size)
        val group = day.readings.first()
        assertEquals(4, group.count)
        assertEquals(97.25, group.low)
        assertEquals(98.75, group.high)
        assertEquals(97.625, group.median)
        assertEquals(start, group.first)
        assertEquals(end.minusNanos(1), group.last)
        assertEquals(97.75, group.latest, 0.0)
        assertEquals(0.0, day.readings[1].median)
        assertTrue(day.recorded)
        assertNull(day.total)
        assertFalse(day.usable)
        assertEquals(Issue.MISSING, summarizeSamples(metric, date, emptyList(), zone, today).reason)
        assertEquals(Issue.PROVISIONAL, summarizeSamples(metric, date, points, zone, date).reason)
        assertThrows(IllegalArgumentException::class.java) {
            comparePeriods(listOf(day), listOf(day.copy(date = today)))
        }
        val plan =
            Selection(
                Period(date.minusDays(34), date),
                Template.CUSTOM,
                setOf(metric),
                detail = true
            )
        val selected = visit(points + night, listOf(day), plan)
        assertEquals(points.dropLast(1), selected.observations)
        assertTrue(selected.comparisons.isEmpty())
        assertEquals(1, selected.days.count { it.recorded })
    }

    @Test
    fun pressurePairsNeverBecomeIndependentMedians() {
        fun bp(at: Instant, top: Double, bottom: Double) = Reading(
            at.toString(),
            Metric.BLOOD_PRESSURE,
            source,
            at,
            at,
            samples = listOf(Sample(at, top, bottom, "LEFT_UPPER_ARM_SITTING"))
        )
        val result = summarizeSamples(
            Metric.BLOOD_PRESSURE,
            date,
            listOf(bp(start, 126.0, 78.0), bp(start.plusSeconds(3600), 116.0, 75.0)),
            zone,
            today
        )
        val pair = result.readings.single()
        assertEquals(116.0, pair.latest, 0.0)
        assertEquals(75.0, pair.diastolic)
        assertNull(pair.median)
        assertNull(pair.low)
        assertNull(pair.high)
        assertEquals(2, pair.count)
        assertEquals("LEFT_UPPER_ARM_SITTING", pair.source.qualifier)
    }

    @Test
    fun clipSeriesToTheSelectedDatesAndKeepDifferentBaselinesSeparate() {
        val previous = start.minusSeconds(1)
        val samples = listOf(
            Sample(previous, -0.2, qualifier = "WRIST", baselineC = 34.0),
            Sample(start, -0.15, qualifier = "WRIST", baselineC = 34.0),
            Sample(start.plusSeconds(60), 0.75, qualifier = "WRIST", baselineC = 33.0),
            Sample(end, 0.0, qualifier = "WRIST", baselineC = 34.0)
        )
        val series =
            Reading("series", Metric.SKIN_TEMPERATURE, source, previous, end, samples = samples)
        assertEquals(setOf(date.minusDays(1), date, today), series.dates(zone))
        val interval =
            Reading(
                "distance",
                Metric.DISTANCE,
                source,
                start,
                end,
                samples = listOf(Sample(start, 1224.0))
            )
        val crossing = interval.copy(
            id = "crossing",
            start = previous,
            samples = listOf(Sample(previous, 1.0))
        )
        val records =
            listOf(
                crossing,
                interval,
                series,
                series.copy(id = "other", samples = listOf(samples.last()))
            )
        val day = summarizeSamples(series.metric, date, records, zone, today)
        assertEquals(listOf(-0.15, 0.75), day.readings.map { it.median })
        assertEquals(listOf(34.0, 33.0), day.readings.map { it.source.baselineC })
        val selection =
            Selection(
                Period(date, date),
                Template.CUSTOM,
                setOf(interval.metric, series.metric),
                detail = true
            )
        val report = visit(records, listOf(day), selection)
        assertEquals(
            listOf(interval, series.copy(samples = samples.subList(1, 3))),
            report.observations
        )
        assertEquals(Duration.ofHours(25), Duration.between(start, end))
    }

    @Test
    fun enforceMeasurementShapesAndUnits() {
        fun bad(block: () -> Unit) = assertThrows(IllegalArgumentException::class.java) { block() }
        bad { Sample(start, Double.NaN) }
        bad { Sample(start, 2.0, qualifier = "unsafe text") }
        bad { Sample(start, 2.0, Double.POSITIVE_INFINITY) }
        bad { Sample(start, 2.0, baselineC = Double.NEGATIVE_INFINITY) }
        fun checkSample(metric: Metric, value: Sample) =
            Reading("id", metric, source, start, start, samples = listOf(value))
        bad { checkSample(Metric.OXYGEN, Sample(start, 101.0)) }
        bad { checkSample(Metric.OXYGEN, Sample(start, 50.0, baselineC = 36.0)) }
        bad { checkSample(Metric.RESPIRATION, Sample(start, -1.0)) }
        bad { checkSample(Metric.BLOOD_PRESSURE, Sample(start, 120.0)) }
        bad { checkSample(Metric.BLOOD_PRESSURE, Sample(start, 120.0, -72.0)) }
        bad { checkSample(Metric.HRV_RMSSD, Sample(start, 2.0, 3.0)) }
        bad { checkSample(Metric.RESTING_HEART, Sample(end, 69.0)) }
        bad { night.copy(samples = listOf(Sample(start, 4.0))) }
        assertEquals("ms", Metric.HRV_RMSSD.unit)
        assertEquals("Blood oxygen", Metric.OXYGEN.title)
        assertTrue(Metric.entries.all { it.description.isNotBlank() })
    }
}
