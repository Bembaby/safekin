package dev.safekin.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.LocalPalette
import dev.safekin.designsystem.OptionSwitch
import dev.safekin.designsystem.Panel
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Section
import dev.safekin.designsystem.Title
import dev.safekin.domain.Comparison
import dev.safekin.domain.Day
import dev.safekin.domain.Metric
import dev.safekin.domain.Period
import dev.safekin.domain.Shape
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.comparePeriods
import java.time.ZoneId

@Composable
fun Overview(s: PhoneState, model: VisitModel, go: (Destination) -> Unit) {
    val history = requireNotNull(s.history)
    val period = Period.closed(s.today, 35)
    val days = history.series(s.metric, period)
    val today = history.series(s.metric, Period(s.today, s.today)).single()
    val last = today.takeIf { it.recorded && s.metric.showLatestDay }
        ?: days.lastOrNull { it.recorded }
    val latest = last?.readings?.singleOrNull()?.takeIf { it.last != null }
    Title("Your overview", true)
    Selector(s, model)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (latest == null) {
            Info(last?.date?.pretty() ?: "Last 35 closed days")
            Figure(last?.formatted() ?: "No record")
        } else {
            SampleSummary(s.metric, latest, s.zone, headline = true)
        }
        if (last != null && last.date < period.last) Info("No newer closed-day value.")
        last?.reason?.let { Info(it.label()) }
        SourceLabel(s.metric)
    }
    if (s.metric == Metric.SLEEP && last != null) {
        Section("Estimated sleep stages") {
            Detail(
                "For sessions ending ${last.date.pretty()}. These estimates cannot diagnose sleep apnea."
            )
            SleepBreakdown(last.sleepDetail, last.detailExpired, last.total, showBars = true)
            val week = days.takeLast(7)
            val observed = week.count { it.sleepDetail?.hasSpecificStages == true }
            Detail(
                "Stage estimates on $observed of the last 7 closed dates. " +
                    "Counts dates with light, deep or REM sleep. Gaps stay unclassified."
            )
            Secondary("Review sleep history") { go(Destination.History) }
        }
    }
    if (!EXAMPLE && s.metric in history.profile.imports && last != today) {
        Section("Today so far") {
            DailyValue(today, s.zone)
            Detail("Today stays out of comparisons. Watch records may arrive later.")
        }
    }
    history.profile.saved?.let { saved ->
        Action("Reopen saved preview", !s.busy) { model.preview(saved, show = true) }
    }
    Action("Prepare visit report") { go(Destination.Reports) }
    Secondary("Add journal entry") { go(Destination.Journal) }
    if (s.metric !in history.profile.imports && !EXAMPLE) {
        Secondary("Choose Health Connect access") { go(Destination.Settings) }
    }
    if (last != null && s.metric.comparable) {
        Section("Five weeks") {
            Detail("The last seven closed days are marked. A blank day has no total.")
            WeekSheet(days, s.metric)
            val gaps = days.takeLast(7).filter { it.total == null }
            if (gaps.isNotEmpty()) {
                Info("No total on " + gaps.joinToString { it.date.format(shortDate) })
            }
            Secondary("Show daily values") { go(Destination.History) }
        }
        ComparisonPanel(days, s.metric)
    } else if (latest != null) {
        Secondary("Show daily values") { go(Destination.History) }
    } else if (last != null) {
        Section("Latest readings") {
            DailyValue(last, s.zone)
            Secondary("Show daily values") { go(Destination.History) }
        }
    }
    if (!EXAMPLE && PRIVATE_READS && s.metric in history.profile.imports) {
        Secondary("Choose wearable readings") { go(Destination.Settings) }
    }
    ImportDetails(s)
    if (!EXAMPLE && history.profile.imports.isNotEmpty()) {
        Secondary("Refresh enabled categories", !s.busy) { model.refresh() }
    }
}

