package dev.safekin.phone

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.LocalPalette
import dev.safekin.designsystem.R as DesignR
import dev.safekin.designsystem.Title
import dev.safekin.domain.Day
import dev.safekin.domain.Issue
import dev.safekin.domain.Metric
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.US)
internal val fullDate = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
internal val localTime = DateTimeFormatter.ofPattern("MMM d, uuuu, h:mm a", Locale.US)

private val exactTime = DateTimeFormatter.ofPattern("MMM d, uuuu, h:mm:ss a", Locale.US)

internal fun Instant.exact(zone: ZoneId) = atZone(zone).format(exactTime)

internal fun Instant.pretty(zone: ZoneId) = atZone(zone).format(localTime)

internal fun LocalDate.pretty() = format(fullDate)

internal fun Int.countLabel(one: String, many: String = "${one}s") =
    "$this " + if (this == 1) one else many

internal fun Double.number(): String =
    NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 1 }.format(this)

internal fun Double.signed(write: (Double) -> String) = when {
    this > 0 -> "+"
    this < 0 -> "-"
    else -> ""
} + write(abs(this))

internal fun Double.measure(metric: Metric) = when (metric) {
    Metric.STEPS -> number() + " steps"

    Metric.HEART -> number() + " bpm"

    Metric.SLEEP -> {
        val seconds = toLong()
        "${seconds / 3600}h ${(seconds % 3600) / 60}m" +
            if (this % 60 != 0.0) " ${(this % 60).number()}s" else ""
    }

    else -> number() + " " + metric.unit
}

internal fun Day.formatted() = when {
    readings.isNotEmpty() -> readings.sumOf { it.count }.countLabel("reading")

    metric == Metric.HEART && heart.isNotEmpty() ->
        heart.sumOf { it.count }.toString() + " samples"

    total != null -> requireNotNull(total).toDouble().measure(metric)

    else -> reason?.label() ?: "No record"
}

internal fun Issue.label() = when (this) {
    Issue.MISSING -> "No record"
    Issue.OVERLAP -> "Conflicting intervals"
    Issue.MULTIPLE_WRITERS -> "Choose a sleep source"
    Issue.INCOMPLETE -> "Incomplete"
    Issue.UNVERIFIED -> "Source unverified"
    Issue.RETENTION -> "Detail expired"
    Issue.PENDING -> "Awaiting refresh"
    Issue.PROVISIONAL -> "Day in progress"
    Issue.INVALID -> "Invalid interval"
}

/** A choice shown as its label over its current value. The two lines stay one announcement. */
@Composable
fun <T> Option(
    label: String,
    items: List<T>,
    selected: T,
    name: (T) -> String,
    onChoose: (T) -> Unit
) {
    val soft = LocalPalette.current.soft
    val text =
        buildAnnotatedString {
            withStyle(SpanStyle(color = soft, fontSize = 15.sp)) { append(label + "\n") }
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name(selected)) }
        }
    Dropdown(text, items, selected, name, onChoose)
}

@Composable
internal fun <T> Dropdown(
    text: AnnotatedString,
    items: List<T>,
    selected: T,
    name: (T) -> String,
    onChoose: (T) -> Unit
) {
    val palette = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            modifier =
                Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics {
                    role = Role.DropdownList
                },
            shape = MaterialTheme.shapes.small,
            color = palette.page,
            contentColor = palette.ink,
            border = BorderStroke(2.dp, palette.edge)
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text, Modifier.weight(1f), fontSize = 17.sp, lineHeight = 24.sp)
                Icon(painterResource(DesignR.drawable.safekin_chevron), null)
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = palette.page,
            border = BorderStroke(1.dp, palette.edge)
        ) {
            items.forEach { item ->
                val current = item == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            name(item),
                            color = if (current) palette.onMark else palette.ink,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 17.sp,
                            lineHeight = 24.sp
                        )
                    },
                    onClick = {
                        open = false
                        onChoose(item)
                    },
                    modifier =
                        Modifier.background(if (current) palette.mark else Color.Transparent)
                            .semantics { this.selected = current }
                )
            }
        }
    }
}

/** A measurement at reading distance. The unit stays beside it in smaller type. */
@Composable
fun Figure(value: String, large: Boolean = true) {
    val cut = value.indexOf(' ').takeIf { it > 0 && value[it - 1].isDigit() } ?: value.length
    val size = if (large) 46 else 27
    Text(
        buildAnnotatedString {
            append(value.take(cut))
            withStyle(SpanStyle(fontSize = 19.sp, letterSpacing = 0.em)) {
                append(value.drop(cut))
            }
        },
        fontWeight = FontWeight.Bold,
        fontSize = size.sp,
        lineHeight = (size + 6).sp,
        letterSpacing = (-0.02).em
    )
}

/** How a fact reads: a recorded value, a day without one, or supporting detail. */
enum class Weight { VALUE, GAP, DETAIL }

/** A label and its value on one line, or on two when the text needs the room. */
@Composable
fun Fact(label: String, value: String, weight: Weight = Weight.DETAIL) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        val space = Modifier.padding(end = 14.dp)
        if (weight == Weight.DETAIL) Detail(label, space) else Info(label, space)
        Text(
            value,
            color =
                if (weight == Weight.GAP) LocalPalette.current.soft else LocalPalette.current.ink,
            fontWeight = if (weight == Weight.VALUE) FontWeight.Bold else FontWeight.Normal,
            fontSize = 17.sp,
            lineHeight = 25.sp
        )
    }
}

@Composable
fun Confirm(
    title: String,
    message: String,
    action: String,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    onAccept: () -> Unit
) {
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            CompositionLocalProvider(LocalContentColor provides palette.ink) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Title(title)
                    Info(message)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onAccept,
                modifier = Modifier.heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.small,
                colors =
                    if (danger) {
                        ButtonDefaults.buttonColors(palette.alert, palette.onAlert)
                    } else {
                        ButtonDefaults.buttonColors()
                    }
            ) {
                DialogLabel(action)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.small
            ) {
                DialogLabel("Cancel")
            }
        }
    )
}

@Composable
private fun DialogLabel(text: String) =
    Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 23.sp)

/** The label sits above the box, where it can wrap at any text size. */
@Composable
fun Field(
    label: String,
    text: String,
    singleLine: Boolean = true,
    keyboard: KeyboardType = KeyboardType.Text,
    change: (String) -> Unit
) {
    val palette = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // The box announces its label, so reading it here too would repeat it.
        Text(
            label,
            Modifier.clearAndSetSemantics {},
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            lineHeight = 22.sp
        )
        OutlinedTextField(
            value = text,
            onValueChange = change,
            modifier =
                Modifier.fillMaxWidth().semantics { this.text = AnnotatedString(label) },
            textStyle = LocalTextStyle.current.copy(fontSize = 18.sp, lineHeight = 25.sp),
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            shape = MaterialTheme.shapes.small,
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.page,
                    unfocusedContainerColor = palette.page
                )
        )
    }
}
