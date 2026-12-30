package dev.safekin.reports

import dev.safekin.domain.Context
import dev.safekin.domain.Coverage
import dev.safekin.domain.Day
import dev.safekin.domain.Issue
import dev.safekin.domain.Metric
import dev.safekin.domain.OriginGroup
import dev.safekin.domain.Recording
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.SampleSource
import dev.safekin.domain.SampleStats
import dev.safekin.domain.Shape
import dev.safekin.domain.SleepDetail
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Visit
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortTime = DateTimeFormatter.ofPattern("MMM d, uuuu HH:mm", Locale.US)
private val dateOnly = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
private val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private fun Number.amount(): String {
    val number = toDouble()
    return if (number % 1 == 0.0) {
        String.format(Locale.US, "%,.0f", number)
    } else {
        String.format(Locale.US, "%,.1f", number)
    }
}

private fun Metric.reportValue(number: Number): String {
    if (this != Metric.SLEEP) return number.amount()
    val total = number.toDouble()
    val remainder = total % 60
    return buildString {
        append("${total.toLong() / 3600}h ${total.toLong() % 3600 / 60}m")
        if (remainder != 0.0) append(" ${remainder.amount()}s")
    }
}

private fun Issue?.display() = when (this) {
    null -> "Recorded"
    Issue.OVERLAP -> "Overlap"
    Issue.INCOMPLETE -> "Incomplete"
    Issue.INVALID -> "Invalid"
    Issue.PENDING -> "Pending"
    Issue.PROVISIONAL -> "Partial day"
    Issue.UNVERIFIED -> "Unverified"
    Issue.RETENTION -> "Expired"
    Issue.MULTIPLE_WRITERS -> "Multiple sources"
    Issue.MISSING -> "No record"
}

private fun Visit.time(value: Instant?) = value?.atZone(zone)?.format(shortTime) ?: "none"

private fun Metric.policy() = when (this) {
    Metric.STEPS -> "Combined total. Phone steps may be included."
    Metric.SLEEP -> "Session time by end date, including any awake time."
    Metric.HEART -> "Timed samples. Gaps do not establish wear time."
    else -> description
}

private fun Double.measurement() = java.text.NumberFormat.getNumberInstance(Locale.US)
    .apply { maximumFractionDigits = 3 }.format(this)

private fun SampleStats.lastValue() = latest.measurement() +
    diastolic?.let { "/${it.measurement()}" }.orEmpty()

private fun SampleStats.rangeText(): String {
    val first = low ?: return "n/a"
    val last = high ?: return "n/a"
    if (count == 1) return "n/a"
    return if (first == last) {
        first.measurement()
    } else {
        "${first.measurement()} to ${last.measurement()}"
    }
}

