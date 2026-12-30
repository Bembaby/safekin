package dev.safekin.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.OptionSwitch
import dev.safekin.designsystem.Panel
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Section
import dev.safekin.designsystem.Title
import dev.safekin.domain.Day
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.Metric
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Selection
import dev.safekin.domain.Shape
import dev.safekin.domain.Template
import dev.safekin.domain.Visit
import java.time.LocalDate
import java.util.UUID

private enum class Range(val title: String) {
    STANDARD("35 days and today"),
    WEEK("7 days"),
    FORTNIGHT("14 days"),
    MONTH("30 days"),
    QUARTER("90 days"),
    HALF("6 months"),
    YEAR("12 months"),
    PREVIOUS("Since previous appointment"),
    CUSTOM("Custom dates")
}

private fun rangeFor(
    range: Range,
    s: PhoneState,
    first: String,
    last: String,
    prior: String
): Period? = runCatching {
    val end = s.today.minusDays(1)
    when (range) {
        Range.STANDARD -> Period(s.today.minusDays(35), s.today)

        Range.WEEK -> Period.closed(s.today, 7)

        Range.FORTNIGHT -> Period.closed(s.today, 14)

        Range.MONTH -> Period.closed(s.today, 30)

        Range.QUARTER -> Period.closed(s.today, 90)

        Range.HALF -> Period(s.today.minusMonths(6), end)

        Range.YEAR -> Period(s.today.minusYears(1), end)

        Range.PREVIOUS -> Period(LocalDate.parse(prior), end)

        Range.CUSTOM ->
            Period(LocalDate.parse(first), LocalDate.parse(last)).also {
                require(it.last <= s.today)
            }
    }
}
    .getOrNull()