internal fun PhoneState.visibleMetrics(): List<Metric> {
    val saved = requireNotNull(history)
    return Metric.entries.filter {
        it in Metric.standard ||
            (PRIVATE_READS && (it in saved.profile.imports || it in saved.imports))
    }
}

@Composable
fun Selector(s: PhoneState, model: VisitModel) =
    Option("Measurement", s.visibleMetrics(), s.metric, Metric::title, model::select)

@Composable
fun SourceLabel(metric: Metric) {
    Detail(metric.description)
}

@Composable
fun ComparisonPanel(
    days: List<Day>,
    metric: Metric,
    result: Comparison = comparePeriods(days.take(28), days.takeLast(7))
) {
    Section("Daily medians") {
        val palette = LocalPalette.current
        val top = maxOf(result.recent.median ?: 0.0, result.earlier.median ?: 0.0)
        val intervals =
            listOf(
                Triple(result.recent, days.takeLast(7), palette.pen),
                Triple(result.earlier, days.take(28), palette.before)
            )
        intervals.forEach { (stats, rows, ink) ->
            Column(
                Modifier.fillMaxWidth().padding(bottom = 6.dp).semantics(mergeDescendants = true) {
                },
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Info("${rows.first().date.format(shortDate)} to ${rows.last().date.pretty()}")
                Figure(stats.median?.measure(metric) ?: "Unavailable", large = false)
                val share = stats.median?.takeIf { top > 0 }?.div(top) ?: 0.0
                if (share > 0) {
                    Spacer(
                        Modifier.fillMaxWidth(share.toFloat()).height(12.dp).background(ink)
                    )
                }
                Detail("${stats.days} of ${stats.requested} days had a comparable total")
            }
        }
        val delta = result.difference
        Info(
            when {
                !result.compatible -> "Comparison withheld. Source or rule changed."

                delta == null -> "Comparison withheld. Too few comparable days."

                else -> {
                    val percent = result.percent?.let { " (${it.signed { p -> p.number() }}%)" }
                    "Change: ${delta.signed { it.measure(metric) }}${percent.orEmpty()}"
                }
            }
        )
        Detail("Requires 5 of 7 and 20 of 28 comparable days. Gaps are excluded.")
    }
}

/** Days under a rule each. A source shared by every day is stated once, above them. */
@Composable
fun DailyValues(days: List<Day>, zone: ZoneId) {
    val sourced = days.map { it.sources }.filter { it.isNotEmpty() }
    val shared = sourced.distinct().singleOrNull()?.takeIf { sourced.size > 1 }
    if (shared != null && days.none { it.readings.isNotEmpty() }) Detail(sourceLine(shared))
    days.forEach { day ->
        HorizontalDivider()
        DailyValue(day, zone, showSource = shared == null)
    }
}

private fun sourceLine(sources: Collection<String>) =
    "Source: " + sources.joinToString { it.substringBefore('|') }

@Composable
fun DailyValue(day: Day, zone: ZoneId, showSource: Boolean = true) {
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val recorded = day.recorded
        Fact(day.date.pretty(), day.formatted(), if (recorded) Weight.VALUE else Weight.GAP)
        if (recorded) day.reason?.let { Info(it.label()) }
        if (day.sessions > 0) Detail(day.sessions.countLabel("session"))
        day.sleepDetail?.let { SleepBreakdown(it, day.detailExpired, day.total) }
        day.readings.forEach { group -> SampleSummary(day.metric, group, zone) }
        if (showSource && day.sources.isNotEmpty() &&
            day.readings.isEmpty()
        ) {
            Detail(sourceLine(day.sources))
        }
        day.heart.forEach { h ->
            Info("Median ${h.median.number()} bpm, range ${h.low} to ${h.high} bpm")
            Detail(
                "${h.group.writer}, ${h.group.method.name.lowercase()}, " +
                    "${h.group.context.name.lowercase()} context, " +
                    h.count.countLabel("sample")
            )
            Detail("${h.first.pretty(zone)} to ${h.last.pretty(zone)}. Wear time unknown.")
        }
        if (day.detailExpired) Detail("Some supporting detail has expired.")
    }
}

