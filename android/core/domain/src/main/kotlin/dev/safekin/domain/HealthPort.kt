package dev.safekin.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Access(
    val available: Boolean,
    val granted: Set<Metric> = emptySet(),
    val historySupported: Boolean = false,
    val history: Boolean = false,
    val backgroundSupported: Boolean = false,
    val background: Boolean = false,
    val unsupported: Set<Metric> = emptySet()
)

sealed interface Mutation {
    data class Put(val reading: Reading) : Mutation

    data class Remove(val id: String) : Mutation
}

data class RecordPage(val items: List<Reading>, val next: String?)

data class DeltaPage(
    val changes: List<Mutation>,
    val nextToken: String,
    val more: Boolean,
    val expired: Boolean = false
)

/** Android permission strings never enter the domain. */
interface HealthPort {
    suspend fun access(): Access

    suspend fun capture(metric: Metric): String

    suspend fun records(metric: Metric, from: Instant, until: Instant, page: String?): RecordPage

    suspend fun changes(metric: Metric, token: String): DeltaPage

    suspend fun combinedSteps(day: LocalDate, zone: ZoneId): StepTotal
}

enum class Category(val title: String, val defaultMonths: Int?) {
    TOTALS("Daily summaries", null),
    DETAILS("Intervals, samples and sleep stages", 12),
    SESSIONS("Sleep sessions", null),
    CUFF("Cuff readings", null),
    JOURNAL("Journal entries", null),
    MARKS("Watch moments", null)
}

data class Retention(val months: Int?, val applied: LocalDate? = null) {
    init {
        require(months == null || months in 1..120)
    }

    fun cutoff(today: LocalDate): LocalDate? =
        listOfNotNull(applied, months?.let { today.minusMonths(it.toLong()) }).maxOrNull()
}

data class LocalProfile(
    val zone: ZoneId,
    val revision: Long,
    val imports: Set<Metric>,
    val appointment: LocalDate?,
    val writer: String?,
    val scenario: Int,
    val history: Boolean,
    val background: Boolean,
    val retention: Map<Category, Retention>,
    val saved: Selection?,
    val onboarded: Boolean
)

data class History(
    val profile: LocalProfile,
    val days: List<Day>,
    val imports: Map<Metric, ImportState>,
    val notes: List<Note>,
    val cuffs: List<Cuff>,
    val sleepWriters: Set<String>
) {
    fun series(metric: Metric, period: Period): List<Day> {
        val byDay = days.filter { it.metric == metric }.associateBy { it.date }
        return period.dates.map { date ->
            byDay[date] ?: Day(date, metric, null, emptySet(), Issue.MISSING)
        }
    }
}
