package dev.safekin.publisher

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.safekin.client.TrialSender
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Code
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.LocalPalette
import dev.safekin.designsystem.NameStrip
import dev.safekin.designsystem.OptionSwitch
import dev.safekin.designsystem.Panel as Tray
import dev.safekin.designsystem.SafeKinMono
import dev.safekin.designsystem.SafeKinTheme
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Title
import dev.safekin.designsystem.stripColor
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val zone = ZoneId.of("America/New_York")
private val date = DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
private fun day(value: String) = date.format(LocalDate.parse(value))

private val expiration = DateTimeFormatter.ofPattern("h:mm a z", Locale.US).withZone(zone)

@Composable
internal fun SenderScreen(
    model: SenderModel,
    panel: Panel,
    open: (URI) -> Unit,
    copy: (String) -> Unit
) {
    SafeKinTheme(isSystemInDarkTheme()) {
        val palette = LocalPalette.current
        Surface(Modifier.fillMaxSize()) {
            val state = panel.view
            val scroll = rememberScrollState()
            LaunchedEffect(state?.stage(), state?.pendingStop(), state?.edit(), panel.error) {
                scroll.scrollTo(0)
            }
            Column(
                Modifier.fillMaxSize()
                    .background(palette.page)
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                        )
                    )
            ) {
                // The name strip scrolls away. Its color stays behind the system status bar.
                Spacer(
                    Modifier.fillMaxWidth()
                        .windowInsetsTopHeight(WindowInsets.safeDrawing)
                        .background(stripColor(true))
                )
                Column(Modifier.weight(1f).verticalScroll(scroll)) {
                    NameStrip("SafeKin", "Test sender", true)
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Detail(SenderBuild.NOTICE)
                        if (panel.notice.isNotEmpty()) {
                            Tray(
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                highlight = !panel.error
                            ) {
                                Text(
                                    panel.notice,
                                    color = if (panel.error) palette.alert else palette.ink,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    lineHeight = 25.sp
                                )
                            }
                        }
                        if (panel.awaitingComputer) {
                            Secondary("Cancel sign-in", onClick = model::cancel)
                        }
                        if (state != null) Controls(state, model, panel.busy, open, copy)
                    }
                }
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
        Title("Withdrawal pending", true)
        Info("Your caregiver may still have access until the service confirms this request.")
        if (stage == TrialSender.Stage.SIGN_IN) {
            Info(
                "Sign in with the original wearer account. Only the pending withdrawal can resume."
            )
            Action("Sign in on computer", !busy, onClick = model::computer)
            Secondary("Use emulator Chrome", !busy) { model.browser(open) }
        } else {
            val label =
                if (v.erasing()) "Retry stop and remove records" else "Retry caregiver withdrawal"
            Action(label, !busy) { stop = v.erasing() }
        }
    } else {
        when (stage) {
            TrialSender.Stage.SIGN_IN -> {
                Title("Sign in as wearer", true)
                Info(
                    "Use the temporary account from Test-Accounts.cmd. Computer sign-in uses the browser on your PC."
                )
                Action("Sign in on computer", enabled, onClick = model::computer)
                Secondary("Use emulator Chrome", enabled) { model.browser(open) }
            }

            TrialSender.Stage.CHOOSE -> Choices(model, enabled)

            TrialSender.Stage.CONTROLS -> {
                Title("Delivery disabled", true)
                Info(
                    "Sharing expired or changed. Your caregiver may still have access. You can still ask to end access or remove the records."
                )
                Secondary("Revoke caregiver access", !busy) { stop = false }
                Secondary("Stop and remove records", !busy) { stop = true }
            }

            TrialSender.Stage.RESUME -> {
                Title("Check saved sharing", true)
                Info(
                    "This phone saved a previous test request. Check the current policy and caregiver before continuing. Nothing uploads automatically."
                )
                Action("Check current sharing", enabled, onClick = model::resumeSharing)
                Secondary("Revoke caregiver access", !busy) { stop = false }
                Secondary("Stop and remove records", !busy) { stop = true }
            }

            TrialSender.Stage.INVITED -> {
                Title("Give the caregiver this code", true)
                Summary(v)
                Info(
                    "This invitation works once for 15 minutes. Paste it in Family on the caregiver’s browser."
                )
                Tray(highlight = true) { Code(v.invitation()) }
                Secondary("Copy invitation", enabled) { copy(v.invitation()) }
                Action("Check for request", enabled, onClick = model::review)
                Secondary("Cancel and stop publishing", !busy) { stop = true }
            }

            TrialSender.Stage.COMPARE -> {
                Title("Compare both screens", true)
                Summary(v)
                Title("Caregiver " + v.viewerLabel().uppercase(Locale.US))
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
                Tray(highlight = true) { Code(v.comparison().chunked(4).joinToString(" ")) }
                var entered by remember(v.comparison()) { mutableStateOf("") }
                val focus = LocalFocusManager.current
                val code = TrialSender.code(entered)
                Info(
                    "Enter the full code from the caregiver screen. This phone approves only when it equals the code above."
                )
                OutlinedTextField(
                    value = entered,
                    onValueChange = { entered = it.take(120) },
                    label = { Text("Code on the caregiver screen") },
                    supportingText = {
                        Text(
                            "${code.length} of ${TrialSender.CODE_LENGTH} characters",
                            fontSize = 15.sp
                        )
                    },
                    enabled = enabled,
                    textStyle = LocalTextStyle.current.copy(
                        fontFamily = SafeKinMono,
                        fontSize = 18.sp
                    ),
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
                OptionSwitch("I checked the person and dates in person.", verified, enabled) {
                    verified = it
                }
                Info(
                    "This phone saves encrypted delivery progress for retry. After a restart you must sign in again and check the current access."
                )
                val complete = code.length == TrialSender.CODE_LENGTH
                Action("Approve and publish", enabled && verified && complete) {
                    model.approve(entered)
                }
                Secondary("Reject request", !busy) { stop = false }
            }

            TrialSender.Stage.ACTIVE -> {
                Title("Caregiver access approved", true)
                Summary(v)
                if (v.count() > 0) {
                    Info("${v.count()} encrypted daily summaries delivered.")
                    val metric = if (v.steps()) "steps" else "sleep"
                    Action(SenderBuild.correction(metric), enabled) { model.change(false) }
                    Secondary("Withdraw latest $metric day", enabled) { model.change(true) }
                } else if (v.edit() != null) {
                    val edit = v.edit()
                    val operation = if (edit.removal()) "Removal" else "Correction"
                    val metric = if (edit.metric() == "steps") "steps" else "sleep"
                    Info(
                        "$operation pending for $metric on ${edit.day()}. The caregiver may still see the previous value."
                    )
                    Action("Send pending update", enabled, onClick = model::retry)
                } else {
                    Action("Retry delivery", enabled, onClick = model::retry)
                }
                Secondary("Revoke caregiver access", !busy) { stop = false }
                Secondary("Stop and remove records", !busy) { stop = true }
            }

            TrialSender.Stage.STOPPED -> {
                Title("Sharing has ended", true)
                Info(
                    "No further keys will leave this phone. Someone who already saw a reading can keep a copy."
                )
                Info("To start over, use Reset-Android-Family.cmd on the computer.")
            }
        }
    }
    if (stage != TrialSender.Stage.SIGN_IN && stage != TrialSender.Stage.STOPPED) {
        Secondary("Sign in again on computer", !busy, onClick = model::computer)
        Secondary("Sign in again on phone", !busy) { model.browser(open) }
    }
    stop?.let { all ->
        AlertDialog(
            onDismissRequest = { stop = null },
            title = { Title(if (all) "Stop publishing?" else "End this access?") },
            text = {
                Info(
                    if (all) {
                        "Remove published records and end outgoing access."
                    } else {
                        "Remove this caregiver’s wrapped keys."
                    }
                )
            },
            confirmButton = {
                val palette = LocalPalette.current
                Button(
                    onClick = {
                        stop = null
                        model.stop(all)
                    },
                    modifier = Modifier.heightIn(min = 52.dp),
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(palette.alert, palette.onAlert)
                ) {
                    Text("Confirm withdrawal", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { stop = null },
                    modifier = Modifier.heightIn(min = 52.dp),
                    shape = MaterialTheme.shapes.small
                ) {
                    Text("Cancel", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
            }
        )
    }
}

@Composable
private fun Summary(v: TrialSender.View) {
    val metrics =
        listOfNotNull("steps".takeIf { v.steps() }, "sleep sessions".takeIf { v.sleep() })
            .joinToString(" and ")
            .replaceFirstChar { it.uppercase() }
    Info(
        "$metrics, ${day(v.from())} to ${day(v.to())}\n" +
            "Access ends at ${expiration.format(Instant.parse(v.expires()))}."
    )
}

@Composable
private fun Choices(model: SenderModel, enabled: Boolean) {
    var steps by remember { mutableStateOf(true) }
    var sleep by remember { mutableStateOf(true) }
    var days by remember { mutableIntStateOf(14) }
    val today = LocalDate.now(zone)
    Title("Choose what to share", true)
    OptionSwitch("Combined daily steps", steps, enabled) { steps = it }
    OptionSwitch("Recorded sleep session time", sleep, enabled) { sleep = it }
    Title("Publish and retain")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(7, 14, 30).forEach { n ->
            FilterChip(
                selected = n == days,
                onClick = { days = n },
                enabled = enabled,
                label = { Text("$n days", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                modifier = Modifier.heightIn(min = 48.dp),
                border =
                    FilterChipDefaults.filterChipBorder(
                        enabled = enabled,
                        selected = n == days,
                        borderColor = LocalPalette.current.edge,
                        borderWidth = 2.dp
                    )
            )
        }
    }
    Info(
        "${date.format(today.minusDays(days.toLong()))} to " +
            "${date.format(today.minusDays(1))} in New York time."
    )
    Info(
        "One caregiver, one browser, one hour. SafeKin can see the dates, relationship and categories. Summary values are encrypted."
    )
    // A build that reads phone records shows them here first. The bundled series needs no review.
    val reviewed = SenderBuild.records(model, steps, sleep, days, enabled)
    Action("Create invitation", enabled && (steps || sleep) && reviewed) {
        model.invite(steps, sleep, days)
    }
}
