package dev.safekin.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.LocalPalette
import dev.safekin.domain.Day
import dev.safekin.domain.Metric
import dev.safekin.domain.SampleStats
import dev.safekin.domain.Shape
import dev.safekin.domain.SleepDetail
import dev.safekin.domain.SleepPhase
import java.text.NumberFormat
import java.time.ZoneId
import java.util.Locale

@Composable
internal fun SleepBreakdown(
    detail: SleepDetail?,
    expired: Boolean,
    total: Long?,
    modifier: Modifier = Modifier,
    showBars: Boolean = false
) {
    when {
        expired -> Detail("Stage detail has expired.", modifier)

        detail == null -> Detail("No comparable stage breakdown for these sessions.", modifier)

        detail.issue != null -> Detail("Stage times conflict. Stage totals withheld.", modifier)

        !detail.hasStages -> Detail("No stage estimates recorded.", modifier)

        !showBars -> Detail(
            detail.durations.joinToString(" · ") { (name, seconds) ->
                "$name ${seconds.toDouble().measure(Metric.SLEEP)}"
            },
            modifier
        )

        else -> {
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((name, seconds) in detail.durations) {
                    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                        Fact(name, seconds.toDouble().measure(Metric.SLEEP), Weight.VALUE)
                        if (total != null && total > 0) {
                            DurationBar(seconds, total, name == SleepPhase.UNKNOWN.label)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DurationBar(seconds: Long, scale: Long, unknown: Boolean) {
    if (scale <= 0) return
    val palette = LocalPalette.current
    val ink = if (unknown) palette.edge else palette.pen
    Box(Modifier.fillMaxWidth().height(7.dp).background(palette.tray)) {
        Spacer(
            Modifier.fillMaxWidth((seconds.toFloat() / scale).coerceIn(0f, 1f))
                .height(7.dp).background(ink)
        )
    }
}

@Composable
internal fun StageHistory(days: List<Day>, index: Int, phase: SleepPhase) {
    fun duration(day: Day): Long? {
        val detail = day.sleepDetail ?: return null
        if (day.detailExpired || detail.issue != null) return null
        return if (phase == SleepPhase.UNKNOWN) detail.unclassified else detail.seconds[phase]
    }
    val scale = days.maxOf { duration(it) ?: 0L }
    val count = days.count { duration(it) != null }
    Info("${phase.label} time on $count of ${days.size} dates.")
    if (scale > 0) {
        Detail(
            "Longest in this range is ${scale.toDouble().measure(Metric.SLEEP)}. " +
                "Missing times have no bar."
        )
    }
    for (day in days.drop(index).take(14)) {
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            val seconds = duration(day)
            if (seconds == null) {
                val why = when {
                    day.detailExpired -> "Stage detail expired"
                    day.sleepDetail?.issue != null -> "Stage times conflict"
                    day.sleepDetail == null -> day.reason?.label() ?: "Unavailable"
                    else -> "Stage not reported"
                }
                Fact(day.date.pretty(), why, Weight.GAP)
            } else {
                Fact(day.date.pretty(), seconds.toDouble().measure(Metric.SLEEP), Weight.VALUE)
                DurationBar(seconds, scale, phase == SleepPhase.UNKNOWN)
                day.reason?.let { Detail(it.label()) }
                Detail(
                    day.sessions.countLabel("session") + " · " +
                        day.sources.joinToString { it.substringBefore('|') }
                )
            }
        }
    }
}

internal fun Double.readingText(): String =
    NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 3 }.format(this)

internal fun sampleValue(metric: Metric, value: Double, diastolic: Double?): String {
    val pair = diastolic?.let { "/${it.readingText()}" }.orEmpty()
    return "${value.readingText()}$pair ${metric.unit}"
}

internal fun sampleContext(qualifier: String?, baseline: Double?): String = listOfNotNull(
    qualifier?.lowercase()?.replace('_', ' '),
    baseline?.let { "baseline ${it.readingText()} °C" }
).joinToString(", ")

@Composable
internal fun SampleSummary(
    metric: Metric,
    group: SampleStats,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    headline: Boolean = false
) {
    val origin = group.source.origin
    val context = sampleContext(group.source.qualifier, group.source.baselineC)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val label = if (metric.shape == Shape.INTERVAL) "Last interval" else "Latest reading"
        val value = sampleValue(metric, group.latest, group.diastolic)
        if (headline) {
            Info(listOfNotNull(label, group.last?.pretty(zone)).joinToString(" · "))
            Figure(value, large = group.diastolic == null)
        } else {
            Fact(label, value, Weight.VALUE)
            group.last?.let { Detail(it.pretty(zone)) }
        }
        group.first?.takeIf { it != group.last }?.let {
            Detail("First reading ${it.pretty(zone)}")
        }
        if (group.count > 1 && group.median != null) {
            val low = requireNotNull(group.low).readingText()
            val high = requireNotNull(group.high).readingText()
            Info(
                "Median ${requireNotNull(group.median).readingText()} ${metric.unit}, " +
                    "range $low to $high ${metric.unit}"
            )
        }
        Detail(
            listOfNotNull(
                origin.writer,
                origin.device,
                origin.method.name.lowercase(),
                context.takeIf { it.isNotEmpty() },
                group.count.countLabel("record")
            ).joinToString(" · ")
        )
    }
}
