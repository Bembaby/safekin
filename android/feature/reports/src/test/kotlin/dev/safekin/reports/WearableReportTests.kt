package dev.safekin.reports

import dev.safekin.domain.Issue
import dev.safekin.domain.Metric
import dev.safekin.domain.Period
import dev.safekin.domain.Reading
import dev.safekin.domain.Recording
import dev.safekin.domain.Sample
import dev.safekin.domain.Selection
import dev.safekin.domain.Shape
import dev.safekin.domain.SleepDetail
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Template
import dev.safekin.domain.Visit
import dev.safekin.domain.summarizeSamples
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearableReportTests {
    private fun text(visit: Visit, appendix: Boolean, size: Paper) =
        pdf(visit, size, appendix).use { file ->
            Loader.loadPDF(file.bytes()).use { PDFTextStripper().getText(it) }
        }

    private fun PreparedFile.record(index: Int) =
        text(0).split(',').zip(text(index).split(',')).toMap()

    @Test
    fun stageTotalsAreAvailableWithoutIndividualIntervalsAndGapsStayExplicit() {
        val selected = Selection(period, Template.SLEEP)
        val visit = example(selected)
        assertTrue(visit.observations.isEmpty())
        assertFalse(Dataset.STAGES.available(visit))
        csv(visit, Dataset.DAILY).use {
            val last = it.record(35)
            assertEquals("2", last["schema_version"])
            assertEquals("25200", last["quantity"])
            assertEquals("900", last["light_seconds"])
            assertEquals("24200", last["rem_seconds"])
            assertEquals("", last["deep_seconds"])
            assertEquals("100", last["unclassified_seconds"])
            assertEquals("PARTIAL", last["stage_status"])
            assertEquals("MISSING", it.record(1)["stage_status"])
            assertEquals("", it.record(1)["light_seconds"])
        }
        val limited = example(selected.copy(stageSummary = false, detail = true))
        assertTrue(limited.observations.single().stages.isEmpty())
        assertFalse(Dataset.STAGES.available(limited))
        csv(limited, Dataset.DAILY).use { assertFalse(it.text(0).contains("stage_status")) }
        csv(limited, Dataset.SESSIONS).use { assertEquals("NOT_SELECTED", it.record(1)["quality"]) }
        for (paper in Paper.entries) {
            val brief = text(visit, false, paper)
            assertTrue(brief.contains("Estimated sleep stages on 1 of 35 dates"))
            assertTrue(brief.contains("Light 0h 15m"))
            assertTrue(brief.contains("Unclassified 0h 1m 40s"))
            assertFalse(brief.contains("Retained observations"))
            assertFalse(text(limited, true, paper).contains("Estimated sleep stages"))
        }
    }

    @Test
    fun conflictDoesNotEraseDurationOrLeakStageTotals() {
        val visit = example(Selection(period, Template.SLEEP))
        val conflict = visit.days.last().copy(
            sleepDetail = SleepDetail(emptyMap(), null, Issue.OVERLAP)
        )
        val corrected = visit.copy(days = visit.days.dropLast(1) + conflict)
        csv(corrected, Dataset.DAILY).use {
            val row = it.record(35)
            assertEquals("25200", row["quantity"])
            assertEquals("", row["rem_seconds"])
            assertEquals("OVERLAP", row["stage_status"])
        }
        assertTrue(text(corrected, true, Paper.LETTER).contains("Stage times conflict"))
    }

    private fun additionalReadings(): Visit {
        val metrics = Metric.entries.toSet() - Metric.standard
        val selection =
            Selection(Period(period.last, period.last), Template.CUSTOM, metrics, detail = true)
        val entries = metrics.map { metric ->
            val sample = when (metric) {
                Metric.SKIN_TEMPERATURE -> Sample(
                    event,
                    -0.125,
                    qualifier = "WRIST",
                    baselineC = 34.25
                )

                Metric.BLOOD_PRESSURE -> Sample(event, 112.5, 72.0, "RIGHT_UPPER_ARM_SITTING")

                Metric.OXYGEN -> Sample(event, 97.25)

                else -> Sample(event, 15.5)
            }
            val end = if (metric.shape == Shape.POINT) event else event.plusSeconds(120)
            Reading(
                "private-id",
                metric,
                Source("Synthetic writer", Recording.AUTOMATIC, "Test device"),
                event,
                end,
                offset,
                offset,
                samples = listOf(sample)
            )
        }
        val days = metrics.map { summarizeSamples(it, period.last, entries, zone, today) }
        return example(selection).copy(days = days, observations = entries)
    }

    @Test
    fun everySupplementaryMetricHasAnAccessibleDailySummaryAndExactTypedDetail() {
        val visit = additionalReadings()
        for (dataset in listOf(Dataset.DAILY, Dataset.WEARABLE)) {
            assertTrue(dataset.available(visit))
            csv(visit, dataset).use { file ->
                val rows = (1..file.rowCount).associate { row ->
                    val record = file.record(row)
                    assertEquals(file.text(0).split(',').size, file.text(row).split(',').size)
                    assertFalse(file.text(row).contains("private-id"))
                    assertFalse(file.text(row).contains("Synthetic writer"))
                    assertFalse(file.text(row).contains("Test device"))
                    record.getValue("metric") to record
                }
                assertEquals(visit.selection.metrics.map { it.name }.toSet(), rows.keys)
                val skin = rows.getValue("SKIN_TEMPERATURE")
                assertEquals("-0.125", skin["quantity"])
                assertEquals("Cel", skin["unit"])
                assertEquals("34.25", skin["baseline_c"])
                assertEquals("WRIST", skin["qualifier"])
                assertEquals("97.25", rows.getValue("OXYGEN")["quantity"])
                assertEquals("percent", rows.getValue("OXYGEN")["unit"])
                val pressure = rows.getValue("BLOOD_PRESSURE")
                assertEquals("112.5", pressure["quantity"])
                assertEquals(
                    "72",
                    pressure[
                        if (dataset ==
                            Dataset.DAILY
                        ) {
                            "latest_diastolic"
                        } else {
                            "diastolic"
                        }
                    ]
                )
                if (dataset == Dataset.DAILY) {
                    assertEquals("2", pressure["schema_version"])
                    assertTrue(rows.values.all { it["eligible"] == "false" })
                } else {
                    assertEquals("1", pressure["schema_version"])
                    assertEquals("", skin["interval_end_utc"])
                    assertEquals(
                        event.plusSeconds(120).toString(),
                        rows.getValue("DISTANCE")["interval_end_utc"]
                    )
                }
            }
        }
        for (size in Paper.entries) {
            val appendix = text(visit, true, size)
            assertTrue(appendix.contains("112.5/72 mmHg"))
            assertTrue(appendix.contains("97.25 %"))
            assertTrue(appendix.contains("baseline 34.25"))
            assertTrue(appendix.contains("-0.125"))
            assertFalse(appendix.contains("private-id"))
            for (metric in visit.selection.metrics) {
                assertTrue(
                    appendix.contains("${metric.title} by day")
                )
            }
        }
    }

    @Test
    fun sleepExampleSeparatesSessionCoverageFromEstimatedStagesAndTimedReadings() {
        val visit = sleepExample()
        assertTrue(visit.observations.isEmpty())
        assertEquals(5, visit.days.count { it.sleepDetail?.hasSpecificStages == true })
        assertEquals(6, visit.days.count { it.metric == Metric.SLEEP && it.recorded })
        val detail = sleepExample(detail = true)
        assertEquals(visit.days, detail.days)
        csv(detail, Dataset.WEARABLE).use { assertEquals(16, it.rowCount) }
        for (size in Paper.entries) {
            val output = text(visit, true, size)
            assertTrue(output.contains("Estimated sleep stages on 5 of 7 dates"))
            assertTrue(output.contains("Deep 1h 6m"))
            assertTrue(output.contains("REM 2h 5m"))
            assertTrue(output.contains("Unclassified 0h 10m"))
            assertTrue(output.contains("No stages recorded"))
            assertTrue(output.contains("7:15:00"))
            assertTrue(output.contains("Stage status"))
            assertFalse(output.contains("1 missing dates"))
            assertTrue(output.contains("Blood oxygen"))
            assertTrue(output.contains("Respiratory rate"))
            assertFalse(output.contains("Retained observations"))
        }
    }

    @Test
    fun unspecifiedSleepAndAwakeStatesAreShownWithoutClaimingLightDeepOrRemCoverage() {
        val selection = Selection(Period(period.last, period.last), Template.SLEEP)
        val initial = example(selection)
        val times = mapOf(
            SleepPhase.SLEEPING to 24000L,
            SleepPhase.AWAKE_IN_BED to 900L,
            SleepPhase.OUT_OF_BED to 300L
        )
        val day = initial.days.single().copy(sleepDetail = SleepDetail(times, 0, null))
        val visit = initial.copy(days = listOf(day))
        csv(visit, Dataset.DAILY).use {
            val row = it.record(1)
            assertEquals("24000", row["sleeping_unspecified_seconds"])
            assertEquals("900", row["awake_in_bed_seconds"])
            assertEquals("300", row["out_of_bed_seconds"])
            assertEquals("", row["rem_seconds"])
        }
        for (size in Paper.entries) {
            val output = text(visit, true, size)
            assertTrue(output.contains("Estimated sleep stages on 0 of 1 date"))
            assertTrue(output.contains("Other reported states"))
            assertTrue(output.contains("Awake in bed"))
            assertTrue(output.contains("Out of bed"))
            assertTrue(output.contains("6:40:00"))
        }
    }

    @Test
    fun expiredDetailsLeaveDailyValuesWithoutPreciseObservationTimes() {
        val plan =
            Selection(Period(period.last, period.last), Template.CUSTOM, setOf(Metric.OXYGEN))
        val source = additionalReadings().days.single { it.metric == Metric.OXYGEN }
        val group = source.readings.single().copy(first = null, last = null)
        val other = group.copy(
            source = group.source.copy(origin = group.source.origin.copy(device = null))
        )
        val expired = source.copy(readings = listOf(group, other), detailExpired = true)
        val visit = example(plan).copy(days = listOf(expired), imports = emptyMap())
        csv(visit, Dataset.DAILY).use {
            assertEquals(2, it.rowCount)
            assertEquals("", it.record(1)["first_utc"])
            assertEquals("", it.record(1)["last_utc"])
            assertEquals("97.25", it.record(1)["quantity"])
            assertEquals("true", it.record(1)["detail_expired"])
        }
        assertFalse(Dataset.WEARABLE.available(visit))
        assertTrue(text(visit, true, Paper.LETTER).contains("Reading times expired"))
    }

    @Test
    fun missingPointHasNoValueAndNoDetailDataset() {
        val plan = Selection(period, Template.CUSTOM, setOf(Metric.OXYGEN), detail = true)
        val visit = example(plan)
        assertFalse(Dataset.WEARABLE.available(visit))
        csv(visit, Dataset.DAILY).use {
            assertEquals("MISSING", it.record(1)["quality"])
            assertEquals("", it.record(1)["quantity"])
            assertEquals("", it.record(1)["samples"])
        }
        assertTrue(text(visit, false, Paper.LETTER).contains("0 of 35 dates recorded"))
    }
}