@Composable
fun ReportsScreen(s: PhoneState, model: VisitModel) {
    val history = requireNotNull(s.history)
    val saved = s.visit?.selection
    var template by remember { mutableStateOf(saved?.template ?: Template.GENERAL) }
    var selected by remember { mutableStateOf(saved?.metrics ?: template.metrics) }
    var includeCuff by remember { mutableStateOf(saved?.includeCuff ?: template.cuff) }
    var noteIds by remember { mutableStateOf(saved?.noteIds ?: emptySet<UUID>()) }
    var question by remember { mutableStateOf(saved?.question.orEmpty()) }
    var identifier by remember { mutableStateOf(saved?.name.orEmpty()) }
    var age by remember { mutableStateOf(saved?.age?.toString().orEmpty()) }
    var showId by remember { mutableStateOf(identifier.isNotEmpty() || age.isNotEmpty()) }
    var details by remember { mutableStateOf(saved?.detail ?: false) }
    var stageSummary by remember { mutableStateOf(saved?.stageSummary ?: false) }
    var compare by remember { mutableStateOf(saved?.compare ?: true) }
    var range by remember { mutableStateOf(if (saved == null) Range.STANDARD else Range.CUSTOM) }
    var first by remember {
        mutableStateOf((saved?.period?.first ?: s.today.minusDays(35)).toString())
    }
    var last by remember { mutableStateOf((saved?.period?.last ?: s.today).toString()) }
    var prior by remember { mutableStateOf(history.profile.appointment?.toString().orEmpty()) }
    var advanced by remember { mutableStateOf(false) }
    val period = rangeFor(range, s, first, last, prior)
    val canCompare =
        period != null && period.first <= minOf(period.last, s.today.minusDays(1)).minusDays(34)
    val valid = !showId || age.isBlank() || (age.toIntOrNull() ?: 0) in 18..130
    val selection =
        if (period == null || !valid) {
            null
        } else {
            runCatching {
                Selection(
                    period,
                    template,
                    selected,
                    includeCuff,
                    noteIds,
                    question,
                    if (showId) identifier else "",
                    if (showId) age.toIntOrNull() else null,
                    canCompare && compare,
                    details,
                    stageSummary && Metric.SLEEP in selected
                )
            }
                .getOrNull()
        }
    Title("Visit report", true)
    if (s.visit != null && s.visit.selection == selection) {
        val visit = s.visit
        Action("Enter Visit Mode", !s.busy) { model.preview(visit.selection, show = true) }
        Secondary("Edit selection") { model.clearPreview() }
        Secondary("Save preview on phone", !s.busy) { model.preview(visit.selection, save = true) }
        Secondary("Preview PDF or CSV", !s.busy) { model.exporting(true) }
        VisitContent(visit)
        return
    }
    Panel {
        Title("Choose what to show")
        Option("Template", Template.entries, template, Template::title) {
            template = it
            selected = it.metrics
            includeCuff = it.cuff
            stageSummary = it == Template.SLEEP
            noteIds = emptySet()
        }
        Option("Dates", Range.entries, range, Range::title) {
            range = it
            noteIds = emptySet()
        }
        if (range == Range.CUSTOM) {
            Field("Start (YYYY-MM-DD)", first) {
                first = it.take(10)
                noteIds = emptySet()
            }
            Field("End (YYYY-MM-DD)", last) {
                last = it.take(10)
                noteIds = emptySet()
            }
        }
        if (range == Range.PREVIOUS) {
            Field("Last visit (YYYY-MM-DD)", prior) {
                prior = it.take(10)
                noteIds = emptySet()
            }
            Info("This report uses the date shown here. Remember it only if you want to reuse it.")
            val parsed = runCatching { LocalDate.parse(prior) }.getOrNull()
            Secondary("Remember appointment", parsed != null && parsed < s.today && !s.busy) {
                model.appointment(parsed)
            }
            Secondary("Forget appointment", !s.busy) {
                prior = ""
                noteIds = emptySet()
                model.appointment(null)
            }
        }
        if (period == null) {
            Info("Choose valid dates. Use at most 366 days and no future days.")
        } else {
            Info("${period.first.pretty()} to ${period.last.pretty()}")
            Detail("Dates use ${s.zone.id}.")
            if (period.last == s.today) Info("Today is still in progress.")
        }
        if (Metric.SLEEP in selected) {
            OptionSwitch("Include estimated sleep stages", stageSummary) { stageSummary = it }
            if (stageSummary) {
                Detail(
                    "Shows stage totals and gaps by end date. Individual intervals require retained detail."
                )
            }
        }
        if (canCompare && selected.any { it.comparable }) {
            OptionSwitch("Compare 7 closed days with the previous 28", compare) { compare = it }
        } else if (selected.any { it.comparable }) {
            Info("The full comparison requires 35 closed days in your selection.")
        }
        Secondary(if (advanced) "Hide options" else "Choose sections and context") {
            advanced = !advanced
        }
    }
    if (advanced) {
        Panel {
            Title("Measurements")
            s.visibleMetrics().forEach { m ->
                OptionSwitch(m.title, m in selected) {
                    selected = if (it) selected + m else selected - m
                    if (!it && m == Metric.SLEEP) stageSummary = false
                }
            }
            OptionSwitch("Manual cuff readings", includeCuff) { includeCuff = it }
            OptionSwitch("Include retained detail", details) { details = it }
            if (details) {
                Info(
                    "Sleep is assigned by end date and can start earlier. Other detail includes only whole intervals and samples inside the dates."
                )
            }
        }
        Panel {
            Title("Optional context")
            Field("Question for the visit", question, false) { question = it.take(280) }
            OptionSwitch("Include identifying details", showId) { showId = it }
            if (showId) {
                Field("Name", identifier) { identifier = it.take(80) }
                Field("Age in years", age, keyboard = KeyboardType.Number) { age = it.take(3) }
                if (!valid) Info("Use an adult age or leave the field blank.")
            }
            if (period != null) {
                Title("Journal notes")
                Info("Choose each note to include. Changing the dates clears this choice.")
                var page by remember(period) { mutableIntStateOf(0) }
                val query = JournalQuery(period, entryPage = page, notesOnly = true)
                journalPage(model, query, history.profile.revision)?.let { loaded ->
                    if (loaded.entries.isEmpty()) {
                        Info("No notes for these dates.")
                    } else {
                        Info(
                            "${loaded.entryCount.countLabel("note")} · Page ${loaded.entryPage + 1}"
                        )
                    }
                    for (note in loaded.entries.filterIsInstance<Note>()) {
                        OptionSwitch(
                            "${note.event.pretty(s.zone)} · ${note.text}",
                            note.id in noteIds
                        ) {
                            noteIds = if (it) noteIds + note.id else noteIds - note.id
                        }
                    }
                    if (loaded.entryPage > 0) {
                        Secondary("Newer notes") { page = loaded.entryPage - 1 }
                    }
                    if ((loaded.entryPage + 1) * JournalQuery.ENTRIES < loaded.entryCount) {
                        Secondary("Older notes") { page = loaded.entryPage + 1 }
                    }
                }
                if (noteIds.isNotEmpty()) Secondary("Clear selected notes") { noteIds = emptySet() }
            }
        }
    }
    val enabled = selection != null && !s.busy
    Info(
        (selected.map { it.title } + if (includeCuff) listOf("Cuff") else emptyList())
            .joinToString(", ")
            .ifBlank { "No measurements" }
    )
    if (stageSummary && Metric.SLEEP in selected) Info("Estimated stages included")
    Info(
        "${noteIds.size.countLabel("journal entry", "journal entries")} · " +
            if (showId) "Identifiers enabled" else "No identifiers"
    )
    Action("Review selection", enabled) { model.preview(requireNotNull(selection)) }
    Secondary("Save preview on phone", enabled) {
        model.preview(requireNotNull(selection), save = true)
    }
    Detail(
        "SafeKin remembers your selection inside the encrypted store. Any change to the records clears it."
    )
}

