package dev.safekin.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

enum class Metric(val title: String, val unit: String) {
    STEPS("Steps", "steps"),
    SLEEP("Sleep sessions", "seconds"),
    HEART("Heart rate", "bpm")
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

enum class SleepPhase {
    UNKNOWN,
    AWAKE,
    SLEEPING,
    OUT_OF_BED,
    LIGHT,
    DEEP,
    REM,
    AWAKE_IN_BED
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
    val stages: List<Stage> = emptyList()
) {
    init {
        require(id.isNotBlank() && id.length <= 512 && end > start)
        require(Duration.between(start, end) <= Duration.ofDays(366))
        when (metric) {
            Metric.STEPS ->
                require(steps != null && steps >= 0 && pulses.isEmpty() && stages.isEmpty())

            Metric.SLEEP -> require(steps == null && pulses.isEmpty())

            Metric.HEART -> {
                require(steps == null && stages.isEmpty())
                require(pulses.all { it.at >= start && it.at <= end && it.bpm >= 0 })
            }
        }
    }

    fun dates(zone: ZoneId): Set<LocalDate> = when (metric) {
        Metric.SLEEP -> setOf(end.atZone(zone).toLocalDate())

        Metric.HEART -> pulses.mapTo(mutableSetOf()) { it.at.atZone(zone).toLocalDate() }

        Metric.STEPS -> {
            val first = start.atZone(zone).toLocalDate()
            val last = end.minusNanos(1).atZone(zone).toLocalDate()
            (first.toEpochDay()..last.toEpochDay()).mapTo(mutableSetOf(), LocalDate::ofEpochDay)
        }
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
)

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
    val eligibility: Int = ELIGIBILITY
) {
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
