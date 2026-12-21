package dev.safekin.publisher

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.safekin.client.TrialSender
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val zone = ZoneId.of("America/New_York")
private val date = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
private val expiration = DateTimeFormatter.ofPattern("h:mm a z", Locale.US).withZone(zone)

@Composable
internal fun SenderScreen(
    model: SenderModel,
    panel: Panel,
    open: (URI) -> Unit,
    copy: (String) -> Unit
) {
    val scheme =
        if (isSystemInDarkTheme()) {
            darkColorScheme(
                primary = Color(0xFF90E9D4),
                onPrimary = Color(0xFF062824),
                background = Color(0xFF0E2226)
            )
        } else {
            lightColorScheme(
                primary = Color(0xFF075F58),
                onPrimary = Color.White,
                background = Color(0xFFF4F8F5),
                onBackground = Color(0xFF142F36),
                secondaryContainer = Color(0xFFDCEFE7)
            )
        }
    MaterialTheme(colorScheme = scheme) {
        Surface(
            Modifier.fillMaxSize(),
            color = scheme.background,
            contentColor = scheme.onBackground
        ) {
            val state = panel.view
            val scroll = rememberScrollState()
            LaunchedEffect(state?.stage(), state?.pendingStop(), state?.edit(), panel.error) {
                scroll.scrollTo(0)
            }
            Column(
                Modifier.safeDrawingPadding()
                    .verticalScroll(scroll)
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    "SafeKin  /  Test sender",
                    style = MaterialTheme.typography.titleLarge,
                    color = scheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(SenderBuild.NOTICE)
                if (panel.notice.isNotEmpty()) {
                    Text(
                        panel.notice,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (panel.error) scheme.error else scheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (panel.awaitingComputer) Action("Cancel sign-in", true, false, model::cancel)
                if (state != null) Controls(state, model, panel.busy, open, copy)
            }
        }
    }
}

@Composable
private fun Controls(
    v: TrialSender.View,
    model: SenderModel,
    busy: Boolean,
    open: (URI) -> Unit,
    copy: (String) -> Unit
) {
    var stop by remember { mutableStateOf<Boolean?>(null) }
    val enabled = !busy && !v.pendingStop()
    val stage = v.stage()
    if (v.pendingStop()) {
        Heading("Withdrawal pending")
        Text("Your caregiver may still have access until the service confirms this request.")
        if (stage == TrialSender.Stage.SIGN_IN) {
            Text(
                "Sign in with the original wearer account. Only the pending withdrawal can resume."
            )
            Action("Sign in on computer", !busy, true, model::computer)
            Action("Use emulator Chrome", !busy, false) { model.browser(open) }
        } else {
            val label =
                if (v.erasing()) "Retry stop and remove records" else "Retry caregiver withdrawal"
            Action(label, !busy, true) { stop = v.erasing() }
        }
    } else {
        when (stage) {
            TrialSender.Stage.SIGN_IN -> {
                Heading("Sign in as wearer")
                Text(
                    "Use the temporary account from Test-Accounts.cmd. Computer sign-in uses the browser on your PC."
                )
                Action("Sign in on computer", enabled, true, model::computer)
                Action("Use emulator Chrome", enabled, false) { model.browser(open) }
            }

            TrialSender.Stage.CHOOSE -> Choices(model, enabled)

            TrialSender.Stage.CONTROLS -> {
                Heading("Delivery disabled")
                Text(
                    "Sharing expired or changed. Your caregiver may still have access. You can still ask to end access or remove the records."
                )
                Action("Revoke caregiver access", !busy, false) { stop = false }
                Action("Stop and remove records", !busy, false) { stop = true }
            }

            TrialSender.Stage.RESUME -> {
                Heading("Check saved sharing")
                Text(
                    "This phone saved a previous test request. Check the current policy and caregiver before continuing. Nothing uploads automatically."
                )
                Action("Check current sharing", enabled, true, model::resumeSharing)
                Action("Revoke caregiver access", !busy, false) { stop = false }
                Action("Stop and remove records", !busy, false) { stop = true }
            }

            TrialSender.Stage.INVITED -> {
                Heading("Give the caregiver this code")
                Summary(v)
                Text(
                    "This invitation works once for 15 minutes. Paste it in Family on the caregiver’s browser."
                )
                Text(
                    v.invitation(),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyLarge
                )
                Action("Copy invitation", enabled, false) { copy(v.invitation()) }
                Action("Check for request", enabled, true, model::review)
                Action("Cancel and stop publishing", !busy, false) { stop = true }
            }

            TrialSender.Stage.COMPARE -> {
                Heading("Compare both screens")
                Summary(v)
                Text(
                    "Caregiver " + v.viewerLabel().uppercase(Locale.US),
                    fontWeight = FontWeight.SemiBold
                )
                val image =
                    remember(v.comparison()) {
                        val matrix =
                            QRCodeWriter()
                                .encode(
                                    "safekin:trial:v1:" + v.comparison(),
                                    BarcodeFormat.QR_CODE,
                                    300,
                                    300
                                )
                        Bitmap.createBitmap(
                            IntArray(300 * 300) { i ->
                                if (matrix[i % 300, i / 300]) {
                                    AndroidColor.BLACK
                                } else {
                                    AndroidColor.WHITE
                                }
                            },
                            300,
                            300,
                            Bitmap.Config.ARGB_8888
                        )
                            .asImageBitmap()
                    }
                Image(image, contentDescription = null, modifier = Modifier.size(128.dp))
                Text(v.comparison().chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace)
                var entered by remember(v.comparison()) { mutableStateOf("") }
                val focus = LocalFocusManager.current
                val code = TrialSender.code(entered)
                Text(
                    "Enter the full code from the caregiver screen. This phone approves only when it equals the code above."
                )
                OutlinedTextField(
                    value = entered,
                    onValueChange = { entered = it.take(120) },
                    label = { Text("Code on the caregiver screen") },
                    supportingText = {
                        Text("${code.length} of ${TrialSender.CODE_LENGTH} characters")
                    },
                    enabled = enabled,
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done
                        ),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    modifier = Modifier.fillMaxWidth()
                )
                var verified by remember(v.comparison()) { mutableStateOf(false) }
                Choice("I checked the person and dates in person.", verified, enabled) {
                    verified = it
                }
                Text(
                    "This phone saves encrypted delivery progress for retry. After a restart you must sign in again and check the current access."
                )
                val complete = code.length == TrialSender.CODE_LENGTH
                Action("Approve and publish", enabled && verified && complete, true) {
                    model.approve(entered)
                }
                Action("Reject request", !busy, false) { stop = false }
            }

            TrialSender.Stage.ACTIVE -> {
                Heading("Caregiver access approved")
                Summary(v)
                if (v.count() > 0) {
                    Text("${v.count()} encrypted daily summaries delivered.")
                    val metric = if (v.steps()) "steps" else "sleep"
                    Action(SenderBuild.correction(metric), enabled, true) { model.change(false) }
                    Action("Withdraw latest $metric day", enabled, false) { model.change(true) }
                } else if (v.edit() != null) {
                    val edit = v.edit()
                    val operation = if (edit.removal()) "Removal" else "Correction"
                    val metric = if (edit.metric() == "steps") "steps" else "sleep"
                    Text(
                        "$operation pending for $metric on ${edit.day()}. The caregiver may still see the previous value."
                    )
                    Action("Send pending update", enabled, true, model::retry)
                } else {
                    Action("Retry delivery", enabled, true, model::retry)
                }
                Action("Revoke caregiver access", !busy, false) { stop = false }
                Action("Stop and remove records", !busy, false) { stop = true }
            }

            TrialSender.Stage.STOPPED -> {
                Heading("Sharing has ended")
                Text(
                    "No further keys will leave this phone. Someone who already saw a reading can keep a copy."
                )
                Text("To start over, use Reset-Android-Family.cmd on the computer.")
            }
        }
    }
    if (stage != TrialSender.Stage.SIGN_IN && stage != TrialSender.Stage.STOPPED) {
        Action("Sign in again on computer", !busy, false, model::computer)
        Action("Sign in again on phone", !busy, false) { model.browser(open) }
    }
    stop?.let { all ->
        AlertDialog(
            onDismissRequest = { stop = null },
            title = { Text(if (all) "Stop publishing?" else "End this access?") },
            text = {
                Text(
                    if (all) {
                        "Remove published records and end outgoing access."
                    } else {
                        "Remove this caregiver’s wrapped keys."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        stop = null
                        model.stop(all)
                    }
                ) {
                    Text("Confirm withdrawal")
                }
            },
            dismissButton = { TextButton(onClick = { stop = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun Summary(v: TrialSender.View) {
    val metrics =
        listOfNotNull("Steps".takeIf { v.steps() }, "Sleep sessions".takeIf { v.sleep() })
            .joinToString(" and ")
    Text(
        "$metrics · ${v.from()} to ${v.to()}\n" +
            "Access ends at ${expiration.format(Instant.parse(v.expires()))}."
    )
}

@Composable
private fun Choices(model: SenderModel, enabled: Boolean) {
    var steps by remember { mutableStateOf(true) }
    var sleep by remember { mutableStateOf(true) }
    var days by remember { mutableIntStateOf(14) }
    val today = LocalDate.now(zone)
    Heading("Choose what to share")
    Choice("Combined daily steps", steps, enabled) { steps = it }
    Choice("Recorded sleep session time", sleep, enabled) { sleep = it }
    Text("Publish and retain", fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(7, 14, 30).forEach { n ->
            FilterChip(
                selected = n == days,
                onClick = { days = n },
                enabled = enabled,
                label = { Text("$n days") },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
    }
    Text(
        "${date.format(today.minusDays(days.toLong()))} to " +
            "${date.format(today.minusDays(1))} in New York time."
    )
    Text(
        "One caregiver, one browser, one hour. SafeKin can see the dates, relationship and categories. Summary values are encrypted."
    )
    // A build that reads phone records shows them here first. The bundled series needs no review.
    val reviewed = SenderBuild.records(model, steps, sleep, days, enabled)
    Action("Create invitation", enabled && (steps || sleep) && reviewed, true) {
        model.invite(steps, sleep, days)
    }
}

@Composable
internal fun Heading(text: String) = Text(
    text,
    style = MaterialTheme.typography.headlineMedium,
    modifier = Modifier.semantics { heading() },
    fontWeight = FontWeight.SemiBold
)

@Composable
private fun Choice(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, enabled, Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label)
    }
}

@Composable
internal fun Action(label: String, enabled: Boolean, filled: Boolean, click: () -> Unit) {
    val size = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    if (filled) {
        Button(enabled = enabled, onClick = click, modifier = size) { Text(label) }
    } else {
        OutlinedButton(enabled = enabled, onClick = click, modifier = size) { Text(label) }
    }
}