private fun Long?.elapsedTime(): String {
    val seconds = this ?: return "n/a"
    return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

private fun SleepDetail.stageLine(): String = when {
    issue != null -> "Stage times conflict. Totals withheld."

    !hasStages -> "No stage estimates recorded."

    else -> durations.joinToString("   /   ") { (name, seconds) ->
        "$name ${Metric.SLEEP.reportValue(seconds)}"
    }
}

private fun VisitLayout.metric(visit: Visit, metric: Metric) {
    val days = visit.days.filter { it.metric == metric }
    val check = visit.imports[metric]
    val result = visit.comparisons[metric]
    val recorded = days.count { it.recorded }
    val dates = if (days.size == 1) "1 date" else "${days.size} dates"
    val missing = days.count { it.reason == Issue.MISSING }
    val expired = days.count { it.detailExpired }
    val last = days.lastOrNull { it.recorded }
    heading(
        "${metric.title}   /   $recorded of $dates recorded",
        if (result != null) 99 else 53
    )
    if (result != null) {
        val closed = days.filter { it.date < visit.today }.takeLast(35)
        fun row(label: String, window: List<Day>, coverage: Coverage) = listOf(
            label,
            window.first().date.format(shortDate) +
                " to " +
                window.last().date.format(shortDate),
            "${coverage.days} of ${coverage.requested}",
            coverage.median?.let(metric::reportValue) ?: "Unavailable"
        )
        table(
            listOf(
                "Period",
                "Closed days",
                "Usable",
                if (metric == Metric.SLEEP) "Median duration" else "Median (${metric.unit})"
            ),
            listOf(18, 33, 18, 31),
            listOf(
                row("Recent", closed.takeLast(7), result.recent),
                row("Prior", closed.take(28), result.earlier)
            )
        )
        val delta = result.difference
        paragraph(
            when {
                !result.compatible -> "Change withheld. The source or calculation rules changed."

                delta == null ->
                    "Change withheld. At least 5 of 7 and 20 of 28 comparable days are needed."

                delta == 0.0 -> "The two daily medians are equal."

                else ->
                    "Median change   " +
                        (
                            if (metric == Metric.SLEEP) {
                                metric.reportValue(kotlin.math.abs(delta)) +
                                    if (delta < 0) " shorter" else " longer"
                            } else {
                                "${delta.amount()} ${metric.unit}"
                            }
                            ) +
                        (
                            result.percent?.let { " (${it.amount()}%)" }
                                ?: " (no percentage for a zero baseline)"
                            )
            },
            strong = true
        )
    } else if (last != null) {
        val value =
            if (last.readings.size > 1 && last.detailExpired) {
                "${last.readings.size} source groups. Reading times expired."
            } else if (last.readings.isNotEmpty()) {
                val group = last.readings.maxBy { it.last ?: Instant.MIN }
                val count = if (group.count == 1) "1 reading" else "${group.count} readings"
                val groups = if (last.readings.size > 1) " in the latest source group" else ""
                "Latest ${group.lastValue()} ${metric.unit}   /   $count$groups"
            } else if (metric == Metric.HEART) {
                val group = last.heart.first()
                "${group.low} to ${group.high} bpm, ${group.count} samples" +
                    if (last.heart.size > 1) " in the first of ${last.heart.size} groups" else ""
            } else {
                metric.reportValue(requireNotNull(last.total)) +
                    if (metric == Metric.STEPS) " steps" else ""
            }
        paragraph(
            "${last.date.format(dateOnly)}   $value  /  ${last.reason.display()}",
            strong = true
        )
    }
    if (metric == Metric.SLEEP && visit.selection.stageSummary) {
        val measured = days.count { it.sleepDetail?.hasSpecificStages == true }
        paragraph(
            "Estimated sleep stages on $measured of $dates " +
                "(light, deep or REM). No apnea assessment.",
            strong = true
        )
        if (last != null) {
            val summary = when {
                last.detailExpired -> "Stage detail expired."
                else -> last.sleepDetail?.stageLine() ?: "Stage breakdown unavailable."
            }
            paragraph("${last.date.format(dateOnly)}   $summary", small = true)
        }
    }
    val gaps = when (missing) {
        0 -> ""
        1 -> " 1 missing date."
        else -> " $missing missing dates."
    }
    val expiry = when (expired) {
        0 -> ""
        1 -> " Detail expired for 1 date."
        else -> " Detail expired for $expired dates."
    }
    paragraph("${metric.policy()}$gaps$expiry", small = true)
    paragraph(
        "Last import ${visit.time(check?.completed)}. Latest source end " +
            "${check?.latestInRange?.let { visit.time(it) } ?: "not shown for these dates"}." +
            if (check?.status == RefreshStatus.COMPLETE) "" else " Refresh unconfirmed.",
        small = true
    )
}

private fun VisitLayout.context(visit: Visit) {
    if (visit.selection.includeCuff) {
        heading("Manual cuff readings   /   mmHg", reserve = if (visit.cuffs.isEmpty()) 18 else 42)
        if (visit.cuffs.isEmpty()) {
            paragraph("No paired measurements in these dates.")
        } else {
            table(
                listOf("Measured", "Systolic", "Diastolic", "Method"),
                listOf(36, 19, 19, 26),
                visit.cuffs
                    .sortedBy { it.at }
                    .map { c ->
                        listOf(
                            visit.time(c.at),
                            c.systolic.toString(),
                            c.diastolic.toString(),
                            c.method.name.replace('_', ' ')
                        )
                    }
            )
        }
    }
    if (visit.notes.isNotEmpty()) {
        for ((index, note) in visit.notes.sortedBy { it.event }.withIndex()) {
            val time = "Event ${visit.time(note.event)}. Entered ${visit.time(note.entered)}."
            // An unusually long note can span pages. Always keep its first line with the times.
            val needed =
                paragraphHeight(time, small = true) + minOf(420, paragraphHeight(note.text))
            if (index == 0) {
                heading("Selected journal entries", reserve = needed)
            } else {
                keepTogether(needed)
            }
            paragraph(time, small = true)
            paragraph(note.text)
        }
    }
}

private fun VisitLayout.daily(visit: Visit, metric: Metric) {
    val days = visit.days.filter { it.metric == metric }
    val shortTable = metric.shape != Shape.CORE && days.sumOf { maxOf(1, it.readings.size) } <= 7
    appendixSection("${metric.title} by day", if (shortTable) 300 else 175)
    paragraph(metric.policy())
    paragraph(
        "Rule v${Day.CALCULATION}. A gap is not zero. Today is provisional. An asterisk means retained detail expired.",
        small = true
    )
    val origins = linkedMapOf<Any, Int>()
    fun ref(value: Any) = "S" + origins.getOrPut(value) { origins.size + 1 }
    if (metric.shape != Shape.CORE) {
        val statsNote = if (metric == Metric.BLOOD_PRESSURE) {
            "Each value is a recorded pair."
        } else {
            "Median and range require at least two readings."
        }
        paragraph(
            "Values in ${metric.unit}. Each group uses one source and method. $statsNote",
            small = true
        )
        val records = days.flatMap { day ->
            if (day.readings.isEmpty()) {
                listOf(
                    listOf(
                        day.date.toString(),
                        "n/a",
                        "n/a",
                        "n/a",
                        "n/a",
                        "n/a",
                        day.reason.display()
                    )
                )
            } else {
                day.readings.map { g ->
                    listOf(
                        day.date.toString(),
                        ref(g.source),
                        g.count.toString(),
                        g.lastValue(),
                        g.median?.takeIf { g.count > 1 }?.measurement() ?: "n/a",
                        g.rangeText(),
                        day.reason.display() + if (day.detailExpired) "*" else ""
                    )
                }
            }
        }
        table(
            listOf("Date", "Group", "Count", "Latest", "Median", "Range", "Status"),
            listOf(15, 9, 9, 15, 12, 21, 19),
            records,
            hasSourceKey = origins.isNotEmpty()
        )
    } else if (metric == Metric.HEART) {
        val records = days.flatMap { day ->
            if (day.heart.isEmpty()) {
                listOf(
                    listOf(day.date.toString(), "n/a", "n/a", "n/a", "n/a", day.reason.display())
                )
            } else {
                day.heart.map { h ->
                    listOf(
                        day.date.toString(),
                        ref(h.group),
                        "${h.low} to ${h.high}",
                        h.median.amount(),
                        h.count.toString(),
                        day.reason.display() + if (day.detailExpired) "*" else ""
                    )
                }
            }
        }
        table(
            listOf("Date", "Group", "Bpm range", "Median", "Samples", "Status"),
            listOf(18, 12, 20, 14, 14, 22),
            records,
            hasSourceKey = origins.isNotEmpty()
        )
    } else {
        val max = days.mapNotNull { it.total }.maxOrNull()?.coerceAtLeast(1) ?: 1L
        val sleep = metric == Metric.SLEEP
        val scale = if (sleep) max.elapsedTime() else "${max.amount()} ${metric.unit}"
        val units = if (sleep) {
            "Durations use hours, minutes and seconds."
        } else {
            "Read the numerical column for exact values."
        }
        paragraph("Bar scale   0 to $scale. $units", small = true)
        table(
            listOf(
                "Date",
                if (sleep) "Duration" else metric.unit.replaceFirstChar { it.uppercase() },
                "Source",
                "Status",
                "Usable"
            ),
            listOf(18, 36, 13, 21, 12),
            days.map { day ->
                listOf(
                    day.date.toString(),
                    if (sleep) day.total.elapsedTime() else day.total?.amount() ?: "n/a",
                    if (day.sources.isEmpty()) "n/a" else ref(day.sources),
                    day.reason.display() + if (day.detailExpired) "*" else "",
                    if (day.usable) "Yes" else "No"
                )
            },
            days.map { it.total?.toDouble()?.div(max) },
            hasSourceKey = origins.isNotEmpty()
        )
    }
    for ((source, number) in origins) {
        val text =
            when (source) {
                is OriginGroup -> "${source.writer}, ${source.method}, ${source.context}"

                is SampleSource -> listOfNotNull(
                    source.origin.writer,
                    source.origin.device,
                    source.origin.method.name,
                    source.qualifier?.replace('_', ' '),
                    source.baselineC?.let {
                        "baseline ${it.measurement()} °C"
                    }
                ).joinToString(", ")

                is Set<*> -> source.joinToString(", ") { it.toString().substringBefore('|') }

                else -> error("Unexpected origin")
            }
        paragraph("S$number   $text", small = true)
    }
    if (metric == Metric.SLEEP && visit.selection.stageSummary) {
        stageTable(days)
    }
}

private fun VisitLayout.stageTable(days: List<Day>) {
    heading("Estimated sleep stages by end date", reserve = 88)
    paragraph(
        "Durations use hours, minutes and seconds. Unclassified time includes gaps and unknown " +
            "stages. A missing stage has no reported duration.",
        small = true
    )
    table(
        listOf("Date", "Light", "Deep", "REM", "Awake", "Unclassified", "Stage status"),
        listOf(15, 11, 11, 11, 11, 15, 26),
        days.map { day ->
            val detail = day.sleepDetail.takeUnless { day.detailExpired }
            val times = detail?.seconds
            val status = when {
                day.detailExpired -> "Stage detail expired"
                detail == null -> day.reason?.display() ?: "Unavailable"
                detail.issue != null -> "Stage times conflict"
                !detail.hasStages -> "No stages recorded"
                !detail.hasSpecificStages -> "No specific stages"
                detail.unclassified != 0L -> "Partial"
                else -> "Reported"
            }
            listOf(
                day.date.toString(),
                times?.get(SleepPhase.LIGHT).elapsedTime(),
                times?.get(SleepPhase.DEEP).elapsedTime(),
                times?.get(SleepPhase.REM).elapsedTime(),
                times?.get(SleepPhase.AWAKE).elapsedTime(),
                detail?.unclassified.elapsedTime(),
                status
            )
        }
    )
    val other = listOf(SleepPhase.SLEEPING, SleepPhase.AWAKE_IN_BED, SleepPhase.OUT_OF_BED)
    val extra = days.mapNotNull { day ->
        val times = day.sleepDetail?.seconds ?: return@mapNotNull null
        if (day.detailExpired || other.none { it in times }) return@mapNotNull null
        listOf(day.date.toString()) + other.map { times[it].elapsedTime() }
    }
    if (extra.isNotEmpty()) {
        heading("Other reported states", reserve = 54)
        table(listOf("Date") + other.map { it.label }, listOf(18, 34, 24, 24), extra)
    }
}

private fun VisitLayout.observations(visit: Visit) {
    appendixSection("Retained observations")
    paragraph(
        "UTC timestamps. Sleep sessions can start before the selected dates. Only full activity intervals within the dates are shown. They may overlap. Do not add them to daily totals."
    )
    if (visit.observations.isEmpty()) paragraph("No retained detail for this selection.")
    for (r in visit.observations.sortedBy { it.start }) {
        val method =
            when (r.source.method) {
                Recording.AUTOMATIC -> "Automatic"
                Recording.ACTIVE -> "Active"
                Recording.MANUAL -> "Manual"
                Recording.UNKNOWN -> "Method unknown"
            }
        val context =
            when (r.source.context) {
                Context.GENERAL -> "General"
                Context.EXERCISE -> "Exercise"
                Context.UNKNOWN -> "Context unknown"
            }
        val source = "Source   ${r.source.writer}"
        val timing =
            if (r.metric == Metric.HEART || r.metric.shape == Shape.SERIES ||
                r.metric.shape == Shape.POINT
            ) {
                null
            } else {
                "${r.start} to ${r.end}. Original offsets ${r.startOffset ?: "unknown"} and ${r.endOffset ?: "unknown"}."
            }
        val firstValue =
            when (r.metric) {
                // Reserve the final line, without charging its trailing paragraph gap.
                Metric.STEPS -> 15

                Metric.SLEEP -> 32

                Metric.HEART -> 42

                else -> 32
            }
        val needed =
            paragraphHeight(source) +
                (timing?.let { paragraphHeight(it, small = true) } ?: 0) +
                firstValue
        heading("${r.metric.title}   /   $method   /   $context", reserve = needed)
        paragraph(source)
        timing?.let { paragraph(it, small = true) }
        r.steps?.let { paragraph("${it.amount()} interval steps") }
        if (r.metric == Metric.SLEEP && visit.selection.stageSummary) {
            val result = requireNotNull(r.stageSummary)
            if (r.stagesExpired) {
                paragraph("Stage detail expired.")
            } else if (result.issue != null) {
                paragraph("Timing conflict. Stage totals withheld.")
            } else if (!result.hasStages) {
                paragraph("No stage estimates recorded.")
            } else {
                paragraph("Unclassified seconds   ${result.unclassified}")
                r.stages
                    .sortedBy { it.start }
                    .forEach {
                        paragraph("${it.start} to ${it.end}   ${it.type.label}", small = true)
                    }
            }
        }
        if (r.samples.isNotEmpty()) {
            if (r.samples.size > 3000) throw TooLarge()
            for (sample in r.samples.sortedBy { it.at }) {
                val value =
                    sample.value.measurement() +
                        sample.diastolic?.let { "/${it.measurement()}" }.orEmpty()
                val methodNote = sample.qualifier?.replace('_', ' ').orEmpty()
                val baseline = sample.baselineC?.let {
                    " baseline ${it.measurement()} °C"
                }.orEmpty()
                paragraph(
                    "${sample.at}   $value ${r.metric.unit}   $methodNote$baseline",
                    small = true
                )
            }
        }
        if (r.pulses.isNotEmpty()) {
            if (r.pulses.size > 3000) throw TooLarge()
            table(
                listOf("Observed (UTC)", "Bpm"),
                listOf(73, 27),
                r.pulses.sortedBy { it.at }.map { listOf(it.at.toString(), it.bpm.toString()) }
            )
        }
    }
}

/**
 * Only the approved, immutable visit is available here. No permission prompts or database reads.
 */
fun pdf(visit: Visit, paper: Paper, appendix: Boolean): PreparedFile {
    val doc = TaggedDocument(paper)
    val layout = VisitLayout(doc, visit.synthetic, appendix)
    with(layout) {
        val selection = visit.selection
        val period = selection.period
        paragraph(
            "${period.first.format(dateOnly)} to " +
                "${period.last.format(dateOnly)}   /   ${visit.zone.id}",
            strong = true
        )
        paragraph(
            "${selection.template.title}. Prepared ${visit.time(visit.prepared)}. " +
                "Calculation v${Day.CALCULATION}.",
            small = true
        )
        val identity =
            listOfNotNull(
                selection.name.takeIf { it.isNotBlank() },
                selection.age?.let { "Age $it" }
            )
        if (identity.isNotEmpty()) paragraph(identity.joinToString("   /   "), strong = true)
        if (selection.question.isNotBlank()) {
            heading("Question for the visit")
            paragraph(selection.question)
        }
        paragraph(
            "No diagnosis or alerts. Records can arrive late. Gaps are unknown. Today is excluded from comparisons.",
            small = true
        )
        for (m in selection.metrics.sorted()) metric(visit, m)
        context(visit)
        if (appendix) {
            for (m in selection.metrics.sorted()) daily(visit, m)
            if (selection.detail) observations(visit)
        }
    }
    return doc.finish()
}
