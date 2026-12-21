package dev.safekin.publisher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.client.DailySource
import dev.safekin.client.TrialException
import dev.safekin.data.HistoryRepository
import dev.safekin.domain.Access
import dev.safekin.domain.DeltaPage
import dev.safekin.domain.HealthPort
import dev.safekin.domain.Metric
import dev.safekin.domain.Reading
import dev.safekin.domain.RecordPage
import dev.safekin.domain.Recording
import dev.safekin.domain.Source
import dev.safekin.domain.StepTotal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Scripted Health Connect answers against the real encrypted store and daily rules. Never opens
 * Health Connect or the network.
 */
@RunWith(AndroidJUnit4::class)
class PhoneStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 12, 8)
    private val first = today.minusDays(7)
    private val clock = Clock.fixed(today.atTime(12, 0).atZone(zone).toInstant(), zone)
    private val writer = Source("dev.safekin.testwriter", Recording.AUTOMATIC)
    private val provider = Script()
    private val history = HistoryRepository(context, clock, provider)
    private val store = PhoneStore(history)

    private inner class Script : HealthPort {
        var permissions = Access(true, setOf(Metric.STEPS, Metric.SLEEP))
        val totals = mutableMapOf<LocalDate, StepTotal>()
        val sessions = mutableListOf<Reading>()
        private var checkpoint = 0

        override suspend fun access() = permissions

        override suspend fun capture(metric: Metric) = "checkpoint-${++checkpoint}"

        override suspend fun records(
            metric: Metric,
            from: Instant,
            until: Instant,
            page: String?
        ): RecordPage {
            val items =
                if (metric == Metric.SLEEP) {
                    sessions.toList()
                } else {
                    totals.keys.map { walk(it) }
                }
            return RecordPage(items.filter { it.end > from && it.start < until }, null)
        }

        override suspend fun changes(metric: Metric, token: String) =
            DeltaPage(emptyList(), "$token-next", false)

        override suspend fun combinedSteps(day: LocalDate, zone: ZoneId) =
            totals[day] ?: StepTotal(null, emptySet())
    }

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Instant =
        LocalDateTime.of(day, java.time.LocalTime.of(hour, minute)).atZone(zone).toInstant()

    /** One stored interval per day. The daily total still comes from the platform aggregate. */
    private fun walk(day: LocalDate) =
        Reading("walk-$day", Metric.STEPS, writer, at(day, 9), at(day, 10), steps = 100)

    private fun night(id: String, start: Instant, end: Instant) =
        Reading(id, Metric.SLEEP, writer, start, end)

    private fun counted(day: LocalDate, count: Long?) {
        provider.totals[day] = StepTotal(count, setOf(writer.writer))
    }

    @Before
    fun emptyStore() = runBlocking<Unit> {
        history.erase()
        for (n in 1..7L) counted(today.minusDays(n), 3_000 + n)
    }

    @Test
    fun importedDaysFollowThePhoneRulesAndAnUnusableDayStaysEmpty() = runBlocking<Unit> {
        val newest = today.minusDays(1)
        counted(newest, 6_100)
        counted(today.minusDays(2), 0)
        counted(today.minusDays(3), null)
        provider.totals[today.minusDays(4)] = StepTotal(4_200, emptySet())
        provider.sessions +=
            listOf(
                night("night-7", at(today.minusDays(2), 23, 10), at(newest, 6, 15)),
                night("overlap-a", at(today.minusDays(3), 23), at(today.minusDays(2), 6)),
                night("overlap-b", at(today.minusDays(2), 5), at(today.minusDays(2), 7)),
                night("night-4", at(today.minusDays(5), 22), at(today.minusDays(4), 5)),
                night("nap-4", at(today.minusDays(4), 14), at(today.minusDays(4), 14, 30))
            )
        store.import(setOf(Metric.STEPS, Metric.SLEEP))

        assertEquals(
            listOf(3_007, 3_006, 3_005, null, null, 0, 6_100),
            store.window("steps", first, 7)
        )
        assertEquals(
            listOf(null, null, null, 7 * 3600 + 1800, null, null, 7 * 3600 + 300),
            store.window("sleep", first, 7)
        )
        val planned = DailySource.plan(store, listOf("steps", "sleep"), first, 7)
        assertEquals(7, planned.size)
        assertTrue(planned.none { it.day() == today.minusDays(3) })
        assertEquals(DailySource.Origin.HEALTH_CONNECT_EMULATOR, store.origin())
    }

    @Test
    fun todayAndDaysBeforeTheOrdinaryReadWindowAreNeverOffered() = runBlocking<Unit> {
        for (n in 0..30L) counted(today.minusDays(n), 2_000 + n)
        store.import(setOf(Metric.STEPS))

        assertNull(store.window("steps", today.minusDays(6), 7).last())
        val month = store.window("steps", today.minusDays(30), 30)
        assertNull(month.first())
        assertEquals(2_029, month[1])
        assertEquals(2_001, month.last())
    }

    @Test
    fun aCategoryThatWasNotChosenIsNeverRead() = runBlocking<Unit> {
        provider.sessions += night("night", at(today.minusDays(2), 23), at(today.minusDays(1), 6))
        store.import(setOf(Metric.STEPS))

        assertTrue(store.window("sleep", first, 7).all { it == null })
        assertEquals(3_001, store.window("steps", first, 7).last())
    }

    @Test
    fun aRevokedCategoryStopsTheReadInsteadOfRepeatingAStoredValue() = runBlocking<Unit> {
        store.import(setOf(Metric.STEPS, Metric.SLEEP))
        provider.permissions = Access(true, setOf(Metric.SLEEP))

        val refused =
            assertThrows(RecordsUnavailable::class.java) {
                store.revised("steps", today.minusDays(1), 1)
            }
        assertTrue(refused.message!!.contains("steps"))
        assertThrows(RecordsUnavailable::class.java) {
            runBlocking { store.import(setOf(Metric.STEPS, Metric.SLEEP)) }
        }
        provider.permissions = Access(false)
        assertThrows(RecordsUnavailable::class.java) {
            store.revised("sleep", today.minusDays(1), 1)
        }
    }

    @Test
    fun aCorrectionReadsTheCurrentValueAndAVanishedDayCannotBecomeZero() = runBlocking<Unit> {
        val day = today.minusDays(1)
        counted(day, 3_210)
        store.import(setOf(Metric.STEPS))
        assertEquals(3_210, store.window("steps", day, 1).single())

        counted(day, 4_570)
        assertEquals(4_570, DailySource.current(store, "steps", day, 1))

        counted(day, null)
        assertNull(store.revised("steps", day, 2))
        assertThrows(TrialException::class.java) { DailySource.current(store, "steps", day, 2) }
    }

    @Test
    fun reviewLinesNameUnitsAndGapsInPlainWords() {
        assertEquals("6,100 steps", describe("steps", 6_100))
        assertEquals("0 steps", describe("steps", 0))
        assertEquals("7 h 5 min sleep", describe("sleep", 25_500))
        assertEquals("Steps: no usable value", describe("steps", null))
        assertEquals("Sleep: no usable value", describe("sleep", null))
    }
}
