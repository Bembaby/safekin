package dev.safekin.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

enum class Shape {
    CORE,
    POINT,
    SERIES,
    INTERVAL
}

enum class Metric(val title: String, val unit: String, val shape: Shape = Shape.CORE) {
    STEPS("Steps", "steps"),
    SLEEP("Sleep sessions", "seconds"),
    HEART("Heart rate", "bpm"),
    OXYGEN("Blood oxygen", "%", Shape.POINT),
    RESPIRATION("Respiratory rate", "breaths/min", Shape.POINT),
    RESTING_HEART("Resting heart rate", "bpm", Shape.POINT),
    HRV_RMSSD("Heart rate variability, RMSSD", "ms", Shape.POINT),
    SKIN_TEMPERATURE("Skin temperature change", "°C", Shape.SERIES),
    BODY_TEMPERATURE("Body temperature", "°C", Shape.POINT),
    BLOOD_PRESSURE("Imported blood pressure", "mmHg", Shape.POINT),
    STEP_CADENCE("Step cadence", "steps/min", Shape.SERIES),
    DISTANCE("Distance", "m", Shape.INTERVAL),
    SPEED("Speed", "m/s", Shape.SERIES),
    FLOORS("Floors climbed", "floors", Shape.INTERVAL),
    ELEVATION("Elevation gained", "m", Shape.INTERVAL),
    EXERCISE("Exercise sessions", "min", Shape.INTERVAL),
    ACTIVE_ENERGY("Active energy", "kcal", Shape.INTERVAL),
    TOTAL_ENERGY("Total energy", "kcal", Shape.INTERVAL),
    POWER("Power", "W", Shape.SERIES),
    CYCLING_CADENCE("Cycling cadence", "rpm", Shape.SERIES),
    VO2_MAX("VO2 max", "mL/kg/min", Shape.POINT),
    PUSHES("Wheelchair pushes", "pushes", Shape.INTERVAL),
    WEIGHT("Weight", "kg", Shape.POINT),
    BODY_FAT("Body fat", "%", Shape.POINT),
    LEAN_MASS("Lean body mass", "kg", Shape.POINT),
    BODY_WATER("Body water mass", "kg", Shape.POINT),
    BONE_MASS("Bone mass", "kg", Shape.POINT),
    BASAL_ENERGY("Basal metabolic rate", "kcal/day", Shape.POINT);

    val comparable: Boolean
        get() = this == STEPS || this == SLEEP

    val description: String
        get() = when (this) {
            STEPS -> "Combined steps. Phone steps may be included."

            SLEEP -> "Sessions and naps count on their end date. They can include awake time."

            HEART -> "Timed samples by source. Wear duration is unknown."

            OXYGEN -> "Individual oxygen readings. Gaps can include unmeasured time during sleep."

            RESPIRATION -> "Breaths per minute at recorded times. No count of breathing pauses."

            RESTING_HEART -> "Resting heart rate as supplied by the recording app."

            HRV_RMSSD -> "Heart rate variability measured as RMSSD, in milliseconds."

            SKIN_TEMPERATURE -> "Change from baseline by skin site. Baselines stay separate."

            BODY_TEMPERATURE -> "Body temperature by measurement site. Skin changes are separate."

            BLOOD_PRESSURE -> "Latest pair per site and posture. Manual entries stay separate."

            VO2_MAX -> "Reported oxygen uptake per kilogram, grouped by measurement method."

            EXERCISE -> "Minutes by start date. Sessions can include pauses. Routes stay out."

            else -> when (shape) {
                Shape.INTERVAL -> "By start date. Intervals can overlap. No daily sum."
                Shape.SERIES -> "Timed samples by source. Gaps are unknown."
                else -> "By source. Can include manual entries or other devices."
            }
        }

    companion object {
        val standard = setOf(STEPS, SLEEP, HEART)
    }
}

enum class Recording {
    AUTOMATIC,
    ACTIVE,
    MANUAL,
    UNKNOWN
}

enum class Context {
    GENERAL,
    EXERCISE,
    UNKNOWN
}

