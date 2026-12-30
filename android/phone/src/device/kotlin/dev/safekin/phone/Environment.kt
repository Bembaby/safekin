package dev.safekin.phone

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.OptionSwitch
import dev.safekin.designsystem.SafeKinTheme
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Section
import dev.safekin.designsystem.Title
import dev.safekin.domain.Access
import dev.safekin.domain.HealthPort
import dev.safekin.domain.Metric
import dev.safekin.healthconnect.AccessRequest
import dev.safekin.healthconnect.HealthConnectPort
import java.time.Clock

const val EXAMPLE = false

// Pilot builds have their own build type. Only the Google Play package is a release.
private const val PLAY = BuildConfig.BUILD_TYPE == "release"
const val PRIVATE_READS = !PLAY
private const val POLICY_URL = "https://safekin-demo.vercel.app/privacy"

private val wearableGroups = listOf(
    "vital signs" to listOf(
        Metric.OXYGEN,
        Metric.RESPIRATION,
        Metric.RESTING_HEART,
        Metric.HRV_RMSSD,
        Metric.SKIN_TEMPERATURE,
        Metric.BODY_TEMPERATURE,
        Metric.BLOOD_PRESSURE
    ),
    "movement and exercise" to listOf(
        Metric.STEP_CADENCE, Metric.DISTANCE, Metric.SPEED,
        Metric.FLOORS, Metric.ELEVATION, Metric.EXERCISE, Metric.ACTIVE_ENERGY, Metric.TOTAL_ENERGY,
        Metric.POWER, Metric.CYCLING_CADENCE, Metric.VO2_MAX, Metric.PUSHES
    ),
    "body measurements" to listOf(
        Metric.WEIGHT,
        Metric.BODY_FAT,
        Metric.LEAN_MASS,
        Metric.BODY_WATER,
        Metric.BONE_MASS,
        Metric.BASAL_ENERGY
    )
)

fun environmentClock(): Clock = Clock.systemDefaultZone()

fun environmentPort(context: Context): HealthPort =
    HealthConnectPort(context).let { if (PLAY) ForegroundPort(it) else it }

private val policy =
    listOf(
        if (WATCH_ENABLED) {
            "This private test is for adults in the United States. Use it only with the wearer's agreement. It organizes history for a visit. It cannot detect illness, recommend treatment or send alerts."
        } else if (BuildConfig.BUILD_TYPE == "pilot") {
            "SafeKin Private is a phone-only test for adults in the United States. Only use it with the phone owner's agreement. It organizes history for a visit. It cannot detect illness, recommend treatment or send alerts."
        } else if (PLAY) {
            "SafeKin is for adults 18 and older in the United States. It organizes history for a visit. SafeKin is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. It sends no alerts. Consult a healthcare professional for medical advice, diagnosis or treatment."
        } else {
            "SafeKin Local is a development build for adults in the United States. Use a test profile. It organizes history for a visit and provides no diagnosis, emergency detection or treatment recommendations."
        },
        "You can use a journal, cuff readings and reports without a Health Connect grant. Choose each category separately. SafeKin reads only the categories you enable and never writes to Health Connect.",
        "Choose steps for combined daily totals, sleep for recorded sessions and estimated stages, or heart rate for timed samples. The records may include other apps and phone steps. A record does not establish wear time.",
        if (PLAY) {
            "SafeKin imports from Health Connect only while you use the app. The first import covers up to 29 earlier days and today. Stop a category in Settings. Remove Android permissions in Health Connect."
        } else {
            "Optional wearable readings cover oxygen, breathing, heart, temperature, pressure, movement and body measurements. Each starts off. Optional extended history reads earlier dates. Background refresh can read enabled categories when the app is closed. Turn these off in Settings. Revoke Android access in Health Connect."
        },
        "The encrypted database stays on this phone. No account or hosted transfer is used. You can show Visit Mode and preview a PDF or CSV. This version cannot save or share report files.",
        "Details start with 12 months of retention. Summaries, session headers and manual entries stay until deleted. Use Settings to shorten retention or erase the local profile. Revoking a permission alone keeps existing local data."
    ) + if (WATCH_ENABLED) {
        listOf(
            "Optional watch. Choose one watch in Settings to receive times you mark. Compare both codes and approve on both screens. No sensor permission is needed on the watch.",
            "Google Play services can relay encrypted messages through Google servers outside Bluetooth range. The watch keeps up to 64 protected marks until confirmed. No SafeKin server or family member receives them.",
            "Unlink in Settings to stop receiving marks. Delete past moments in Journal. Clear the watch link separately to discard waiting marks. A note you write about a moment is saved separately."
        )
    } else {
        emptyList()
    }

