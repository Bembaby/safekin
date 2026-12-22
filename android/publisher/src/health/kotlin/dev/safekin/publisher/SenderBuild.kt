package dev.safekin.publisher

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.safekin.client.DailySource
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.Title
import dev.safekin.domain.Access
import dev.safekin.domain.Metric
import dev.safekin.healthconnect.AccessRequest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The emulator sender that can read Health Connect. It is a separate install with its own
 * application ID, so the plain sender still has no health permission.
 */
internal object SenderBuild {
    const val NOTICE =
        "Test records only. This emulator app reads steps and sleep sessions from Health Connect, computes daily values here and sends only the days you review. Do not install it on a personal phone."
    const val REFUSED =
        "The Health Connect test sender runs only on the dedicated Android emulator."

    fun source(context: Context): DailySource = PhoneStore.get(context)

    fun correction(metric: String) = "Send current $metric for latest day"

    /** Returns true once the listed days match the current choice and at least one has a value. */
    @Composable
    fun records(
        model: SenderModel,
        steps: Boolean,
        sleep: Boolean,
        days: Int,
        enabled: Boolean
    ): Boolean {
        val store = PhoneStore.get(LocalContext.current)
        val wanted = setOfNotNull(Metric.STEPS.takeIf { steps }, Metric.SLEEP.takeIf { sleep })
        var access by remember { mutableStateOf<Access?>(null) }
        var asked by remember { mutableIntStateOf(0) }
        val request = rememberLauncherForActivityResult(AccessRequest.contract()) { asked++ }
        LaunchedEffect(asked) { access = store.access() }

        Title("Phone records")
        val current = access
        val missing = wanted - current?.granted.orEmpty()
        when {
            current == null -> Info("Checking Health Connect.")

            !current.available -> Info("Health Connect is unavailable on this emulator.")

            wanted.isEmpty() -> Info("Choose at least one summary.")

            missing.isNotEmpty() -> {
                val names = missing.joinToString(" and ") { it.title.lowercase() }
                Info(
                    "Health Connect has not allowed this app to read $names. SafeKin only reads. It never writes to Health Connect."
                )
                Action("Allow in Health Connect", enabled) {
                    request.launch(missing.map(AccessRequest::read).toSet())
                }
            }

            else -> {
                Info(
                    "Read the chosen categories now. Daily values are computed on this emulator. Nothing is sent until you approve a caregiver browser."
                )
                Action("Read phone records", enabled) {
                    model.read(steps, sleep, days) { store.import(wanted) }
                }
            }
        }
        val review =
            model.review.collectAsStateWithLifecycle().value?.takeIf {
                it.steps == steps && it.sleep == sleep && it.days == days
            } ?: return false
        Days(review, LocalDate.now(PhoneStore.ZONE))
        return review.planned.isNotEmpty()
    }
}

private val label = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

/** One line per closed day in the range, including the days that will stay empty. */
@Composable
private fun Days(review: Review, today: LocalDate) {
    val values = review.planned.associateBy { it.metric() to it.day() }
    Title("Days that would be sent")
    Info(
        "${review.planned.size} values. A day marked no usable value is not sent and stays empty for the caregiver. Values are read again when the delivery is prepared."
    )
    for (n in review.days downTo 1) {
        HorizontalDivider()
        val day = today.minusDays(n.toLong())
        val parts =
            listOfNotNull(
                "steps".takeIf { review.steps },
                "sleep".takeIf { review.sleep }
            ).joinToString(". ") { describe(it, values[it to day]?.value()) }
        Info("${label.format(day)}. $parts")
    }
}

internal fun describe(metric: String, value: Int?): String = when {
    value == null -> if (metric == "steps") "Steps: no usable value" else "Sleep: no usable value"
    metric == "steps" -> String.format(Locale.US, "%,d steps", value)
    else -> "${value / 3600} h ${value % 3600 / 60} min sleep"
}
