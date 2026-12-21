package dev.safekin.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Outcome
import dev.safekin.domain.Category
import dev.safekin.domain.Period
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WatchStorageTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val profile = UUID.randomUUID().toString()
    private val now = Instant.parse("2026-12-08T13:34:18.756Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val period = Period.closed(LocalDate.parse("2026-12-09"), 35)
    private val binding = WatchBinding(UUID.randomUUID(), "route", "a".repeat(64), "b".repeat(64))
    private val first =
        Mark(binding.pairingId, UUID.randomUUID(), 1, now.minusSeconds(400), ZoneOffset.ofHours(-5))

    private suspend fun open() = Vault.open(app, clock, ZoneOffset.UTC, profile)

    @Test
    fun simultaneousRetriesAndDeletionNeverRecreateTheSameMark() = runBlocking {
        open().use { vault ->
            vault.preferences(emptySet(), false, false, null, null)
            vault.bindWatch(binding)
            val version = vault.profile().revision
            val results = List(6) { async { vault.acceptMark(binding, first) } }.awaitAll()
            assertTrue(results.all { it.outcome == Outcome.STORED })
            assertEquals(version + 1, vault.profile().revision)
            assertEquals(
                Outcome.CONFLICT,
                vault.acceptMark(binding, first.copy(occurredAt = now)).outcome
            )
            assertEquals(
                Outcome.CONFLICT,
                vault.acceptMark(binding, first.copy(sequence = 3)).outcome
            )
            assertEquals(
                Outcome.UNAUTHORIZED,
                vault.acceptMark(binding.copy(route = "wrong"), first).outcome
            )
            assertEquals(
                Outcome.UNAUTHORIZED,
                vault.acceptMark(binding, first.copy(pairingId = UUID.randomUUID())).outcome
            )
        }
        open().use { vault ->
            val mark = vault.journal(dev.safekin.domain.JournalQuery(period)).marks.single()
            assertEquals(first.occurredAt, mark.at)
            assertEquals(now, mark.receivedAt)
            assertEquals(first.offset, mark.offset)
            assertEquals(Outcome.STORED, vault.acceptMark(binding, first).outcome)
            vault.remove(Category.MARKS, first.id)
            assertEquals(Outcome.REMOVED, vault.acceptMark(binding, first).outcome)
            assertTrue(vault.journal(dev.safekin.domain.JournalQuery(period)).marks.isEmpty())
            val second = first.copy(id = UUID.randomUUID(), sequence = 2)
            assertEquals(Outcome.STORED, vault.acceptMark(binding, second).outcome)
            assertEquals(Outcome.CONFLICT, vault.acceptMark(binding, first).outcome)
            vault.unbindWatch(binding.pairingId)
            assertEquals(Outcome.UNAUTHORIZED, vault.acceptMark(binding, second).outcome)
            assertEquals(
                second.id,
                vault.journal(dev.safekin.domain.JournalQuery(period)).marks.single().id
            )
            vault.bindWatch(binding.copy(pairingId = UUID.randomUUID()))
            assertEquals(Outcome.UNAUTHORIZED, vault.acceptMark(binding, first).outcome)
            vault.erase()
            assertNull(vault.watchBinding())
            assertTrue(vault.journal(dev.safekin.domain.JournalQuery(period)).marks.isEmpty())
        }
    }

    @Test
    fun expiryRetiresSequenceWithoutSavingOldContent() = runBlocking {
        open().use { vault ->
            vault.preferences(emptySet(), false, false, null, null)
            vault.setRetention(Category.MARKS, 1)
            vault.bindWatch(binding)
            val stale = first.copy(occurredAt = now.minusSeconds(80 * 86400))
            assertEquals(Outcome.REMOVED, vault.acceptMark(binding, stale).outcome)
            assertEquals(Outcome.REMOVED, vault.acceptMark(binding, stale).outcome)
            assertEquals(
                Outcome.STORED,
                vault.acceptMark(binding, first.copy(id = UUID.randomUUID(), sequence = 2)).outcome
            )
        }
    }
}
