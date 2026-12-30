package dev.safekin.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

enum class Template(val title: String, val metrics: Set<Metric>, val cuff: Boolean) {
    GENERAL("General doctor visit", Metric.standard, true),
    HEART("Cardiovascular", setOf(Metric.HEART), true),
    SLEEP("Sleep", setOf(Metric.SLEEP), false),
    ACTIVITY("Activity and mobility", setOf(Metric.STEPS), false),
    SYMPTOMS("Symptom history", emptySet(), false),
    COMPLETE("Comprehensive", Metric.standard, true),
    CUSTOM("Custom", emptySet(), false)
}

data class Selection(
    val period: Period,
    val template: Template = Template.GENERAL,
    val metrics: Set<Metric> = template.metrics,
    val includeCuff: Boolean = template.cuff,
    val noteIds: Set<UUID> = emptySet(),
    val question: String = "",
    val name: String = "",
    val age: Int? = null,
    val compare: Boolean = true,
    val detail: Boolean = false,
    val stageSummary: Boolean = template == Template.SLEEP || detail
) {
    init {
        require(question.length <= 280 && name.length <= 80 && (age == null || age in 18..130))
        require((question + name).none { it.isISOControl() && it != '\n' })
    }
}

/**
 * The report needs refresh status, never the import checkpoint or an unrelated observation time.
 */
data class VisitFreshness(
    val status: RefreshStatus,
    val completed: Instant?,
    val latestInRange: Instant?
)

data class Visit(
    val selection: Selection,
    val revision: Long,
    val zone: ZoneId,
    val prepared: Instant,
    val synthetic: Boolean,
    val days: List<Day>,
    val comparisons: Map<Metric, Comparison>,
    val imports: Map<Metric, VisitFreshness>,
    val notes: List<Note>,
    val cuffs: List<Cuff>,
    val observations: List<Reading>
) {
    val today: LocalDate
        get() = prepared.atZone(zone).toLocalDate()
}

fun buildVisit(
    history: History,
    selection: Selection,
    prepared: Instant,
    synthetic: Boolean,
    retained: List<Reading>
): Visit {
    val zone = history.profile.zone
    val period = selection.period
    val today = prepared.atZone(zone).toLocalDate()
    require(period.last <= today)
    val days = selection.metrics.sorted().flatMap { metric ->
        history.series(metric, period).map {
            if (it.detailExpired || !selection.stageSummary) it.copy(sleepDetail = null) else it
        }
    }
    val comparison = mutableMapOf<Metric, Comparison>()
    if (selection.compare) {
        val end = minOf(period.last, today.minusDays(1))
        val fixed = Period.closed(end.plusDays(1), 35)
        if (fixed.first in period && end in period) {
            for (metric in selection.metrics.filter { it.comparable }) {
                val rows = history.series(metric, fixed)
                comparison[metric] = comparePeriods(rows.take(28), rows.takeLast(7))
            }
        }
    }
    val notes =
        history.notes.filter {
            it.id in selection.noteIds && it.event.atZone(zone).toLocalDate() in period
        }
    require(notes.size == selection.noteIds.size)
    val cuffs =
        history.cuffs.filter { selection.includeCuff && it.at.atZone(zone).toLocalDate() in period }
    val from = period.start(zone)
    val until = period.end(zone)
    val records =
        if (selection.detail) {
            retained.mapNotNull { record ->
                if (record.metric !in selection.metrics) return@mapNotNull null
                when (record.metric) {
                    // A total for a crossing interval cannot be split into observed parts.
                    Metric.STEPS -> record.takeIf { it.start >= from && it.end <= until }

                    Metric.SLEEP -> {
                        if (record.end < from || record.end >= until ||
                            (
                                history.profile.writer != null &&
                                    record.source.writer != history.profile.writer
                                )
                        ) {
                            return@mapNotNull null
                        }
                        if (selection.stageSummary) record else record.copy(stages = emptyList())
                    }

                    Metric.HEART -> {
                        val selected = record.pulses.filter { it.at >= from && it.at < until }
                        if (selected.isEmpty()) null else record.copy(pulses = selected)
                    }

                    else -> when (record.metric.shape) {
                        Shape.INTERVAL -> record.takeIf { it.start >= from && it.end <= until }

                        Shape.POINT -> record.takeIf { it.start >= from && it.start < until }

                        else -> {
                            val selected = record.samples.filter { it.at >= from && it.at < until }
                            if (selected.isEmpty()) null else record.copy(samples = selected)
                        }
                    }
                }
            }
        } else {
            emptyList()
        }
    return Visit(
        selection,
        history.profile.revision,
        zone,
        prepared,
        synthetic,
        days,
        comparison,
        history.imports
            .filterKeys { it in selection.metrics }
            .mapValues { (_, state) ->
                val verifiedFrom = state.repairBefore?.atStartOfDay(zone)?.toInstant()
                val end =
                    state.latest?.takeIf {
                        it >= from && it < until && (verifiedFrom == null || it >= verifiedFrom)
                    }
                VisitFreshness(state.status, state.completed, end)
            },
        notes,
        cuffs,
        records
    )
}
