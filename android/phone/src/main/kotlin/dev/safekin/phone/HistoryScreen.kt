package dev.safekin.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.safekin.domain.Comparison
import dev.safekin.domain.Day
import dev.safekin.domain.Metric
import dev.safekin.domain.Period
import dev.safekin.domain.comparePeriods
import java.time.ZoneId

@Composable
fun Overview(s: PhoneState, model: VisitModel, go: (Destination) -> Unit) {
    val history = requireNotNull(s.history)
    val period = Period.closed(s.today, 35)
    val days = history.series(s.metric, period)
    val last = days.lastOrNull { it.total != null || it.heart.isNotEmpty() }
    Title("Your overview", true)
    Info(s.today.pretty() + " · " + if (EXAMPLE) "Fictional example" else s.zone.id)
    Panel(highlight = true) {
        Info(s.metric.title + " · " + (last?.date?.pretty() ?: "Last 35 closed days"))
        Text(
            last?.formatted() ?: "No record",
            fontSize = 32.sp,
            lineHeight = 38.sp,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
        if (last != null && last.date != period.last) Info("No newer closed-day value.")
        last?.reason?.let { Info(it.label()) }
        SourceLabel(s.metric)
        Selector(s, model)
    }
    if (!EXAMPLE && s.metric in history.profile.imports) {
        val today = history.series(s.metric, Period(s.today, s.today)).single()
        Panel {
            Title("Today so far")
            DailyValue(today, s.zone)
            Info("Today stays out of comparisons. Watch records may arrive later.")
        }
    }
    history.profile.saved?.let { saved ->
        Action("Reopen saved preview", !s.busy) { model.preview(saved, show = true) }
    }
    Action("Prepare visit report") { go(Destination.Reports) }
    if (s.metric !in history.profile.imports && !EXAMPLE) {
        Secondary("Choose Health Connect access") { go(Destination.Settings) }
    }
    if (last != null && s.metric != Metric.HEART) {
        Panel {
            Title("Last seven closed days")
            MiniChart(days.takeLast(7))
            val gaps = days.takeLast(7).filter { it.total == null }
            if (gaps.isNotEmpty()) {
                Info("No total · " + gaps.joinToString { it.date.format(shortDate) })
            }
            Secondary("Show daily values") { go(Destination.History) }
        }
        ComparisonPanel(days, s.metric)
    } else if (s.metric == Metric.HEART && last != null) {
        Panel { DailyValue(last, s.zone) }
    }
    Secondary("Add journal entry") { go(Destination.Journal) }
    ImportDetails(s)
    if (!EXAMPLE && history.profile.imports.isNotEmpty()) {
        Secondary("Refresh enabled categories", !s.busy) { model.refresh() }
    }
}

@Composable
fun Selector(s: PhoneState, model: VisitModel) =
    Option("Measurement", Metric.entries, s.metric, Metric::title, model::select)

@Composable
fun SourceLabel(metric: Metric) {
    Info(
        when (metric) {
            Metric.STEPS -> "Combined steps. Phone steps may be included."
            Metric.SLEEP -> "Session time by end date. May include awake time."
            Metric.HEART -> "Timed samples by source. Wear duration is unknown."
        }
    )
}

@Composable
private fun MiniChart(days: List<Day>) {
    val max = days.mapNotNull { it.total }.maxOrNull()?.coerceAtLeast(1) ?: 1
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        days.forEach { d ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().height(98.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    when (val value = d.total) {
                        null -> Text("?", fontSize = 20.sp)

                        0L -> Text("0")

                        else ->
                            Spacer(
                                Modifier.fillMaxWidth(.8f)
                                    .height(maxOf(2f, 96f * value / max).dp)
                                    .background(
                                        MaterialTheme.colorScheme.primary,
                                        RoundedCornerShape(6.dp, 6.dp)
                                    )
                            )
                    }
                }
                Text(d.date.dayOfWeek.name.take(1))
            }
        }
    }
}

