package dev.safekin.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.LocalPalette
import dev.safekin.designsystem.Minor
import dev.safekin.designsystem.OptionSwitch
import dev.safekin.designsystem.Panel
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Section
import dev.safekin.designsystem.Title
import dev.safekin.domain.Category
import dev.safekin.domain.Cuff
import dev.safekin.domain.CuffMethod
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.ManualEntry
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit
import java.util.UUID

private val stamp =
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)
private val eventFormat =
    DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]").withResolverStyle(ResolverStyle.STRICT)

// The form displays seconds. Keep a watch mark's precise instant and the right occurrence
// of a repeated hour until the wearer changes the displayed time or offset.
internal class JournalTime(text: String, original: ZonedDateTime) {
    val local = runCatching { LocalDateTime.parse(text, eventFormat) }.getOrNull()
    val offsets = local?.let { original.zone.rules.getValidOffsets(it) }.orEmpty()
    private val source = original.takeIf { it.toLocalDateTime().withNano(0) == local }
    val initialOffset = source?.offset ?: offsets.firstOrNull()

    fun instant(offset: ZoneOffset?): Instant? = when {
        offset == null || offset !in offsets -> null
        source != null && offset == source.offset -> source.toInstant()
        else -> local?.toInstant(offset)
    }
}

private enum class Type(val label: String) {
    NOTE("Journal note"),
    CUFF("Blood pressure")
}

internal fun CuffMethod.label() = when (this) {
    CuffMethod.UPPER_ARM -> "Upper arm cuff"
    CuffMethod.WRIST -> "Wrist cuff"
    CuffMethod.OTHER -> "Other cuff"
}