enum class SleepPhase(val label: String) {
    UNKNOWN("Unclassified"),
    AWAKE("Awake"),
    SLEEPING("Asleep, stage unspecified"),
    OUT_OF_BED("Out of bed"),
    LIGHT("Light"),
    DEEP("Deep"),
    REM("REM"),
    AWAKE_IN_BED("Awake in bed")
}

enum class CuffMethod {
    UPPER_ARM,
    WRIST,
    OTHER
}

enum class Issue {
    MISSING,
    OVERLAP,
    MULTIPLE_WRITERS,
    INCOMPLETE,
    UNVERIFIED,
    RETENTION,
    PENDING,
    PROVISIONAL,
    INVALID
}

enum class RefreshStatus {
    NEVER,
    RUNNING,
    COMPLETE,
    DENIED,
    UNAVAILABLE,
    FAILED,
    NEEDS_REPAIR
}

data class Period(val first: LocalDate, val last: LocalDate) {
    init {
        require(!last.isBefore(first) && last.toEpochDay() - first.toEpochDay() <= 365)
    }

    val dates: List<LocalDate>
        get() = (first.toEpochDay()..last.toEpochDay()).map(LocalDate::ofEpochDay)

    operator fun contains(day: LocalDate): Boolean = day >= first && day <= last

    fun start(zone: ZoneId): Instant = first.atStartOfDay(zone).toInstant()

    fun end(zone: ZoneId): Instant = last.plusDays(1).atStartOfDay(zone).toInstant()

    companion object {
        fun closed(today: LocalDate, count: Int) =
            Period(today.minusDays(count.toLong()), today.minusDays(1))
    }
}

data class Source(
    val writer: String,
    val method: Recording,
    val device: String? = null,
    val context: Context = Context.UNKNOWN
) {
    init {
        require(writer.isNotBlank() && writer.length <= 512 && (device?.length ?: 0) <= 512)
    }
}

data class Pulse(val at: Instant, val bpm: Long)

data class Stage(val start: Instant, val end: Instant, val type: SleepPhase)

data class Reading(
    val id: String,
    val metric: Metric,
    val source: Source,
    val start: Instant,
    val end: Instant,
    val startOffset: ZoneOffset? = null,
    val endOffset: ZoneOffset? = null,
    val version: Long? = null,
    val modified: Instant? = null,
    val steps: Long? = null,
    val pulses: List<Pulse> = emptyList(),
    val stages: List<Stage> = emptyList(),
    val samples: List<Sample> = emptyList(),
    val stagesExpired: Boolean = false
) {
    init {
        require(id.isNotBlank() && id.length <= 512)
        require(if (metric.shape == Shape.POINT) end == start else end > start)
        require(Duration.between(start, end) <= Duration.ofDays(366))
        if (metric.shape == Shape.CORE) require(samples.isEmpty())
        require(!stagesExpired || (metric == Metric.SLEEP && stages.isEmpty()))
        when (metric) {
            Metric.STEPS ->
                require(steps != null && steps >= 0 && pulses.isEmpty() && stages.isEmpty())

            Metric.SLEEP -> require(steps == null && pulses.isEmpty())

            Metric.HEART -> {
                require(steps == null && stages.isEmpty())
                require(pulses.all { it.at >= start && it.at <= end && it.bpm >= 0 })
            }

            else -> {
                require(steps == null && stages.isEmpty() && pulses.isEmpty())
                require(metric.shape == Shape.SERIES || samples.single().at == start)
                require(samples.all { it.at in start..end && it.validFor(metric) })
            }
        }
    }

    val stageSummary: SleepDetail? = if (metric == Metric.SLEEP) stages(this) else null

    fun dates(zone: ZoneId): Set<LocalDate> = when (metric) {
        Metric.SLEEP -> setOf(end.atZone(zone).toLocalDate())

        Metric.HEART -> pulses.mapTo(mutableSetOf()) { it.at.atZone(zone).toLocalDate() }

        Metric.STEPS -> {
            val first = start.atZone(zone).toLocalDate()
            val last = end.minusNanos(1).atZone(zone).toLocalDate()
            (first.toEpochDay()..last.toEpochDay()).mapTo(mutableSetOf(), LocalDate::ofEpochDay)
        }

        else -> samples.mapTo(mutableSetOf()) { it.at.atZone(zone).toLocalDate() }
    }
}