@Composable
fun ComparisonPanel(
    days: List<Day>,
    metric: Metric,
    result: Comparison = comparePeriods(days.take(28), days.takeLast(7))
) {
    Panel {
        Title("Daily medians")
        val intervals = listOf(result.recent to days.takeLast(7), result.earlier to days.take(28))
        intervals.forEachIndexed { index, (stats, rows) ->
            if (index == 1) HorizontalDivider()
            Info(
                "${rows.first().date.format(shortDate)} to " +
                    "${rows.last().date.pretty()} · ${stats.days} of ${stats.requested} days"
            )
            Text(
                stats.median?.measure(metric) ?: "Unavailable",
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp
            )
        }
        val delta = result.difference
        Info(
            when {
                !result.compatible -> "Comparison withheld. Source or rule changed."

                delta == null -> "Comparison withheld. Too few comparable days."

                else -> {
                    val change = result.percent?.let { " (${it.number()}%)" } ?: ""
                    "Change · ${delta.number()} ${metric.unit}$change"
                }
            }
        )
        Info("Requires 5 of 7 and 20 of 28 comparable days. Gaps are excluded.")
    }
}

@Composable
fun DailyValue(day: Day, zone: ZoneId) {
    Info(day.date.pretty() + " · " + day.formatted())
    if (day.total != null || day.heart.isNotEmpty()) day.reason?.let { Info(it.label()) }
    if (day.sessions > 0) Info("Sessions · ${day.sessions}")
    if (day.sources.isNotEmpty()) {
        Info("Source · " + day.sources.joinToString { it.substringBefore('|') })
    }
    day.heart.forEach { h ->
        Info(
            "${h.group.writer} · ${h.group.method.name.lowercase()} · ${h.group.context.name.lowercase()} context"
        )
        Info(
            "Median ${h.median.number()} bpm · Range ${h.low} to ${h.high} bpm · " +
                h.count.countLabel("sample")
        )
        Info("${h.first.pretty(zone)} to ${h.last.pretty(zone)} · Wear time unknown")
    }
    if (day.detailExpired) Info("Some supporting detail has expired.")
}

@Composable
fun ImportDetails(s: PhoneState) {
    val history = requireNotNull(s.history)
    val checkpoint = history.imports[s.metric]
    Panel {
        Title("Import status")
        Info(
            if (EXAMPLE) {
                "Fixed example · No device import"
            } else {
                when {
                    s.metric !in history.profile.imports ->
                        "Import off. Saved history is still available."

                    !s.access.available -> "Health Connect unavailable."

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
            Info("Last attempt · " + (checkpoint.attempted?.pretty(s.zone) ?: "None"))
            Info("Last success · " + (checkpoint.completed?.pretty(s.zone) ?: "None"))
            Info(
                "Latest observed end · " + (checkpoint.latest?.pretty(s.zone) ?: "No observations")
            )
            checkpoint.repairBefore?.let {
                Info("History before ${it.pretty()} needs verification.")
            }
        }
    }
}

@Composable
fun HistoryScreen(s: PhoneState, model: VisitModel) {
    val history = requireNotNull(s.history)
    var size by remember { mutableIntStateOf(7) }
    var index by remember(s.metric, size) { mutableIntStateOf(0) }
    var includeToday by remember { mutableStateOf(false) }
    val end = if (includeToday) s.today else s.today.minusDays(1)
    val start =
        when (size) {
            180 -> end.plusDays(1).minusMonths(6)
            365 -> maxOf(end.plusDays(1).minusMonths(12), s.today.minusYears(1).plusDays(1))
            else -> end.minusDays(size - 1L)
        }
    val values = history.series(s.metric, Period(start, end)).reversed()
    Title("History", true)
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
    Panel {
        Title(s.metric.title)
        Info("${start.pretty()} to ${end.pretty()} · ${s.zone.id}")
        SourceLabel(s.metric)
        values.drop(index).take(14).forEach { day ->
            HorizontalDivider()
            DailyValue(day, s.zone)
        }
        if (index > 0) Secondary("Newer dates") { index -= 14 }
        if (index + 14 < values.size) Secondary("Older dates") { index += 14 }
    }
    ImportDetails(s)
}