@Composable
fun JournalScreen(s: PhoneState, model: VisitModel, go: (Destination) -> Unit) {
    val history = requireNotNull(s.history)
    val focus = LocalFocusManager.current

    // A refresh can predate the form. Freeze the event time only while editing this entry.
    fun now() = model.instant().atZone(s.zone).truncatedTo(ChronoUnit.MINUTES)
    var opened by remember { mutableStateOf(now()) }
    var type by remember { mutableStateOf(Type.NOTE) }
    var selected by remember { mutableStateOf<ManualEntry?>(null) }
    var time by remember { mutableStateOf(opened.format(stamp)) }
    var text by remember { mutableStateOf("") }
    var systolic by remember { mutableStateOf("") }
    var diastolic by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(CuffMethod.UPPER_ARM) }
    var error by remember { mutableStateOf<String?>(null) }
    var removal by remember { mutableStateOf<Pair<Category, UUID>?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var group by remember { mutableIntStateOf(0) }
    var allDates by remember { mutableStateOf(false) }
    fun clear(newType: Type, at: Instant? = null) {
        selected = null
        type = newType
        opened = at?.atZone(s.zone) ?: now()
        time = opened.format(if (at == null) stamp else eventFormat)
        systolic = ""
        diastolic = ""
        text = ""
        error = null
    }

    Title("Journal", true)
    if (EXAMPLE) Info("Use fictional entries only. Examples stay in this encrypted lab profile.")
    Panel {
        Title(if (selected == null) "Add an entry" else "Correct an entry")
        if (selected == null) Option("Type", Type.entries, type, Type::label) { clear(it) }
        if (EXAMPLE) {
            Secondary("Fill a sample ${if (type == Type.CUFF) "reading" else "note"}") {
                time = s.today.minusDays(2).atTime(LocalTime.NOON).format(stamp)
                text = "Walked after lunch"
                systolic = "122"
                diastolic = "76"
            }
        }
        Field("Event (YYYY-MM-DD HH:MM)", time) { time = it.take(19) }
        Detail("24-hour time in ${s.zone.id}. Seconds are optional.")
        val event = remember(time, opened, s.zone) {
            JournalTime(time, opened.withZoneSameInstant(s.zone))
        }
        val local = event.local
        var offset by remember(event, selected) { mutableStateOf(event.initialOffset) }
        if (event.offsets.size > 1) {
            Option("Clock offset", event.offsets, offset, { it.toString() }) { offset = it }
        }
        if (type == Type.NOTE) {
            Field("Note or symptom", text, false) { text = it.take(600) }
            Detail("${text.length} of 600 characters. Excluded from reports by default.")
        } else {
            Field("Systolic (mmHg)", systolic, keyboard = KeyboardType.Number) {
                systolic =
                    it.take(3)
            }
            Field("Diastolic (mmHg)", diastolic, keyboard = KeyboardType.Number) {
                diastolic =
                    it.take(3)
            }
            Option("Method", CuffMethod.entries, method, { it.label() }) { method = it }
        }
        error?.let {
            Text(
                it,
                color = LocalPalette.current.alert,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                lineHeight = 25.sp
            )
        }
        Action(if (selected == null) "Save entry" else "Save correction", !s.busy) {
            val at = event.instant(offset)
            val entered = model.instant()
            val high = systolic.toIntOrNull()
            val low = diastolic.toIntOrNull()
            val entryId = selected?.id ?: UUID.randomUUID()
            val category = if (type == Type.NOTE) Category.JOURNAL else Category.CUFF
            val cutoff = history.profile.retention.getValue(category).cutoff(s.today)
            error =
                when {
                    at == null || local == null ->
                        "Enter a valid local date and 24-hour time. Check any clock change."

                    at > entered ->
                        "The event is later than the displayed time. Choose an earlier time."

                    cutoff != null && local.toLocalDate() < cutoff ->
                        "The entry predates your retention window."

                    type == Type.NOTE &&
                        (text.isBlank() || text.any { it.isISOControl() && it != '\n' }) ->
                        "Enter note text without control characters."

                    type == Type.CUFF &&
                        (
                            high == null ||
                                low == null ||
                                high !in 1..999 ||
                                low !in 1..999 ||
                                systolic.any { !it.isDigit() } ||
                                diastolic.any { !it.isDigit() }
                            ) ->
                        "Enter both cuff values as positive whole numbers."

                    else -> {
                        if (type == Type.NOTE) {
                            val original = selected as? Note
                            model.note(
                                Note(
                                    at,
                                    requireNotNull(offset),
                                    original?.entered ?: entered,
                                    text,
                                    entryId
                                )
                            )
                        } else {
                            model.cuff(
                                Cuff(
                                    at,
                                    requireNotNull(offset),
                                    requireNotNull(high),
                                    requireNotNull(low),
                                    method,
                                    entryId
                                )
                            )
                        }
                        focus.clearFocus()
                        page = 0
                        if (local.toLocalDate() < s.today.minusYears(1).plusDays(1)) allDates = true
                        clear(type)
                        null
                    }
                }
        }
        if (selected != null) Secondary("Cancel correction") { clear(type) }
    }
    val first = s.today.minusYears(1).plusDays(1)
    val period = if (allDates) null else Period(first, s.today)
    OptionSwitch("Show all retained dates", allDates) {
        allDates = it
        page = 0
        group = 0
    }
    if (period != null) Info("${period.first.pretty()} to ${period.last.pretty()}")
    val journal = journalPage(model, JournalQuery(period, page, group), history.profile.revision)
    if (journal != null && journal.marks.isNotEmpty()) {
        Section("Watch moments") {
            Detail("A mark contains no explanation. Add separate journal context if you choose.")
            Info("${journal.markCount.countLabel("mark")} · Page ${journal.markPage + 1}")
            journal.marks.forEach { mark ->
                HorizontalDivider()
                var expanded by remember(mark.id) { mutableStateOf(false) }
                Text(
                    "Marked " + mark.at.exact(s.zone),
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    lineHeight = 25.sp
                )
                Detail("Original offset ${mark.offset}")
                mark.receivedAt?.let { received ->
                    Detail("Received " + received.exact(s.zone))
                    if (mark.at.isAfter(received.plusSeconds(300))) {
                        Info("Check the watch clock. The mark is later than receipt.")
                    }
                }
                Secondary(if (expanded) "Hide nearby observations" else "See nearby observations") {
                    expanded = !expanded
                }
                val day = mark.at.atZone(s.zone).toLocalDate()
                val nearby =
                    history.days.filter {
                        it.date == day && (it.total != null || it.heart.isNotEmpty())
                    }
                if (expanded && (day < first || day > s.today)) {
                    Info(
                        "Outside the overview dates. Check the watch clock or choose custom report dates for older observations."
                    )
                } else if (expanded && nearby.isEmpty()) {
                    Info("No observations for this date.")
                } else if (expanded) {
                    Info("Same date only. Timing cannot establish a cause.")
                    nearby.forEach { DailyValue(it, s.zone) }
                }
                Secondary("Write a note for this moment") {
                    clear(Type.NOTE, mark.at)
                    model.notice(
                        "Write the note at the top of this screen. It will be saved separately."
                    )
                }
                Secondary("Remove moment") { removal = Category.MARKS to mark.id }
            }
            if (journal.markPage > 0) Secondary("Newer marks") { group = journal.markPage - 1 }
            if ((journal.markPage + 1) * JournalQuery.MARKS < journal.markCount) {
                Secondary("Older marks") { group = journal.markPage + 1 }
            }
        }
    }
    if (journal != null) {
        Section(if (allDates) "Entries from all retained dates" else "Entries from the past year") {
            if (journal.entries.isEmpty()) {
                Info("No manual entries for these dates.")
            } else {
                val entries = journal.entryCount.countLabel("entry", "entries")
                Info("$entries · Page ${journal.entryPage + 1}")
            }
            journal.entries.forEach { entry ->
                val instant = entry.at
                val id = entry.id
                val note = entry as? Note
                val cuff = entry as? Cuff
                HorizontalDivider()
                Detail(instant.pretty(s.zone))
                if (cuff != null) {
                    Figure("${cuff.systolic}/${cuff.diastolic} mmHg", large = false)
                    Detail("${cuff.method.label()}, entered by hand")
                }
                if (note != null) Info(note.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Minor("Edit") {
                        clear(if (note != null) Type.NOTE else Type.CUFF, instant)
                        selected = entry
                        if (note != null) text = note.text
                        if (cuff != null) {
                            systolic = cuff.systolic.toString()
                            diastolic = cuff.diastolic.toString()
                            method = cuff.method
                        }
                        model.notice("Edit the entry at the top of this screen.")
                    }
                    Minor("Remove") {
                        removal = (if (note != null) Category.JOURNAL else Category.CUFF) to id
                    }
                }
            }
            if (journal.entryPage > 0) Secondary("Newer entries") { page = journal.entryPage - 1 }
            if ((journal.entryPage + 1) * JournalQuery.ENTRIES < journal.entryCount) {
                Secondary("Older entries") { page = journal.entryPage + 1 }
            }
        }
    }
    Action("Review for visit") { go(Destination.Reports) }
    removal?.let { item ->
        Confirm(
            "Remove entry?",
            (if (item.first == Category.MARKS) "Any journal note you wrote will remain. " else "") +
                "Remove this entry from this phone and clear the saved visit selection." +
                if (EXAMPLE) {
                    " Copies already shared or saved outside the app are unaffected."
                } else {
                    ""
                },
            "Remove",
            { removal = null },
            danger = true
        ) {
            if (
                selected?.id == item.second &&
                ((selected is Note) == (item.first == Category.JOURNAL)) &&
                item.first != Category.MARKS
            ) {
                clear(type)
            }
            model.remove(item.first, item.second)
            removal = null
        }
    }
}

internal fun Cuff.display() = "$systolic/$diastolic mmHg · ${method.label()} · Manual"
