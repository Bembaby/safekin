package dev.safekin.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.domain.Category
import dev.safekin.domain.Issue
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.Metric
import dev.safekin.domain.Mutation
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import dev.safekin.domain.Pulse
import dev.safekin.domain.Reading
import dev.safekin.domain.Recording
import dev.safekin.domain.Selection
import dev.safekin.domain.Source
import dev.safekin.domain.heart
import java.io.File
import java.security.KeyStore
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultTests {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("America/New_York")
    private val date = LocalDate.of(2026, 12, 2)
    private val start = date.atStartOfDay(zone).toInstant()
    private val clock = Clock.fixed(date.plusDays(6).atStartOfDay(zone).toInstant(), zone)
    private val period = Period.closed(date.plusDays(6), 35)
    private val profile = UUID.randomUUID().toString()
    private val reading =
        Reading(
            "one",
            Metric.HEART,
            Source("source", Recording.AUTOMATIC),
            start,
            start.plusSeconds(121),
            pulses = List(100) { Pulse(start.plusSeconds(it.toLong()), (70 + it % 7).toLong()) }
        )

    private suspend fun open() = Vault.open(app, clock, zone, profile)

    @Test
    fun encryptedReopenAndKeyLoss() = runBlocking {
        val text = "Fictional walk before lunch"
        open().use { vault ->
            vault.note(Note(start, ZoneOffset.UTC, start, text))
            val revision = vault.profile().revision
            vault.saveSelection(Selection(period, question = "Example question"), revision)
            assertEquals(
                "ok",
                vault.db.openHelper.writableDatabase.query("PRAGMA integrity_check").use {
                    it.moveToFirst()
                    it.getString(0)
                }
            )
            assertEquals(
                1,
                vault.db.openHelper.writableDatabase.query("PRAGMA foreign_keys").use {
                    it.moveToFirst()
                    it.getInt(0)
                }
            )
        }
        val dbFile = app.getDatabasePath("safekin-$profile.db")
        val bytes = dbFile.readBytes()
        assertTrue(bytes.size > 4096)
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains(text))
        assertFalse(String(bytes, Charsets.ISO_8859_1).startsWith("SQLite format"))
        open().use { vault ->
            val selection = requireNotNull(vault.profile().saved)
            assertEquals("Example question", selection.question)
            assertEquals(
                text,
                vault.journal(JournalQuery(period)).entries.filterIsInstance<Note>().single().text
            )
            assertTrue(vault.visit(selection, true).notes.isEmpty())
        }
        Vault.open(app, clock, zone, UUID.randomUUID().toString()).use {
            assertTrue(it.journal(JournalQuery(period)).entries.filterIsInstance<Note>().isEmpty())
        }
        val key = File(app.noBackupFilesDir, "$profile.vault")
        val wrapped = key.readBytes()
        key.writeBytes(wrapped.apply { this[20] = (this[20].toInt() xor 1).toByte() })
        assertTrue(runCatching { open().close() }.isFailure)
        assertTrue(dbFile.exists())
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.deleteEntry("safekin.vault.v1.$profile")
        assertTrue(runCatching { open().close() }.isFailure)
        assertTrue(dbFile.exists())
    }

    @Test
    fun receiptPageAndDeletionRace() = runBlocking {
        open().use { vault ->
            vault.preferences(Metric.entries.toSet(), true, false, null, null)
            val token = vault.scan(Metric.HEART, period.first, "token", clock.instant(), false)
            val invalid = reading.copy(metric = Metric.STEPS, pulses = emptyList(), steps = 200)
            assertTrue(
                runCatching {
                    vault.commit(token, listOf(Mutation.Put(reading), Mutation.Put(invalid)))
                }
                    .isFailure
            )
            assertEquals(token, vault.cursor(Metric.HEART))
            assertNull(vault.dao.find(STORE, Metric.HEART, "one"))
            var cursor = vault.commit(token, listOf(Mutation.Put(reading)))
            val original = requireNotNull(vault.inputs(Metric.HEART, date))
            val summary = heart(date, original.inputs, zone, date.plusDays(1))
            assertTrue(vault.save(original, summary))
            assertEquals(100, summary.heart.single().count)
            val version = vault.profile().revision
            cursor = vault.commit(cursor, listOf(Mutation.Put(reading)), nextToken = "two")
            assertEquals(version, vault.profile().revision)
            val replacement = reading.copy(pulses = reading.pulses.take(98))
            cursor = vault.commit(cursor, listOf(Mutation.Put(replacement)), nextToken = "three")
            assertFalse(vault.save(original, summary))
            val latest = requireNotNull(vault.inputs(Metric.HEART, date))
            assertEquals(98, latest.inputs.single().pulses.size)
            val updated = heart(date, latest.inputs, zone, date.plusDays(1))
            assertTrue(vault.save(latest, updated))
            vault.saveSelection(Selection(period), vault.profile().revision)
            vault.commit(cursor, listOf(Mutation.Remove("one")), nextToken = "four")
            assertNull(vault.cursor(Metric.HEART).state.latest)
            assertNull(vault.profile().saved)
            assertFalse(vault.save(latest, updated))
            assertEquals(Issue.PENDING, vault.history(period).days.single().reason)
            assertTrue(requireNotNull(vault.inputs(Metric.HEART, date)).inputs.isEmpty())
        }
    }

    @Test
    fun reopenRepairsAStaleCheckpoint() = runBlocking {
        open().use { vault ->
            vault.preferences(setOf(Metric.HEART), true, false, null, null)
            vault.dao.save(CheckpointRow(STORE, Metric.HEART, latest = start.toString()))
            vault.saveSelection(Selection(period), vault.profile().revision)
        }
        open().use { vault ->
            assertNull(vault.cursor(Metric.HEART).state.latest)
            assertNull(vault.profile().saved)
        }
    }

    @Test
    fun latestSurvivesCorrectionToAnEarlierTimeAndDeletion() = runBlocking {
        open().use { vault ->
            val steps = Metric.STEPS
            vault.preferences(setOf(steps), false, false, null, null)
            val first =
                Reading(
                    "initial",
                    steps,
                    Source("writer", Recording.AUTOMATIC),
                    start,
                    start.plusSeconds(20),
                    steps = 10
                )
            val next = first.copy(id = "other", end = first.end.plusMillis(5))
            var cursor = vault.scan(steps, period.first, "before", clock.instant(), false)
            cursor = vault.commit(cursor, listOf(Mutation.Put(next), Mutation.Put(first)))
            assertEquals(next.end, cursor.state.latest)
            cursor =
                vault.commit(cursor, listOf(Mutation.Put(next.copy(end = start.plusSeconds(15)))))
            assertEquals(first.end, cursor.state.latest)
            cursor = vault.commit(cursor, listOf(Mutation.Remove(first.id)))
            assertEquals(start.plusSeconds(15), cursor.state.latest)
            cursor = vault.commit(cursor, listOf(Mutation.Remove(next.id)))
            assertNull(cursor.state.latest)
        }
    }

    @Test
    fun expiryCannotBeUndoneByLongerPolicy() = runBlocking {
        open().use { vault ->
            vault.preferences(setOf(Metric.HEART), true, false, null, null)
            val old = date.minusMonths(2)
            val at = old.atStartOfDay(zone).toInstant()
            val sample =
                reading.copy(start = at, end = at.plusSeconds(3600), pulses = listOf(Pulse(at, 60)))
            var cursor = vault.scan(Metric.HEART, old, "old", clock.instant(), false)
            cursor = vault.commit(cursor, listOf(Mutation.Put(sample)))
            val input = requireNotNull(vault.inputs(Metric.HEART, old))
            assertTrue(vault.save(input, heart(old, input.inputs, zone, date)))
            vault.setRetention(Category.DETAILS, 1)
            assertEquals(60L, vault.history(Period(old, old)).days.single().heart.single().low)
            assertTrue(vault.history(Period(old, old)).days.single().detailExpired)
            vault.setRetention(Category.DETAILS, 12)
            assertTrue(requireNotNull(vault.inputs(Metric.HEART, old)).inputs.isEmpty())
            cursor = vault.cursor(Metric.HEART)
            assertNull(cursor.state.latest)
            vault.commit(cursor, listOf(Mutation.Remove(sample.id)), nextToken = "next")
            assertTrue(vault.history(Period(old, old)).days.single().heart.isEmpty())
        }
    }
}