class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SafeKinTheme(isSystemInDarkTheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Title("Health data privacy", true)
                        policy.forEach { Info(it) }
                        if (PLAY) {
                            // The browser opens this page. SafeKin has no internet permission.
                            Info("Read the full privacy policy at $POLICY_URL")
                            Secondary("Open privacy policy", onClick = ::openPolicy)
                        }
                        Action("Close") { finish() }
                    }
                }
            }
        }
    }

    private fun openPolicy() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, POLICY_URL.toUri()))
        } catch (_: ActivityNotFoundException) {
            // The address stays readable above when no browser is installed.
        }
    }
}

private data class ReadChoice(val key: String, val permission: String) {
    fun granted(access: Access): Boolean = when (key) {
        "history" -> access.historySupported && access.history
        "background" -> access.backgroundSupported && access.background
        else -> access.granted.any { it.name == key }
    }
}

@Composable
fun PermissionChoices(state: PhoneState, model: VisitModel) {
    val context = LocalContext.current
    val profile = state.history?.profile ?: return
    val access = state.access
    var request by remember { mutableStateOf<ReadChoice?>(null) }
    var waiting by remember { mutableStateOf(false) }
    fun closeRequest() {
        waiting = false
        request = null
    }
    fun enable(key: String, enabled: Boolean) {
        val metric = Metric.entries.firstOrNull { it.name == key }
        val imports =
            when {
                metric == null -> profile.imports
                enabled -> profile.imports + metric
                else -> profile.imports - metric
            }
        val extended = if (key == "history") enabled else profile.history
        val background = if (key == "background") enabled else profile.background
        model.permissions(
            imports,
            extended && imports.isNotEmpty(),
            background,
            enabled && key != "background"
        )
    }
    val contract = remember { AccessRequest.contract() }
    val launcher =
        rememberLauncherForActivityResult(contract) { result ->
            val choice = request
            if (waiting && choice != null && choice.permission in result) {
                enable(choice.key, true)
            } else {
                model.notice(
                    "No access granted. You can still use saved history and manual entries."
                )
            }
            closeRequest()
        }
    Section("Health Connect") {
        if (!access.available) {
            Info(
                "Health Connect is unavailable. Check Android Settings for an update. You can still use manual entries and saved history."
            )
        } else {
            Info(
                "Read-only. The initial import covers up to 29 closed days and today. Phone steps can be included."
            )
        }
        @Composable
        fun choice(metric: Metric) {
            val chosen = metric in profile.imports
            val granted = metric in access.granted
            val unsupported = metric in access.unsupported
            OptionSwitch(
                metric.title,
                chosen && granted,
                access.available && !unsupported && !state.busy && !waiting
            ) {
                if (it) {
                    request = ReadChoice(metric.name, AccessRequest.read(metric))
                } else {
                    enable(metric.name, false)
                }
            }
            if (unsupported) {
                Detail(
                    "This reading is unavailable on this version of Health Connect."
                )
            }
            if (chosen && !granted) {
                if (!unsupported) {
                    Info(
                        "Permission missing. No new reads for ${metric.title.lowercase()}."
                    )
                }
                Secondary("Stop importing ${metric.title.lowercase()}") {
                    enable(metric.name, false)
                }
            }
        }
        Metric.standard.forEach { choice(it) }
        if (PRIVATE_READS) {
            Title("More wearable readings")
            Detail(
                "Choose what to read. Devices and apps supply different records. A permission alone cannot confirm any measurements."
            )
            for ((label, metrics) in wearableGroups) {
                var expanded by remember { mutableStateOf(false) }
                val enabled = metrics.count { it in profile.imports }
                Secondary((if (expanded) "Hide " else "Show ") + "$label · $enabled selected") {
                    expanded = !expanded
                }
                if (expanded) {
                    metrics.forEach { choice(it) }
                }
            }
        }
        if (profile.imports.isNotEmpty()) {
            if (access.historySupported || profile.history) {
                OptionSwitch(
                    "Older history",
                    profile.history && access.history,
                    access.historySupported && !state.busy && !waiting
                ) {
                    if (it) {
                        request = ReadChoice("history", AccessRequest.history)
                    } else {
                        enable("history", false)
                    }
                }
                if (profile.history && !access.history) {
                    Secondary("Use standard history") { enable("history", false) }
                }
            }
            if (access.backgroundSupported || profile.background) {
                OptionSwitch(
                    "Background refresh",
                    profile.background && access.background,
                    access.backgroundSupported && !state.busy && !waiting
                ) {
                    if (it) {
                        request = ReadChoice("background", AccessRequest.background)
                    } else {
                        enable("background", false)
                    }
                }
                if (profile.background && !access.background) {
                    Secondary("Cancel background refresh") { enable("background", false) }
                }
            }
        }
        Info(
            "These switches control SafeKin imports. Turn off the corresponding system permission in Health Connect to revoke it. Existing local records remain."
        )
        Secondary("Open Health Connect settings", access.available && !waiting) {
            try {
                context.startActivity(AccessRequest.settings())
            } catch (_: android.content.ActivityNotFoundException) {
                model.notice("Open Health Connect from Android Settings.")
            }
        }
        Secondary("Health privacy notice") {
            context.startActivity(
                android.content.Intent(context, HealthPrivacyActivity::class.java)
            )
        }
    }
    request
        ?.takeUnless { waiting }
        ?.let { choice ->
            // Android grants can outlive the local profile. Require a new in-app decision.
            val granted = choice.granted(access)
            val message =
                when (choice.key) {
                    "history" ->
                        "Read earlier history for the 35-day comparison and longer reports. Only previously selected categories are imported."

                    "background" ->
                        "Try a local refresh about every 30 minutes while the app is closed. Low battery or storage can delay it. Android controls timing. No uploads."

                    Metric.STEPS.name ->
                        "Read walking intervals and combined daily step totals to show activity. Some phones start counting steps after access is granted."

                    Metric.HEART.name ->
                        "Read heart-rate samples to display dates, counts, ranges and medians for each source. Wear duration stays unknown."

                    Metric.SLEEP.name ->
                        "Read sleep sessions and available stages to show timing, gaps and duration. Sessions may include awake time."

                    else -> {
                        val metric = Metric.valueOf(choice.key)
                        "Read ${metric.title.lowercase()} (${metric.unit}) " +
                            "for history and visit reports. " +
                            metric.description + when (metric) {
                                Metric.STEP_CADENCE -> " Android uses the steps permission."

                                Metric.CYCLING_CADENCE, Metric.EXERCISE ->
                                    " Uses the shared exercise permission."

                                else -> ""
                            }
                    }
                }
            Confirm(
                "Allow this read?",
                message +
                    " Records stay in the encrypted phone store. Turn this off in Settings. " +
                    (if (granted) "Android already allows this read. " else "") +
                    "You can decline and continue with manual entries.",
                if (granted) "Enable" else "Continue",
                onDismiss = ::closeRequest,
                onAccept = {
                    if (!access.available || state.busy) {
                        closeRequest()
                        model.notice(
                            "No changes made. Wait for refresh or check Health Connect in Android Settings."
                        )
                    } else if (granted) {
                        closeRequest()
                        enable(choice.key, true)
                    } else {
                        waiting = true
                        try {
                            launcher.launch(setOf(choice.permission))
                        } catch (_: android.content.ActivityNotFoundException) {
                            closeRequest()
                            model.notice(
                                "Health Connect could not open. You can still add a manual entry."
                            )
                        } catch (_: SecurityException) {
                            closeRequest()
                            model.notice(
                                "Android could not start the permission request. Check Health Connect in Settings."
                            )
                        }
                    }
                }
            )
        }
}
