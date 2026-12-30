package dev.safekin.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.database.Vault
import dev.safekin.database.cursor
import dev.safekin.database.inputs
import dev.safekin.domain.Access
import dev.safekin.domain.Day
import dev.safekin.domain.DeltaPage
import dev.safekin.domain.HealthPort
import dev.safekin.domain.Issue
import dev.safekin.domain.Metric
import dev.safekin.domain.Mutation
import dev.safekin.domain.Period
import dev.safekin.domain.Pulse
import dev.safekin.domain.Reading
import dev.safekin.domain.RecordPage
import dev.safekin.domain.Recording
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Sample
import dev.safekin.domain.Selection
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Stage
import dev.safekin.domain.StepTotal
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Scripted provider failures against real encrypted Room transactions. Never opens Health Connect.
 */
@RunWith(AndroidJUnit4::class)
class ImportRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("America/New_York")
    private val today = LocalDate.of(2026, 12, 8)
    private val day = today.minusDays(1)
    private val at = day.atTime(8, 0).atZone(zone).toInstant()
    private val clock = Clock.fixed(today.atTime(12, 0).atZone(zone).toInstant(), zone)
    private val profile = UUID.randomUUID().toString()
    private val heart = Metric.HEART
    private val steps = Metric.STEPS
    private val provider = Script()

    private inner class Script : HealthPort {
        var permissions = Access(true, setOf(heart, steps))
        val captures = mutableListOf<Metric>()
        val pages = mutableListOf<String?>()
        val tokens = mutableListOf<String>()
        val days = mutableListOf<LocalDate>()
        var scan: (String?) -> RecordPage = { RecordPage(emptyList(), null) }
        var change: (String) -> DeltaPage = { DeltaPage(emptyList(), "next", false) }
        var aggregate: (LocalDate) -> StepTotal = { StepTotal(3200L, setOf("fiction")) }

        override suspend fun access() = permissions

        override suspend fun capture(metric: Metric): String {
            captures.add(metric)
            return "checkpoint-${captures.size}"
        }

        override suspend fun records(
            metric: Metric,
            from: Instant,
            until: Instant,
            page: String?
        ): RecordPage {
            check(from <= at && until == clock.instant())
            pages.add(page)
            return scan(page)
        }

        override suspend fun changes(metric: Metric, token: String): DeltaPage {
            tokens.add(token)
            return change(token)
        }

        override suspend fun combinedSteps(day: LocalDate, zone: ZoneId): StepTotal {
            days.add(day)
            return aggregate(day)
        }
    }

    private suspend fun open() = Vault.open(context, clock, zone, profile)

    private suspend fun Vault.setup(
        metric: Metric = heart,
        earlier: Boolean = false,
        background: Boolean = false
    ) = preferences(setOf(metric), earlier, background, null, null)

    private suspend fun Vault.runImport(
        metric: Metric = heart,
        background: Boolean = false,
        depth: Int = 2
    ) = Refresh(this, provider, clock).run(metric, background, false, depth)

    private suspend fun Vault.summary(metric: Metric = heart, date: LocalDate = day): Day {
        val period = Period(date, date)
        return history(period).series(metric, period).single()
    }

    @Test
    fun separateAndroidGrantFromOptInAndApplyPointCorrectionsAcrossMidnight() = runBlocking {
        val oxygen = Metric.OXYGEN
        val origin = Source("synthetic", Recording.AUTOMATIC, "Example")
        val midnight = today.atStartOfDay(zone).toInstant()
        fun point(time: Instant, value: Double) = Reading(
            "oxygen",
            oxygen,
            origin,
            time,
            time,
            samples = listOf(Sample(time, value))
        )
        provider.permissions = Access(true, setOf(oxygen, steps, Metric.STEP_CADENCE))
        provider.scan = { RecordPage(listOf(point(midnight.minusSeconds(1), 97.25)), null) }
        open().use { vault ->
            vault.setup(steps)
            assertEquals(RefreshStatus.DENIED, vault.runImport(Metric.STEP_CADENCE))
            assertEquals(RefreshStatus.DENIED, vault.runImport(oxygen))
            assertTrue(provider.captures.isEmpty())
            vault.setup(oxygen)
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(oxygen))
            assertEquals(97.25, vault.summary(oxygen).readings.single().median)
            val plan = Selection(Period(day, today), metrics = setOf(oxygen), detail = true)
            vault.saveSelection(plan, vault.profile().revision)
            val corrected = point(midnight, 96.5)
            provider.change =
                {
                    DeltaPage(
                        listOf(Mutation.Put(corrected), Mutation.Put(corrected)),
                        "corrected",
                        false
                    )
                }
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(oxygen))
            assertNull(vault.profile().saved)
            assertEquals(Issue.MISSING, vault.summary(oxygen).reason)
            assertEquals(Issue.PROVISIONAL, vault.summary(oxygen, today).reason)
            assertEquals(listOf(corrected), vault.visit(plan, true).observations)
            provider.change = { DeltaPage(listOf(Mutation.Remove(corrected.id)), "deleted", false) }
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(oxygen))
            assertNull(vault.cursor(oxygen).state.latest)
            assertTrue(vault.visit(plan, true).observations.isEmpty())
            assertEquals(Issue.MISSING, vault.summary(oxygen, today).reason)
        }
    }

    @Test
    fun missingFeatureAndPermissionStopReadsBeforeScanning() = runBlocking {
        val metric = Metric.SKIN_TEMPERATURE
        open().use { vault ->
            vault.setup(metric)
            provider.permissions = Access(true, unsupported = setOf(metric))
            assertEquals(RefreshStatus.UNAVAILABLE, vault.runImport(metric))
            provider.permissions = Access(true)
            assertEquals(RefreshStatus.DENIED, vault.runImport(metric))
            assertTrue(provider.pages.isEmpty() && provider.captures.isEmpty())
        }
    }

    @Test
    fun lateStagesUpdateAnExistingSessionAndDisappearWithAnIdOnlyDeletion() = runBlocking {
        val metric = Metric.SLEEP
        val night = Reading(
            "night",
            metric,
            Source("synthetic", Recording.AUTOMATIC),
            at.minusSeconds(9 * 3600),
            at
        )
        val revised = night.copy(stages = listOf(Stage(at.minusSeconds(2100), at, SleepPhase.REM)))
        val plan = Selection(Period(day, day), metrics = setOf(metric), stageSummary = true)
        provider.permissions = Access(true, setOf(metric))
        provider.scan = { RecordPage(listOf(night), null) }
        open().use { vault ->
            vault.setup(metric)
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(metric))
            assertEquals("NO_STAGES", vault.summary(metric).sleepDetail?.status)
            vault.saveSelection(plan, vault.profile().revision)
            provider.change = { DeltaPage(listOf(Mutation.Put(revised)), "revised", false) }
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(metric))
            assertNull(vault.profile().saved)
            val visit = vault.visit(plan, true)
            assertTrue(visit.observations.isEmpty())
            assertEquals(revised.stageSummary, visit.days.single().sleepDetail)
            assertEquals(32400L, visit.days.single().total)
            assertEquals(2100L, visit.days.single().sleepDetail?.seconds?.get(SleepPhase.REM))
            provider.change = { DeltaPage(listOf(Mutation.Remove(night.id)), "gone", false) }
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(metric))
            assertNull(vault.summary(metric).sleepDetail)
            assertNull(vault.summary(metric).total)
        }
    }

    private fun pulse(id: String = "alpha", bpm: Long = 76L, time: Instant = at) = Reading(
        id,
        heart,
        Source("fiction", Recording.AUTOMATIC),
        time,
        time.plusSeconds(10),
        pulses = listOf(Pulse(time, bpm))
    )

    @Test
    fun failedPageResumesFromItsCommittedCursorThenReplaysChangesOnce() = runBlocking {
        provider.scan = { page ->
            if (page != null) throw IOException("Synthetic interruption")
            RecordPage(listOf(pulse()), "page-two")
        }
        open().use { vault ->
            vault.setup()
            assertEquals(RefreshStatus.FAILED, vault.runImport())
            assertEquals("page-two", vault.cursor(heart).nextPage)
            assertEquals("checkpoint-1", vault.cursor(heart).token)
            assertEquals(Issue.PENDING, vault.summary().reason)
            assertTrue(provider.tokens.isEmpty())
        }
        provider.scan = { page ->
            check(page == "page-two")
            RecordPage(listOf(pulse("beta", 70L, at.plusSeconds(60))), null)
        }
        provider.change = { token ->
            if (token == "checkpoint-1") {
                DeltaPage(listOf(Mutation.Put(pulse(bpm = 82L))), "delta-two", true)
            } else {
                DeltaPage(listOf(Mutation.Remove("beta")), "after", false)
            }
        }
        open().use { vault ->
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            assertEquals(listOf(null, "page-two", "page-two"), provider.pages)
            assertEquals(listOf("checkpoint-1", "delta-two"), provider.tokens)
            assertEquals("after", vault.cursor(heart).token)
            assertNull(vault.cursor(heart).scan)
            val stats = vault.summary().heart.single()
            assertEquals(1, stats.count)
            assertEquals(82.0, stats.median, 0.0)
        }
    }

    @Test
    fun invalidPageIsReplacedWithANewSnapshotAndChangesToken() = runBlocking {
        provider.scan = { page ->
            when {
                page != null -> throw IllegalArgumentException("Expired page")
                provider.captures.size == 1 -> RecordPage(listOf(pulse()), "invalid")
                else -> RecordPage(listOf(pulse("replacement", 81L)), null)
            }
        }
        open().use { vault ->
            vault.setup()
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            assertEquals(listOf(null, "invalid", null), provider.pages)
            assertEquals(listOf("checkpoint-2"), provider.tokens)
            assertEquals(listOf("replacement"), vault.inputs(heart, day)!!.inputs.map { it.id })
            assertEquals(81.0, vault.summary().heart.single().median, 0.0)
        }
    }

    @Test
    fun revokedPermissionBetweenProviderReadAndCommitDiscardsThePage() = runBlocking {
        provider.scan = {
            provider.permissions = Access(true, setOf(steps))
            RecordPage(listOf(pulse()), null)
        }
        open().use { vault ->
            vault.setup()
            assertEquals(RefreshStatus.DENIED, vault.runImport())
            assertNull(vault.cursor(heart).token)
            assertTrue(vault.inputs(heart, day)!!.inputs.isEmpty())
            assertTrue(provider.tokens.isEmpty())
            provider.permissions = Access(true, setOf(heart))
            provider.scan = { RecordPage(listOf(pulse()), null) }
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            assertEquals(listOf(heart, heart), provider.captures)
            assertEquals(76.0, vault.summary().heart.single().median, 0.0)
        }
    }

    @Test
    fun revocationDuringStepAggregationNeverPublishesTheReturnedValue() = runBlocking {
        provider.aggregate = {
            provider.permissions = Access(true)
            StepTotal(4570L, setOf("fiction"))
        }
        open().use { vault ->
            vault.setup(steps)
            assertEquals(RefreshStatus.DENIED, vault.runImport(steps, depth = 1))
            assertEquals(listOf(day), provider.days)
            assertNull(vault.summary(steps).total)
            assertNull(vault.cursor(steps).token)
        }
    }

    @Test
    fun expiredTokenRescansBeforeInferringAbsenceAndInvalidatesTheSavedVisit() = runBlocking {
        provider.scan = { RecordPage(listOf(pulse()), null) }
        open().use { vault ->
            vault.setup()
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            val selection = Selection(Period(day, day), question = "Fictional example")
            vault.saveSelection(selection, vault.profile().revision)
            provider.change = { token ->
                if (token == "next") {
                    DeltaPage(emptyList(), "", false, expired = true)
                } else {
                    DeltaPage(emptyList(), "healed", false)
                }
            }
            provider.scan = { throw IOException("No proof of deletion") }
            assertEquals(RefreshStatus.FAILED, vault.runImport())
            assertEquals(1, vault.inputs(heart, day)!!.inputs.size)
            assertNull(vault.profile().saved)
            provider.scan = { RecordPage(emptyList(), null) }
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            assertTrue(vault.inputs(heart, day)!!.inputs.isEmpty())
            assertTrue(vault.summary().heart.isEmpty())
            assertEquals("healed", vault.cursor(heart).token)
        }
    }

    @Test
    fun ordinaryBackgroundStepsReadTodayAndChangedDaysWhileRepairRechecksPriority() = runBlocking {
        provider.permissions =
            Access(true, setOf(steps), backgroundSupported = true, background = true)
        open().use { vault ->
            vault.setup(steps, background = true)
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(steps, depth = 35))
            assertEquals(30, provider.days.size)
            provider.days.clear()
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(steps, true, 35))
            assertEquals(listOf(today), provider.days)

            // A late correction can concern an older day, even after several quiet refreshes.
            val record =
                Reading(
                    "late",
                    steps,
                    Source("fiction", Recording.AUTOMATIC),
                    at,
                    at.plusSeconds(60),
                    steps = 100
                )
            provider.change = { DeltaPage(listOf(Mutation.Put(record)), "late-change", false) }
            provider.aggregate = { StepTotal(4570L, setOf("fiction")) }
            provider.days.clear()
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(steps, true, 35))
            assertEquals(setOf(day, today), provider.days.toSet())
            assertEquals(4570L, vault.summary(steps).total)

            provider.change = { DeltaPage(listOf(Mutation.Remove("late")), "gone", false) }
            provider.aggregate = { StepTotal(null, emptySet()) }
            provider.days.clear()
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(steps, true, 35))
            assertEquals(setOf(day, today), provider.days.toSet())
            assertEquals(Issue.MISSING, vault.summary(steps).reason)
            assertNull(vault.summary(steps).total)

            provider.change = { DeltaPage(emptyList(), "nothing", false) }
            provider.aggregate = { StepTotal(2100L, setOf("changed-priority")) }
            provider.days.clear()
            assertEquals(
                RefreshStatus.COMPLETE,
                Refresh(vault, provider, clock).run(steps, background = true, reconcile = true)
            )
            assertEquals(30, provider.days.size)
            assertEquals(2100L, vault.summary(steps).total)
        }
    }

    @Test
    fun aBackgroundDeltaClosesYesterdayAfterAnOvernightRestart() = runBlocking {
        provider.permissions =
            Access(true, setOf(steps), backgroundSupported = true, background = true)
        open().use { vault ->
            vault.setup(steps, background = true)
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(steps))
            assertEquals(Issue.PROVISIONAL, vault.summary(steps, today).reason)
        }
        val tomorrow = today.plusDays(1)
        val later = Clock.fixed(tomorrow.atStartOfDay(zone).plusHours(2).toInstant(), zone)
        provider.days.clear()
        Vault.open(context, later, zone, profile).use { vault ->
            val result = Refresh(vault, provider, later).run(steps, background = true, depth = 2)
            assertEquals(RefreshStatus.COMPLETE, result)
            assertEquals(listOf(today, tomorrow), provider.days)
            assertNull(vault.summary(steps, today).reason)
            assertEquals(Issue.PROVISIONAL, vault.summary(steps, tomorrow).reason)
        }
    }

    @Test
    fun losingOnlyBackgroundPermissionRejectsTheDeltaAndKeepsTheLastApprovedValue() = runBlocking {
        provider.permissions =
            Access(true, setOf(heart), backgroundSupported = true, background = true)
        provider.scan = { RecordPage(listOf(pulse()), null) }
        open().use { vault ->
            vault.setup(background = true)
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            provider.change = {
                provider.permissions = provider.permissions.copy(background = false)
                DeltaPage(listOf(Mutation.Put(pulse(bpm = 90))), "late", false)
            }
            assertEquals(RefreshStatus.DENIED, vault.runImport(background = true))
            assertNull(vault.cursor(heart).token)
            assertEquals(76L, vault.inputs(heart, day)!!.inputs.single().pulses.single().bpm)
            provider.change = { DeltaPage(emptyList(), "resumed", false) }
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
        }
    }

    @Test
    fun historyAndBackgroundPermissionsCannotBeInferredFromMetricAccess() = runBlocking {
        open().use { vault ->
            vault.setup(earlier = true)
            assertEquals(RefreshStatus.DENIED, vault.runImport())
            vault.setup(background = true)
            assertEquals(RefreshStatus.DENIED, vault.runImport(background = true))
            provider.permissions = Access(false)
            assertEquals(RefreshStatus.UNAVAILABLE, vault.runImport())
            assertTrue(provider.captures.isEmpty())
            assertTrue(provider.pages.isEmpty())
            provider.permissions =
                Access(true, setOf(heart), backgroundSupported = true, background = true)
            assertEquals(RefreshStatus.COMPLETE, vault.runImport(background = true))
            assertEquals(listOf(heart), provider.captures)
        }
    }

    @Test
    fun unknownIdForcesOneRepairAndARepeatingGapStopsInsteadOfLooping() = runBlocking {
        provider.change = { DeltaPage(listOf(Mutation.Remove("unknown")), "after-gap", false) }
        open().use { vault ->
            vault.setup()
            assertEquals(RefreshStatus.NEEDS_REPAIR, vault.runImport())
            assertEquals(listOf(heart, heart), provider.captures)
            assertNull(vault.cursor(heart).token)
            assertTrue(vault.summary().heart.isEmpty())
        }
    }

    @Test
    fun cancellationPropagatesAndANewProcessCanCompleteTheImport() = runBlocking {
        provider.scan = { throw CancellationException("Synthetic worker stop") }
        open().use { vault ->
            vault.setup()
            assertTrue(runCatching { vault.runImport() }.exceptionOrNull() is CancellationException)
            assertEquals(RefreshStatus.RUNNING, vault.cursor(heart).state.status)
            assertTrue(vault.inputs(heart, day)!!.inputs.isEmpty())
        }
        provider.scan = { RecordPage(listOf(pulse()), null) }
        open().use { vault ->
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            assertEquals(1, vault.summary().heart.single().count)
        }
    }

    @Test
    fun aSecondRejectedContinuationRequiresRepairWithoutReadingForever() = runBlocking {
        provider.scan = { page ->
            if (page != null) throw IllegalArgumentException("Invalid continuation")
            RecordPage(listOf(pulse()), "invalid")
        }
        open().use { vault ->
            vault.setup()
            assertEquals(RefreshStatus.NEEDS_REPAIR, vault.runImport())
            assertEquals(listOf(null, "invalid", null, "invalid"), provider.pages)
            assertEquals(2, provider.captures.size)
            assertTrue(provider.tokens.isEmpty())
            assertNull(vault.cursor(heart).nextPage)
            assertNull(vault.cursor(heart).token)
            assertEquals(Issue.PENDING, vault.summary().reason)
        }
    }

    @Test
    fun losingPermissionDuringDeltaDeliveryDoesNotCommitTheReplacement() = runBlocking {
        provider.scan = { RecordPage(listOf(pulse()), null) }
        open().use { vault ->
            vault.setup()
            assertEquals(RefreshStatus.COMPLETE, vault.runImport())
            provider.change = {
                provider.permissions = Access(true, setOf(steps))
                DeltaPage(listOf(Mutation.Put(pulse(bpm = 88))), "new-token", false)
            }
            assertEquals(RefreshStatus.DENIED, vault.runImport())
            assertNull(vault.cursor(heart).token)
            assertEquals(76.0, vault.summary().heart.single().median, 0.0)
            assertEquals(76L, vault.inputs(heart, day)!!.inputs.single().pulses.single().bpm)
        }
    }
}