@Composable
fun ImportDetails(s: PhoneState) {
    val history = requireNotNull(s.history)
    val checkpoint = history.imports[s.metric]
    Section("Import status") {
        Info(
            if (EXAMPLE) {
                "Fixed example. No device import."
            } else {
                when {
                    s.metric !in history.profile.imports ->
                        "Import off. Saved history is still available."

                    !s.access.available -> "Health Connect unavailable."

                    s.metric in s.access.unsupported -> "This device does not support this reading."

                    s.metric !in s.access.granted -> "Permission needed."

                    checkpoint == null -> "No completed read."

                    else ->
                        checkpoint.status.name.replace('_', ' ').lowercase().replaceFirstChar {
                            it.uppercase()
                        }
                }
            }
        )
        if (checkpoint != null) {
            Fact("Last attempt", checkpoint.attempted?.pretty(s.zone) ?: "None")
            Fact("Last success", checkpoint.completed?.pretty(s.zone) ?: "None")
            Fact("Latest observed end", checkpoint.latest?.pretty(s.zone) ?: "No observations")
            checkpoint.repairBefore?.let {
                Info("History before ${it.pretty()} needs verification.")
            }
        }
    }
}

private val Metric.showLatestDay: Boolean
    get() = this == Metric.SLEEP || shape != Shape.CORE

@Composable
fun HistoryScreen(s: PhoneState, model: VisitModel) {
    val history = requireNotNull(s.history)
    var size by remember { mutableIntStateOf(7) }
    var index by remember(s.metric, size) { mutableIntStateOf(0) }
    var includeToday by remember(s.metric) {
        mutableStateOf(
            s.metric.showLatestDay && history.days.any {
                it.metric == s.metric && it.date == s.today && it.recorded
            }
        )
    }
    var phase by remember(s.metric) { mutableStateOf<SleepPhase?>(null) }
    val end = if (includeToday) s.today else s.today.minusDays(1)
    val start =
        when (size) {
            180 -> end.plusDays(1).minusMonths(6)
            365 -> maxOf(end.plusDays(1).minusMonths(12), s.today.minusYears(1).plusDays(1))
            else -> end.minusDays(size - 1L)
        }
    val values = history.series(s.metric, Period(start, end)).reversed()
    Title("History", true)
    Panel {
        Selector(s, model)
        Option(
            "Range",
            listOf(7, 14, 30, 35, 90, 180, 365),
            size,
            {
                when (it) {
                    180 -> "6 months"
                    365 -> "12 months"
                    else -> "$it days"
                }
            }
        ) {
            size = it
        }
        OptionSwitch("Include today, still in progress", includeToday) {
            includeToday = it
            index = 0
        }
    }
    Section(s.metric.title) {
        Info("${start.pretty()} to ${end.pretty()}")
        Detail("Dates use ${s.zone.id}.")
        SourceLabel(s.metric)
        if (s.metric == Metric.SLEEP) {
            Detail("Stages are estimates. Unclassified time includes gaps and unknown stages.")
            Option(
                "Sleep view",
                listOf(
                    null, SleepPhase.LIGHT, SleepPhase.DEEP, SleepPhase.REM,
                    SleepPhase.AWAKE, SleepPhase.AWAKE_IN_BED, SleepPhase.OUT_OF_BED,
                    SleepPhase.SLEEPING, SleepPhase.UNKNOWN
                ),
                phase,
                { it?.label ?: "All stages" }
            ) { phase = it }
        }
        val selected = phase
        if (selected == null) {
            DailyValues(values.drop(index).take(14), s.zone)
        } else {
            StageHistory(values, index, selected)
        }
        if (index > 0) Secondary("Newer dates") { index -= 14 }
        if (index + 14 < values.size) Secondary("Older dates") { index += 14 }
    }
    ImportDetails(s)
}
