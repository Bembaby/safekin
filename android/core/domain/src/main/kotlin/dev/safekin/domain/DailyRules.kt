package dev.safekin.domain

import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** Never sum raw step intervals into the platform's priority-aware aggregate. */
fun steps(date: LocalDate, aggregate: StepTotal, today: LocalDate): Day {
    val reason =
        when {
            !aggregate.complete -> Issue.INCOMPLETE
            aggregate.count == null -> Issue.MISSING
            date >= today -> Issue.PROVISIONAL
            aggregate.writers.isEmpty() -> Issue.UNVERIFIED
            else -> null
        }
    return Day(date, Metric.STEPS, aggregate.count, aggregate.writers, reason)
}

fun stages(session: Reading): SleepDetail = stageTotals(listOf(session))

private fun stageTotals(sessions: List<Reading>): SleepDetail {
    val totals = mutableMapOf<SleepPhase, Duration>()
    var uncovered = Duration.ZERO
    for (session in sessions) {
        require(session.metric == Metric.SLEEP)
        var last = session.start
        uncovered += Duration.between(session.start, session.end)
        for (stage in session.stages.sortedBy { it.start }) {
            if (stage.start < session.start || stage.end > session.end ||
                stage.start >= stage.end
            ) {
                return SleepDetail(emptyMap(), null, Issue.INVALID)
            }
            if (stage.start < last) return SleepDetail(emptyMap(), null, Issue.OVERLAP)
            val length = Duration.between(stage.start, stage.end)
            if (stage.type != SleepPhase.UNKNOWN) {
                uncovered -= length
                totals[stage.type] = (totals[stage.type] ?: Duration.ZERO) + length
            }
            last = stage.end
        }
    }
    // Apportion fractional seconds once so displayed components add up to elapsed seconds.
    // A phase the source never reported must stay absent.
    totals[SleepPhase.UNKNOWN] = uncovered
    val seconds = totals.mapValues { it.value.seconds }.toMutableMap()
    val elapsed = totals.values.fold(Duration.ZERO, Duration::plus).seconds
    val remainder = (elapsed - seconds.values.sum()).toInt()
    for (phase in totals.keys.sortedByDescending { totals.getValue(it).nano }.take(remainder)) {
        seconds[phase] = seconds.getValue(phase) + 1L
    }
    val gaps = seconds.remove(SleepPhase.UNKNOWN)
    return SleepDetail(seconds, gaps, null)
}

fun sleep(
    date: LocalDate,
    records: List<Reading>,
    zone: ZoneId,
    today: LocalDate,
    selectedWriter: String? = null
): Day {
    val entries =
        records
            .filter {
                it.metric == Metric.SLEEP &&
                    it.end.atZone(zone).toLocalDate() == date &&
                    (selectedWriter == null || it.source.writer == selectedWriter)
            }
            .sortedBy { it.start }
    val origins = entries.map { it.source.writer }.toSet()
    val sources =
        entries
            .map {
                val s = it.source
                listOf(s.writer, s.device.orEmpty(), s.method.name).joinToString("|")
            }
            .toSet()
    val issue =
        when {
            entries.isEmpty() -> Issue.MISSING
            origins.size > 1 -> Issue.MULTIPLE_WRITERS
            entries.zipWithNext().any { (a, b) -> a.end > b.start } -> Issue.OVERLAP
            date >= today -> Issue.PROVISIONAL
            sources.size > 1 -> Issue.UNVERIFIED
            else -> null
        }
    val seconds =
        if (issue == null || issue == Issue.PROVISIONAL || issue == Issue.UNVERIFIED) {
            entries
                .fold(Duration.ZERO) { total, r -> total + Duration.between(r.start, r.end) }
                .seconds
        } else {
            null
        }
    val breakdown = if (seconds != null && sources.size == 1) stageTotals(entries) else null
    return Day(
        date,
        Metric.SLEEP,
        seconds,
        sources,
        issue,
        sessions = entries.size,
        sleepDetail = breakdown
    )
}

fun heart(date: LocalDate, records: List<Reading>, zone: ZoneId, today: LocalDate): Day {
    val stats =
        records
            .filter { it.metric == Metric.HEART }
            .groupBy { it.source }
            .mapNotNull { (origin, list) ->
                val pulses =
                    list.flatMap { it.pulses }.filter { it.at.atZone(zone).toLocalDate() == date }
                if (pulses.isEmpty()) return@mapNotNull null
                val sorted = pulses.map { it.bpm }.sorted()
                HeartStats(
                    OriginGroup(origin.writer, origin.device, origin.method, origin.context),
                    sorted.first(),
                    sorted.last(),
                    middle(sorted),
                    sorted.size,
                    pulses.minOf { it.at },
                    pulses.maxOf { it.at }
                )
            }
            .sortedWith(
                compareBy(
                    { it.group.writer },
                    { it.group.device },
                    { it.group.method },
                    { it.group.context }
                )
            )
    val reason =
        when {
            stats.isEmpty() -> Issue.MISSING
            date >= today -> Issue.PROVISIONAL
            else -> null
        }
    return Day(
        date,
        Metric.HEART,
        null,
        stats.map { it.group.writer }.toSet(),
        reason,
        heart = stats
    )
}

internal fun middle(values: List<Long>): Double {
    require(values.isNotEmpty())
    return values[(values.size - 1) / 2] / 2.0 + values[values.size / 2] / 2.0
}

fun comparePeriods(earlier: List<Day>, recent: List<Day>): Comparison {
    require(earlier.isNotEmpty() && recent.isNotEmpty())
    val both = earlier + recent
    require(both.zipWithNext().all { (a, b) -> b.date > a.date })
    require(both.map { it.metric }.distinct().size == 1 && both.first().metric.comparable)
    fun policies(rows: List<Day>) = rows
        .filter { it.usable }
        .map { listOf(it.sources, it.normalization, it.rule, it.eligibility) }
        .distinct()
    fun window(rows: List<Day>): Coverage {
        val values = rows.filter { it.usable }.map { requireNotNull(it.total) }.sorted()
        val required = maxOf(2, (rows.size * 7 + 9) / 10)
        val eligible = values.size >= required && policies(rows).size == 1
        return Coverage(values.size, if (eligible) middle(values) else null, rows.size)
    }
    return Comparison(window(earlier), window(recent), policies(both).size <= 1)
}