data class StepTotal(val count: Long?, val writers: Set<String>, val complete: Boolean = true) {
    init {
        require(count == null || count >= 0)
    }
}

data class Cuff(
    override val at: Instant,
    override val offset: ZoneOffset,
    val systolic: Int,
    val diastolic: Int,
    val method: CuffMethod,
    override val id: UUID = UUID.randomUUID()
) : ManualEntry {
    init {
        require(systolic in 1..999 && diastolic in 1..999)
    }
}

data class Note(
    val event: Instant,
    override val offset: ZoneOffset,
    val entered: Instant,
    val text: String,
    override val id: UUID = UUID.randomUUID()
) : ManualEntry {
    override val at: Instant
        get() = event

    init {
        require(
            text.isNotBlank() && text.length <= 600 && text.none { it.isISOControl() && it != '\n' }
        )
    }
}

data class CheckIn(
    val id: UUID,
    val at: Instant,
    val offset: ZoneOffset,
    val receivedAt: Instant? = null
)

data class OriginGroup(
    val writer: String,
    val device: String?,
    val method: Recording,
    val context: Context
)

data class HeartStats(
    val group: OriginGroup,
    val low: Long,
    val high: Long,
    val median: Double,
    val count: Int,
    val first: Instant,
    val last: Instant
) {
    val span: Duration
        get() = Duration.between(first, last)
}

data class SleepDetail(
    val seconds: Map<SleepPhase, Long>,
    val unclassified: Long?,
    val issue: Issue?
) {
    val hasStages: Boolean
        get() = issue == null && seconds.isNotEmpty()

    val hasSpecificStages: Boolean
        get() = issue == null && (
            SleepPhase.LIGHT in seconds || SleepPhase.DEEP in seconds || SleepPhase.REM in seconds
            )

    val durations: List<Pair<String, Long>>
        get() = buildList {
            for (phase in listOf(
                SleepPhase.LIGHT,
                SleepPhase.DEEP,
                SleepPhase.REM,
                SleepPhase.SLEEPING,
                SleepPhase.AWAKE,
                SleepPhase.AWAKE_IN_BED,
                SleepPhase.OUT_OF_BED
            )) {
                seconds[phase]?.let { add(phase.label to it) }
            }
            unclassified?.takeIf { it > 0 }?.let { add(SleepPhase.UNKNOWN.label to it) }
        }

    val status: String
        get() = when {
            issue != null -> issue.name
            seconds.isEmpty() -> "NO_STAGES"
            unclassified != 0L -> "PARTIAL"
            else -> "REPORTED"
        }
}

data class Day(
    val date: LocalDate,
    val metric: Metric,
    val total: Long?,
    val sources: Set<String>,
    val reason: Issue? = null,
    val sessions: Int = 0,
    val heart: List<HeartStats> = emptyList(),
    val detailExpired: Boolean = false,
    val normalization: Int = NORMALIZATION,
    val rule: Int = CALCULATION,
    val eligibility: Int = ELIGIBILITY,
    val sleepDetail: SleepDetail? = null,
    val readings: List<SampleStats> = emptyList()
) {
    val recorded: Boolean
        get() = total != null || heart.isNotEmpty() || readings.isNotEmpty()

    val usable
        get() = total != null && reason == null

    companion object {
        const val NORMALIZATION = 1
        const val CALCULATION = 1
        const val ELIGIBILITY = 1
    }
}

data class ImportState(
    val metric: Metric,
    val status: RefreshStatus = RefreshStatus.NEVER,
    val attempted: Instant? = null,
    val completed: Instant? = null,
    val latest: Instant? = null,
    val since: LocalDate? = null,
    val repairBefore: LocalDate? = null
)
