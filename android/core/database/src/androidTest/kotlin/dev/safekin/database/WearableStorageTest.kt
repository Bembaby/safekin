package dev.safekin.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.domain.Category
import dev.safekin.domain.Metric
import dev.safekin.domain.Mutation
import dev.safekin.domain.Period
import dev.safekin.domain.Reading
import dev.safekin.domain.Recording
import dev.safekin.domain.Sample
import dev.safekin.domain.Selection
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Stage
import dev.safekin.domain.Template
import dev.safekin.domain.sleep
import dev.safekin.domain.summarizeSamples
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WearableStorageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val profile = UUID.randomUUID().toString()
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 8)
    private val clock = Clock.fixed(today.atStartOfDay(zone).toInstant(), zone)
    private val date = today.minusDays(43)
    private val period = Period(date, date)
    private val at = period.start(zone)
    private val end = at.plusSeconds(7200)
    private val writer = Source("synthetic", Recording.AUTOMATIC, "Sample")
    private val sleep = Reading(
        "session",
        Metric.SLEEP,
        writer,
        at,
        end,
        stages = listOf(
            Stage(at, at.plusSeconds(900), SleepPhase.LIGHT),
            Stage(at.plusSeconds(1200), end, SleepPhase.REM)
        )
    )

    private suspend fun open() = Vault.open(app, clock, zone, profile)

    @Test
    fun migrateEncryptedV2AndReadExistingStagesWithoutExpandingSavedScope() = runBlocking {
        val name = "safekin-$profile.db"
        val (unused, key) = VaultKeys.open(app, profile)
        unused.close()
        val helper = MigrationTestHelper(
            instrumentation,
            VaultDatabase::class.java,
            emptyList(),
            SupportOpenHelperFactory(key)
        )
        val day = date.toEpochDay()
        val saved = """
            {"start":$day,"end":$day,"template":"SLEEP","metrics":["SLEEP"],"cuff":false,
            "notes":[],"question":"","name":"","compare":false,"detail":false}
        """.trimIndent()
        try {
            helper.createDatabase(name, 2).use { sql ->
                val cutoff = today.minusMonths(12).toEpochDay()
                val retention = """{"DETAILS":{"months":"12","cutoff":"$cutoff"}}"""
                sql.execSQL(
                    "INSERT INTO ProfileRow VALUES(1,'Z',4,'SLEEP',NULL,NULL,0,0,0,?,?,1,?)",
                    arrayOf(retention, saved, RULES)
                )
                sql.execSQL("INSERT INTO StoreRow VALUES('primary',1)")
                sql.execSQL("INSERT INTO WriterRow VALUES('primary','synthetic')")
                sql.execSQL(
                    """INSERT INTO RecordRow(id,store,metric,sourceId,writer,device,method,context,start,end,
                    firstDay,lastDay,imported,inputVersion,normalization) VALUES
                    (1,'primary','SLEEP','session','synthetic','Sample','AUTOMATIC','UNKNOWN',?,?,$day,$day,?,1,1)""",
                    arrayOf(at.toString(), end.toString(), end.toString())
                )
                sql.execSQL("INSERT INTO SessionRow VALUES(1,0)")
                sleep.stages.forEachIndexed { index, stage ->
                    sql.execSQL(
                        "INSERT INTO StageRow VALUES(1,?,?,?,?)",
                        arrayOf<Any>(
                            index,
                            stage.start.toString(),
                            stage.end.toString(),
                            stage.type.name
                        )
                    )
                }
                sql.execSQL("INSERT INTO DayRow VALUES('SLEEP|Z|$day','SLEEP','Z',$day,1,0,1,1)")
                sql.execSQL(
                    """INSERT INTO SummaryRow VALUES('SLEEP|Z|$day',7200,'["synthetic|Sample|AUTOMATIC"]',NULL,1,'[]',0,1,1,?,1,1,1)""",
                    arrayOf(end.toString())
                )
            }
        } finally {
            key.fill(0)
        }
        assertFalse(app.getDatabasePath(name).readBytes().decodeToString().contains("synthetic"))
        open().use { vault ->
            val db = vault.db.openHelper.writableDatabase
            assertEquals(3, db.version)
            db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            assertEquals(setOf(Metric.SLEEP), vault.profile().imports)
            val old = requireNotNull(vault.profile().saved)
            assertFalse(old.stageSummary)
            assertNull(vault.visit(old, true).days.single().sleepDetail)
            val updated = vault.visit(old.copy(stageSummary = true), true)
            assertEquals(7200L, updated.days.single().total)
            assertEquals(sleep.stageSummary, updated.days.single().sleepDetail)
            assertTrue(updated.observations.isEmpty())
            val sessionsOnly = vault.visit(old.copy(detail = true), true)
            assertTrue(sessionsOnly.observations.single().stages.isEmpty())
            vault.setRetention(Category.DETAILS, 1)
            val expired = vault.visit(Selection(period, Template.SLEEP, detail = true), true)
            assertTrue(expired.days.single().detailExpired)
            assertEquals(7200L, expired.days.single().total)
            assertNull(expired.days.single().sleepDetail)
            assertTrue(expired.observations.single().stagesExpired)
            assertTrue(expired.observations.single().stages.isEmpty())
        }
    }

    @Test
    fun oldPointsAndIntervalsCannotReturnThroughCorrectionsAfterTheDetailCutoff() = runBlocking {
        val metrics = setOf(Metric.OXYGEN, Metric.DISTANCE)
        open().use { vault ->
            vault.preferences(metrics, true, false, null, null)
            vault.setRetention(Category.DETAILS, 1)
            for (metric in metrics) {
                val stop = if (metric == Metric.OXYGEN) at else end
                val old =
                    Reading("old", metric, writer, at, stop, samples = listOf(Sample(at, 95.0)))
                val scan = vault.scan(metric, date, "first", clock.instant(), false)
                val cursor = vault.commit(scan, listOf(Mutation.Put(old)))
                val corrected = old.copy(samples = listOf(Sample(at, 96.0)))
                vault.commit(cursor, listOf(Mutation.Put(corrected)), nextToken = "changed")
                val inputs = requireNotNull(vault.inputs(metric, date))
                assertTrue(inputs.unavailable)
                assertTrue(inputs.inputs.isEmpty())
            }
            val selection = Selection(period, Template.CUSTOM, metrics, detail = true)
            assertTrue(vault.visit(selection, true).observations.isEmpty())
            vault.setRetention(Category.DETAILS, 12)
            assertTrue(vault.visit(selection, true).observations.isEmpty())
        }
    }

    @Test
    fun sampleGroupsAndStageTotalsSurviveReopenAndExpireAccordingToTheirOwnPolicies() =
        runBlocking {
            val skin = Reading(
                "series",
                Metric.SKIN_TEMPERATURE,
                writer,
                at,
                end,
                samples = listOf(
                    Sample(at, -0.25, qualifier = "WRIST", baselineC = 33.75),
                    Sample(end.minusSeconds(1), 0.5, qualifier = "WRIST", baselineC = 33.75)
                )
            )
            val plan =
                Selection(period, Template.SLEEP, setOf(sleep.metric, skin.metric), detail = true)
            open().use { vault ->
                vault.preferences(plan.metrics, true, false, null, null)
                for (item in listOf(sleep, skin)) {
                    val scan = vault.scan(item.metric, date, "start", clock.instant(), false)
                    val after = vault.commit(scan, listOf(Mutation.Put(item)))
                    val inputs = requireNotNull(vault.inputs(item.metric, date))
                    val day = if (item.metric == Metric.SLEEP) {
                        sleep(date, inputs.inputs, zone, today)
                    } else {
                        summarizeSamples(item.metric, date, inputs.inputs, zone, today)
                    }
                    assertTrue(vault.save(inputs, day))
                    vault.commit(after, listOf(Mutation.Put(item)), nextToken = "replayed")
                    assertTrue(vault.pending(item.metric).isEmpty())
                }
                vault.saveSelection(plan, vault.profile().revision)
            }
            open().use { vault ->
                assertEquals(plan, vault.profile().saved)
                val visit = vault.visit(plan, true)
                assertEquals(listOf(sleep, skin), visit.observations)
                assertEquals(sleep.stageSummary, visit.days.first().sleepDetail)
                val group = visit.days.last().readings.single()
                assertEquals(0.125, group.median)
                assertEquals(33.75, group.source.baselineC)
                assertEquals("WRIST", group.source.qualifier)
                vault.setRetention(Category.DETAILS, 1)
                assertNull(vault.profile().saved)
                val after = vault.visit(plan, true)
                assertTrue(after.days.all { it.detailExpired })
                assertNull(after.days.first().sleepDetail)
                val retained = group.copy(first = null, last = null)
                assertEquals(retained, after.days.last().readings.single())
                val key = "${skin.metric.name}|${zone.id}|${date.toEpochDay()}"
                val stored = vault.dao.summaries(listOf(key)).single()
                assertNull(stored.sampleTimes)
                assertFalse(requireNotNull(stored.sampleGroups).contains(at.toString()))
                assertFalse(requireNotNull(stored.sampleGroups).contains("first"))
                assertTrue(after.observations.single().stagesExpired)
                assertEquals(0, vault.dao.sampleCount(listOf(1L, 2L)))
                assertEquals(0, vault.dao.stageCount(listOf(1L, 2L)))
                vault.setRetention(Category.DETAILS, 12)
                assertTrue(vault.visit(plan, true).observations.single().stagesExpired)
                assertEquals(retained, vault.visit(plan, true).days.last().readings.single())
                vault.setRetention(Category.TOTALS, 1)
                assertTrue(vault.history(period).days.isEmpty())
            }
        }
}
