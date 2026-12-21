package dev.safekin.phone

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.safekin.domain.Day
import dev.safekin.domain.Issue
import dev.safekin.domain.Metric
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.US)
internal val fullDate = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
internal val localTime = DateTimeFormatter.ofPattern("MMM d, uuuu · h:mm a", Locale.US)

internal fun Instant.pretty(zone: ZoneId) = atZone(zone).format(localTime)

internal fun LocalDate.pretty() = format(fullDate)

internal fun Int.countLabel(one: String, many: String = "${one}s") =
    "$this " + if (this == 1) one else many

internal fun Double.number(): String =
    NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 1 }.format(this)

internal fun Double.measure(metric: Metric) = when (metric) {
    Metric.STEPS -> number() + " steps"

    Metric.HEART -> number() + " bpm"

    Metric.SLEEP -> {
        val seconds = toLong()
        "${seconds / 3600}h ${(seconds % 3600) / 60}m" +
            if (this % 60 != 0.0) " ${(this % 60).number()}s" else ""
    }
}

internal fun Day.formatted() = when {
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

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = if (highlight) colors.primaryContainer else colors.surface,
        border = BorderStroke(1.dp, colors.outline.copy(alpha = .34f))
    ) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
            content = content
        )
    }
}

@Composable
fun Title(text: String, big: Boolean = false) {
    Text(
        text,
        fontWeight = FontWeight.Bold,
        fontSize = if (big) 30.sp else 21.sp,
        lineHeight = if (big) 37.sp else 28.sp,
        modifier = Modifier.semantics { heading() }
    )
}

@Composable fun Info(text: String) = Text(text, fontSize = 17.sp, lineHeight = 24.sp)

@Composable
fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled) {
        Text(label, fontSize = 18.sp, lineHeight = 24.sp)
    }
}

@Composable
fun Secondary(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled) {
        Text(label, fontSize = 17.sp, lineHeight = 24.sp)
    }
}

@Composable
fun OptionSwitch(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    toggle: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(
                value = selected,
                role = Role.Checkbox,
                enabled = enabled,
                onValueChange = toggle
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Checkbox(checked = selected, enabled = enabled, onCheckedChange = null)
        Info(text)
    }
}

@Composable
fun <T> Option(
    label: String,
    items: List<T>,
    selected: T,
    name: (T) -> String,
    onChoose: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Secondary("$label · ${name(selected)}  ▾") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = { Info(name(item)) },
                    onClick = {
                        open = false
                        onChoose(item)
                    }
                )
            }
        }
    }
}

@Composable
fun Confirm(
    title: String,
    message: String,
    action: String,
    onDismiss: () -> Unit,
    onAccept: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Title(title)
                Info(message)
            }
        },
        confirmButton = {
            Button(onClick = onAccept, modifier = Modifier.heightIn(min = 52.dp)) {
                Text(action, fontSize = 17.sp, lineHeight = 23.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 52.dp)) {
                Text("Cancel", fontSize = 17.sp, lineHeight = 23.sp)
            }
        }
    )
}

@Composable
fun Field(label: String, text: String, singleLine: Boolean = true, change: (String) -> Unit) {
    OutlinedTextField(
        value = text,
        onValueChange = change,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3
    )
}
