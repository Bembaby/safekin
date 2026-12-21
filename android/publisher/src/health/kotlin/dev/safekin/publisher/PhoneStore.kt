package dev.safekin.publisher

import android.content.Context
import dev.safekin.client.DailySource
import dev.safekin.data.HistoryRepository
import dev.safekin.domain.Access
import dev.safekin.domain.LocalHistory
import dev.safekin.domain.Metric
import dev.safekin.domain.Period
import dev.safekin.domain.RefreshStatus
import dev.safekin.healthconnect.HealthConnectPort
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking

/**
 * Daily results from this app's own encrypted store, computed by the same rules as the offline phone.
 * It reads Health Connect only when asked and never writes to it. A day the rules cannot use stays a
 * gap, so a missing, overlapping or unverified day is never sent as a number.
 */
internal class PhoneStore(private val history: LocalHistory) : DailySource {
    suspend fun access(): Access = history.access()

    /** One explicit foreground read of the chosen categories. */
    suspend fun import(metrics: Set<Metric>) {
        require(metrics.isNotEmpty() && metrics.all { it in SHARED })
        history.chooseImports(metrics, extended = false, background = false)
        finished(metrics, history.refresh(reconcile = true))
    }

    override fun origin() = DailySource.Origin.HEALTH_CONNECT_EMULATOR

    override fun window(metric: String, first: LocalDate, days: Int): List<Int?> = runBlocking {
        val kind = kind(metric)
        val period = Period(first, first.plusDays(days - 1L))
        history.read(period).series(kind, period).map { day ->
            day.total?.takeIf { day.usable }?.let(Math::toIntExact)
        }
    }

    /** Reads Health Connect again first, so a correction never repeats a stale stored value. */
    override fun revised(metric: String, day: LocalDate, publishedRevision: Int): Int? =
        runBlocking {
            val kind = kind(metric)
            finished(setOf(kind), history.refresh(metric = kind, reconcile = true))
            window(metric, day, 1).single()
        }

    private fun finished(metrics: Set<Metric>, result: Map<Metric, RefreshStatus>) {
        val failed = metrics.filter { result[it] != RefreshStatus.COMPLETE }
        if (failed.isNotEmpty()) {
            val names = failed.joinToString(" and ") { it.title.lowercase() }
            throw RecordsUnavailable(
                "Health Connect did not finish reading $names. Check access, then read again."
            )
        }
    }

    companion object {
        /** The service contract uses New York days. The store follows it on any emulator zone. */
        val ZONE: ZoneId = ZoneId.of("America/New_York")
        val SHARED = setOf(Metric.STEPS, Metric.SLEEP)

        @Volatile private var opened: PhoneStore? = null

        fun kind(metric: String): Metric = when (metric) {
            "steps" -> Metric.STEPS
            "sleep" -> Metric.SLEEP
            else -> throw IllegalArgumentException()
        }

        fun get(context: Context): PhoneStore = opened ?: synchronized(this) {
            opened ?: run {
                val app = context.applicationContext
                PhoneStore(HistoryRepository(app, Clock.system(ZONE), HealthConnectPort(app)))
                    .also { opened = it }
            }
        }
    }
}
