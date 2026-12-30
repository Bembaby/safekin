package dev.safekin.reports

import dev.safekin.domain.History
import dev.safekin.domain.ImportState
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.Metric
import dev.safekin.domain.Period
import dev.safekin.domain.Reading
import dev.safekin.domain.Recording
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Sample
import dev.safekin.domain.Selection
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Stage
import dev.safekin.domain.Template
import dev.safekin.domain.Visit
import dev.safekin.domain.buildVisit
import dev.safekin.domain.sleep
import dev.safekin.domain.summarizeSamples

/** One week of fictional overnight sessions, with one absent night and one session without stages. */
internal fun sleepExample(detail: Boolean = false): Visit {
    val week = Period.closed(today, 7)
    val metrics = setOf(Metric.SLEEP, Metric.OXYGEN, Metric.RESPIRATION)
    val origin = Source("Example tracker", Recording.AUTOMATIC, "Fictional watch")
    val records = buildList {
        for ((i, date) in week.dates.withIndex()) {
            if (i == 2) continue
            val end = date.atTime(6, 30).atZone(zone).toInstant()
            val minutes = listOf(425, 405, 0, 440, 420, 430, 435)[i]
            val start = end.minusSeconds(minutes * 60L)
            fun at(minute: Int) = start.plusSeconds(minute * 60L)
            fun stage(first: Int, last: Int, phase: SleepPhase) = Stage(at(first), at(last), phase)
            val labels = if (i == 4) {
                emptyList()
            } else {
                listOf(
                    stage(0, 10, SleepPhase.AWAKE),
                    stage(10, 45, SleepPhase.LIGHT),
                    stage(45, 80 + i, SleepPhase.DEEP),
                    stage(80 + i, 100, SleepPhase.LIGHT),
                    stage(100, 120, SleepPhase.REM),
                    stage(120, 155, SleepPhase.LIGHT),
                    stage(155, 180, SleepPhase.DEEP),
                    stage(180, 220, SleepPhase.LIGHT),
                    stage(220, 245, SleepPhase.REM),
                    stage(245, 310, SleepPhase.LIGHT),
                    stage(320, 345, SleepPhase.REM),
                    stage(345, 380, SleepPhase.LIGHT),
                    stage(380, minutes, SleepPhase.REM)
                )
            }
            add(
                Reading(
                    "night-$i",
                    Metric.SLEEP,
                    origin,
                    start,
                    end,
                    offset,
                    offset,
                    stages = labels
                )
            )
            fun point(metric: Metric, minute: Int, value: Double) {
                val time = at(minute)
                add(
                    Reading(
                        "$metric-$i-$minute",
                        metric,
                        origin,
                        time,
                        time,
                        offset,
                        offset,
                        samples = listOf(Sample(time, value))
                    )
                )
            }
            if (i != 3) {
                point(Metric.OXYGEN, 160, 96.0 + i % 2)
                point(Metric.OXYGEN, 290, 97.0 + i % 2)
            }
            point(Metric.RESPIRATION, 230, 14.0 + i % 3)
        }
    }
    val days = week.dates.flatMap { date ->
        listOf(
            sleep(date, records, zone, today),
            summarizeSamples(Metric.OXYGEN, date, records, zone, today),
            summarizeSamples(Metric.RESPIRATION, date, records, zone, today)
        )
    }
    val imports = metrics.associateWith { m ->
        val latest = records.filter { it.metric == m }.maxOf { it.end }
        ImportState(m, RefreshStatus.COMPLETE, written, written, latest)
    }
    val profile =
        LocalProfile(zone, 1, metrics, null, null, 0, false, false, emptyMap(), null, true)
    val history = History(profile, days, imports, emptyList(), emptyList(), setOf(origin.writer))
    val plan = Selection(
        week,
        Template.SLEEP,
        metrics,
        detail = detail,
        question = "Which sleep and breathing records would be useful to bring to my next visit?"
    )
    return buildVisit(history, plan, written, true, records)
}