@Composable
fun VisitContent(visit: Visit) {
    val sel = visit.selection
    val period = sel.period
    Section(sel.template.title) {
        if (visit.synthetic) Info("Synthetic example")
        if (sel.name.isNotBlank()) Info(sel.name)
        sel.age?.let { Info("Age $it") }
        if (sel.question.isNotBlank()) Info(sel.question)
        Info("${period.first.pretty()} to ${period.last.pretty()}")
        Detail("Dates use ${visit.zone.id}.")
        Detail("Prepared ${visit.prepared.pretty(visit.zone)}, calculation v${Day.CALCULATION}")
        Detail(
            "For discussion. Gaps and late records can change these results. No diagnosis or alerts."
        )
    }
    sel.metrics.sorted().forEach { metric ->
        val days = visit.days.filter { it.metric == metric }
        Section(metric.title) {
            SourceLabel(metric)
            if (metric == Metric.SLEEP && sel.stageSummary) {
                val count = days.count { it.sleepDetail?.hasSpecificStages == true }
                Info("Stage estimates on $count of ${days.size.countLabel("date")}.")
                Detail(
                    "Counts dates with light, deep or REM sleep. These estimates cannot diagnose sleep apnea."
                )
            }
            val check = visit.imports[metric]
            Fact("Last successful import", check?.completed?.pretty(visit.zone) ?: "None")
            Fact(
                "Latest source end",
                check?.latestInRange?.pretty(visit.zone) ?: "Not shown for these dates"
            )
            if (check?.status != RefreshStatus.COMPLETE) Info("No current verified refresh.")
        }
        val end = minOf(period.last, visit.today.minusDays(1))
        visit.comparisons[metric]?.let { result ->
            ComparisonPanel(days.filter { it.date <= end }.takeLast(35), metric, result)
        }
        val recorded = days.count { it.recorded }
        Info(
            "$recorded of ${days.size.countLabel("date")} with observations. " +
                "A recorded day may be incomplete."
        )
        DailyPages(days, visit.zone)
    }
    if (sel.includeCuff) {
        Section("Cuff readings") {
            if (visit.cuffs.isEmpty()) Info("No entries for the selected dates.")
            visit.cuffs.forEach {
                Fact(it.at.pretty(visit.zone), it.display(), Weight.VALUE)
            }
        }
    }
    if (visit.notes.isNotEmpty()) {
        Section("Selected journal entries") {
            visit.notes
                .sortedBy { it.event }
                .forEach {
                    Info("${it.event.pretty(visit.zone)}: ${it.text}")
                    Detail("Entered ${it.entered.pretty(visit.zone)}")
                }
        }
    }
    if (sel.detail) {
        Section("Retained observations") {
            if (
                visit.observations.any {
                    it.metric == Metric.SLEEP && it.start < period.start(visit.zone)
                }
            ) {
                Info(
                    "A sleep session starts before your first date. Its full duration is included."
                )
            }
            if (Metric.STEPS in sel.metrics) {
                Info(
                    "Detail excludes intervals crossing the date range. Daily totals are unchanged."
                )
            }
            if (visit.observations.isEmpty()) Info("No retained detail for this selection.")
            var page by remember(visit.revision, sel) { mutableIntStateOf(0) }
            for (item in visit.observations.drop(page * 10).take(10)) {
                HorizontalDivider()
                Info("${item.metric.title}, ${item.source.writer}")
                if (item.metric.comparable || item.metric.shape == Shape.INTERVAL) {
                    Info("${item.start.pretty(visit.zone)} to ${item.end.pretty(visit.zone)}")
                    Info(
                        "Original offsets: ${item.startOffset ?: "unknown"} to ${item.endOffset ?: "unknown"}"
                    )
                }
                item.steps?.let { Info("$it interval steps. Do not sum these rows.") }
                if (item.metric == Metric.SLEEP && sel.stageSummary) {
                    val summary = requireNotNull(item.stageSummary)
                    SleepBreakdown(summary, item.stagesExpired, null)
                    if (summary.issue == null && item.stages.isNotEmpty()) {
                        var offset by remember(item.id) { mutableIntStateOf(0) }
                        val stages = remember(item) { item.stages.sortedBy { it.start } }
                        stages.drop(offset).take(10).forEach { stage ->
                            Fact(
                                stage.type.label,
                                "${stage.start.pretty(
                                    visit.zone
                                )} to ${stage.end.pretty(visit.zone)}"
                            )
                        }
                        if (offset > 0) Secondary("Previous stages") { offset -= 10 }
                        if (offset + 10 < stages.size) Secondary("More stages") { offset += 10 }
                    }
                }
                if (item.samples.isNotEmpty()) {
                    var offset by remember(item.metric, item.id) { mutableIntStateOf(0) }
                    val samples = remember(item) { item.samples.sortedBy { it.at } }
                    Detail(
                        listOfNotNull(
                            item.source.device,
                            item.source.method.name.lowercase()
                        ).joinToString(" · ")
                    )
                    samples.drop(offset).take(25).forEach {
                        Fact(
                            it.at.exact(visit.zone),
                            sampleValue(item.metric, it.value, it.diastolic)
                        )
                        val context = sampleContext(it.qualifier, it.baselineC)
                        if (context.isNotEmpty()) Detail(context)
                    }
                    if (offset > 0) Secondary("Previous readings") { offset -= 25 }
                    if (offset + 25 < samples.size) Secondary("More readings") { offset += 25 }
                }
                if (item.pulses.isNotEmpty()) {
                    var start by remember(item.id) { mutableIntStateOf(0) }
                    item.pulses.drop(start).take(25).forEach {
                        Fact(it.at.pretty(visit.zone), "${it.bpm} bpm")
                    }
                    if (start > 0) Secondary("Previous samples") { start -= 25 }
                    if (start + 25 < item.pulses.size) Secondary("More samples") { start += 25 }
                }
            }
            if (page > 0) Secondary("Previous intervals") { page-- }
            if ((page + 1) * 10 < visit.observations.size) Secondary("Next intervals") { page++ }
        }
    }
}

@Composable
private fun DailyPages(days: List<Day>, zone: java.time.ZoneId) {
    var page by remember { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DailyValues(days.asReversed().drop(page * 7).take(7), zone)
        if (page > 0) Secondary("Newer dates") { page-- }
        if ((page + 1) * 7 < days.size) Secondary("Older dates") { page++ }
    }
}
