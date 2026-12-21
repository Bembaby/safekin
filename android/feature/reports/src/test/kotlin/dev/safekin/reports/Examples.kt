package dev.safekin.reports

import dev.safekin.domain.Cuff
import dev.safekin.domain.CuffMethod
import dev.safekin.domain.History
import dev.safekin.domain.ImportState
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.Metric
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import dev.safekin.domain.Pulse
import dev.safekin.domain.Reading
import dev.safekin.domain.Recording
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Selection
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Stage
import dev.safekin.domain.StepTotal
import dev.safekin.domain.Template
import dev.safekin.domain.Visit
import dev.safekin.domain.buildVisit
import dev.safekin.domain.heart
import dev.safekin.domain.sleep
import dev.safekin.domain.steps
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

internal val zone = ZoneId.of("America/New_York")
internal val today = LocalDate.of(2026, 12, 8)
internal val period = Period.closed(today, 35)
internal val written = Instant.parse("2026-12-08T14:10:00Z")
internal val event = Instant.parse("2026-12-07T11:00:00Z")
internal val offset = ZoneOffset.ofHours(-5)
internal val entry = Note(event, offset, written, "Morning walk before breakfast.")
internal val hidden = entry.copy(id = UUID.randomUUID(), text = "Do not include this line")
internal val cuff = Cuff(event, offset, 118, 72, CuffMethod.UPPER_ARM)

internal fun example(
    selection: Selection = Selection(period, Template.ACTIVITY),
    firstStep: Long? = 4700,
    source: String = "Example tracker",
    method: Recording = Recording.AUTOMATIC,
    overrideLatest: Instant? = null
): Visit {
    val profile =
        LocalProfile(
            zone,
            4,
            Metric.entries.toSet(),
            null,
            null,
            0,
            false,
            false,
            emptyMap(),
            null,
            true
        )
    val sourceData =
        checkNotNull(Visit::class.java.getResourceAsStream("/visit.json")).bufferedReader().use {
            it.readText()
        }
    val values =
        sourceData
            .substringAfter("\"steps\"")
            .substringAfter('[')
            .substringBefore(']')
            .split(",")
            .map { it.trim().toLongOrNull() }
            .toMutableList()
    check(values.size == 35)
    values[0] = firstStep
    val origin = Source(source, method)
    val start = event.minusSeconds(25200)
    val observations =
        listOf(
            Reading(
                "not-a-file-id",
                Metric.SLEEP,
                origin,
                start,
                event,
                offset,
                offset,
                stages =
                    listOf(
                        Stage(start, start.plusSeconds(900), SleepPhase.LIGHT),
                        Stage(start.plusSeconds(1000), event, SleepPhase.REM)
                    )
            ),
            Reading(
                "redacted",
                Metric.HEART,
                origin,
                event,
                event.plusSeconds(300),
                pulses =
                    listOf(
                        Pulse(event, 74),
                        Pulse(event.plusSeconds(90), 80)
                    )
            ),
            Reading("activity", Metric.STEPS, origin, event, event.plusSeconds(300), steps = 600)
        )
    val days =
        values.mapIndexed { i, number ->
            steps(period.dates[i], StepTotal(number, setOf(source)), today)
        } +
            heart(period.last, observations, zone, today) +
            sleep(period.last, observations, zone, today)
    val imports =
        Metric.entries.associateWith { metric ->
            val lastEnd = observations.filter { it.metric == metric }.maxOfOrNull { it.end }
            ImportState(metric, RefreshStatus.COMPLETE, written, written, overrideLatest ?: lastEnd)
        }
    val history =
        History(
            profile,
            days,
            imports,
            listOf(entry, hidden),
            listOf(cuff),
            emptySet()
        )
    return buildVisit(history, selection, written, true, observations)
}

internal fun PreparedFile.bytes() = ByteArrayOutputStream().also(::copyTo).toByteArray()
