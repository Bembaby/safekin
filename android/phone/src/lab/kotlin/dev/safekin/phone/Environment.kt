package dev.safekin.phone

import android.content.Context
import androidx.compose.runtime.Composable
import dev.safekin.designsystem.Info
import dev.safekin.domain.Access
import dev.safekin.domain.DeltaPage
import dev.safekin.domain.ExamplePort
import dev.safekin.domain.HealthPort
import dev.safekin.domain.Metric
import dev.safekin.domain.Pulse
import dev.safekin.domain.Reading
import dev.safekin.domain.RecordPage
import dev.safekin.domain.Recording
import dev.safekin.domain.Sample
import dev.safekin.domain.Shape
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Stage
import dev.safekin.domain.StepTotal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

const val EXAMPLE = true
const val PRIVATE_READS = true
private val zone = ZoneId.of("America/New_York")

fun environmentClock(): Clock = Clock.fixed(Instant.parse("2026-12-08T17:00:00Z"), zone)

fun environmentPort(context: Context): HealthPort = FixturePort(context)

@Composable
fun PermissionChoices(state: PhoneState, model: VisitModel) {
    Info("Fictional readings only. Health Connect permissions are absent from this build.")
}

private class FixturePort(private val context: Context) : ExamplePort {
    private val json by lazy {
        context.assets.open("visit.json").bufferedReader().use { JSONObject(it.readText()) }
    }
    private val first = LocalDate.of(2026, 11, 3)
    private val source = Source("Synthetic watch", Recording.AUTOMATIC, "Example")
    private var scenario = 0

    override fun select(scenario: Int) {
        this.scenario = scenario
    }

    override suspend fun access() =
        Access(true, Metric.entries.toSet(), historySupported = true, history = true)

    override suspend fun capture(metric: Metric) = "trial-$scenario"

    override suspend fun changes(metric: Metric, token: String) =
        DeltaPage(emptyList(), token, false)

    private fun value(key: String, i: Int): Long? {
        if (i !in 0..34) return null
        if (key == "steps") {
            when {
                scenario == 1 && i == 29 -> return 5600L
                scenario == 2 && i == 31 -> return 0L
                scenario == 3 && (i == 29 || i == 33) -> return null
            }
        }
        val data = json.getJSONArray(key)
        return if (data.isNull(i)) null else data.getLong(i)
    }

    override suspend fun records(
        metric: Metric,
        from: Instant,
        until: Instant,
        page: String?
    ): RecordPage {
        val items =
            (0..34).mapNotNull { i ->
                val date = first.plusDays(i.toLong())
                val base = date.atStartOfDay(zone)
                val offset = base.offset
                fun at(hour: Long) = base.plusHours(hour).toInstant()
                val record =
                    when (metric) {
                        Metric.STEPS ->
                            Reading(
                                "walk-$i",
                                metric,
                                source,
                                at(9),
                                at(18),
                                offset,
                                offset,
                                steps = value("steps", i) ?: return@mapNotNull null
                            )

                        Metric.SLEEP -> {
                            val start =
                                at(7)
                                    .minusSeconds(
                                        (value("sleepMinutes", i) ?: return@mapNotNull null) * 60
                                    )
                            Reading(
                                "sleep-$i",
                                metric,
                                source,
                                start,
                                at(7),
                                offset,
                                offset,
                                stages = if (i % 10 == 2) {
                                    emptyList()
                                } else {
                                    listOf(
                                        Stage(start, start.plusSeconds(600), SleepPhase.AWAKE),
                                        Stage(start.plusSeconds(600), at(2), SleepPhase.LIGHT),
                                        Stage(at(2), at(3), SleepPhase.DEEP),
                                        Stage(at(3), at(4), SleepPhase.REM),
                                        Stage(at(4).plusSeconds(900), at(6), SleepPhase.LIGHT),
                                        Stage(at(6), at(7), SleepPhase.REM)
                                    )
                                }
                            )
                        }

                        Metric.HEART -> {
                            if (i < 28 || i == 31) return@mapNotNull null
                            Reading(
                                "pulse-$i",
                                metric,
                                source,
                                at(6),
                                at(21),
                                offset,
                                offset,
                                pulses =
                                    listOf(Pulse(at(6), 72), Pulse(at(12), 88), Pulse(at(20), 76))
                            )
                        }

                        else -> {
                            if (i !in 28..34 || i == 31) return@mapNotNull null
                            val hour = when (metric) {
                                Metric.OXYGEN, Metric.RESPIRATION, Metric.SKIN_TEMPERATURE,
                                Metric.HRV_RMSSD -> 4L

                                Metric.CYCLING_CADENCE, Metric.POWER -> 16L

                                Metric.PUSHES -> 18L

                                else -> 10L
                            }
                            val time = at(hour)
                            val sample = exampleSample(metric, time, i)
                            Reading(
                                "${metric.name}-$i",
                                metric,
                                source,
                                time,
                                if (metric.shape == Shape.POINT) time else at(hour + 1),
                                offset,
                                offset,
                                samples = listOf(sample)
                            )
                        }
                    }
                record.takeIf { it.start >= from && it.start < until }
            }
        return RecordPage(items, null)
    }

    override suspend fun combinedSteps(day: LocalDate, zone: ZoneId): StepTotal = StepTotal(
        value("steps", (day.toEpochDay() - first.toEpochDay()).toInt()),
        setOf(source.writer)
    )
}

private fun exampleSample(metric: Metric, time: Instant, index: Int): Sample {
    val change = (index % 3).toDouble()
    fun value(number: Double, qualifier: String? = null) =
        Sample(time, number, qualifier = qualifier)
    return when (metric) {
        Metric.OXYGEN -> value(96.0 + change)

        Metric.RESPIRATION -> value(14.0 + change)

        Metric.RESTING_HEART -> value(62.0 + change)

        Metric.HRV_RMSSD -> value(35.2 + change)

        Metric.SKIN_TEMPERATURE -> Sample(
            time,
            (change - 1) / 4,
            qualifier = "WRIST",
            baselineC = 33.5
        )

        Metric.BODY_TEMPERATURE -> value(36.5, "EAR")

        Metric.BLOOD_PRESSURE -> Sample(time, 118.0 + change, 76.0, "LEFT_UPPER_ARM_SITTING")

        Metric.STEP_CADENCE -> value(89.0 + change)

        Metric.DISTANCE -> value(1310.0 + 30 * change)

        Metric.SPEED -> value(1.1 + change / 10)

        Metric.FLOORS -> value(2.0 + change)

        Metric.ELEVATION -> value(7.8)

        Metric.EXERCISE -> value(60.0, "WALKING")

        Metric.ACTIVE_ENERGY -> value(86.0 + change)

        Metric.TOTAL_ENERGY -> value(174.0 + change)

        Metric.POWER -> value(101.0)

        Metric.CYCLING_CADENCE -> value(76.0)

        Metric.VO2_MAX -> value(32.5, "HEART_RATE_RATIO")

        Metric.PUSHES -> value(122.0)

        Metric.WEIGHT -> value(72.4)

        Metric.BODY_FAT -> value(24.3)

        Metric.LEAN_MASS -> value(54.8)

        Metric.BODY_WATER -> value(39.6)

        Metric.BONE_MASS -> value(2.9)

        Metric.BASAL_ENERGY -> value(1550.0)

        else -> error("Use the core examples")
    }
}
