package dev.safekin.database

import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.domain.Category
import dev.safekin.domain.CheckIn
import dev.safekin.domain.Cuff
import dev.safekin.domain.CuffMethod
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import dev.safekin.domain.Selection
import dev.safekin.domain.Template
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JournalPagingTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("America/New_York")
    private val day = LocalDate.of(2026, 12, 7)
    private val at = day.atTime(9, 0).atZone(zone).toInstant()
    private val clock = Clock.fixed(at.plusSeconds(7200), zone)
    private val period = Period(day, day)
    private val profile = UUID.randomUUID().toString()

    private suspend fun open() = Vault.open(app, clock, zone, profile)

    @Test
    fun largeJournalCanReopenBrowseAndChooseOnlySpecificNotes() = runBlocking {
        val size = 1003
        open().use { vault ->
            vault.db.withTransaction {
                // Identical IDs in distinct categories and equal timestamps must stay distinct.
                for (i in 0 until size) {
                    val key = UUID(0, i.toLong()).toString()
                    val instant = at.plusNanos((i / 2).toLong()).toString()
                    val date = day.toEpochDay()
                    vault.dao.save(
                        NoteRow(key, date, instant, -18000, at.toString(), "Fictional row $i")
                    )
                    vault.dao.save(
                        CuffRow(key, date, instant, -18000, 123, 77, CuffMethod.UPPER_ARM)
                    )
                    vault.dao.add(MomentRow(key, date, instant, -18000))
                }
                vault.changed(vault.profile())
            }
        }
        open().use { vault ->
            val overview = vault.history(Period.closed(day.plusDays(1), 365))
            assertTrue(overview.notes.isEmpty() && overview.cuffs.isEmpty())
            val first = vault.journal(JournalQuery(null))
            assertEquals(2 * size, first.entryCount)
            assertEquals(size, first.markCount)
            assertEquals(10, first.entries.size)
            assertEquals(5, first.marks.size)
            assertTrue(first.entries[0] is Note)
            assertTrue(first.entries[1] is Cuff)
            assertEquals(first.entries[0].id, first.entries[1].id)
            val next = vault.journal(JournalQuery(period, 1, 1))
            val both = first.entries + next.entries
            assertEquals(20, both.map { it.id to (it is Note) }.toSet().size)
            assertTrue(both.zipWithNext().all { (a, b) -> a.at >= b.at })
            assertEquals(10, (first.marks + next.marks).map { it.id }.toSet().size)
            val last = vault.journal(JournalQuery(null, Int.MAX_VALUE, Int.MAX_VALUE))
            assertEquals(200, last.entryPage)
            assertEquals(6, last.entries.size)
            assertEquals(3, last.marks.size)
            assertEquals(at, last.entries.last().at)
            val picker = vault.journal(JournalQuery(period, 100, notesOnly = true))
            assertEquals(3, picker.entries.size)
            assertTrue(picker.entries.all { it is Note })
            assertEquals(0, picker.markCount)
            assertTrue(picker.marks.isEmpty())
            val ids = setOf(first.entries.first().id, picker.entries.last().id)
            val plan = Selection(period, Template.SYMPTOMS, noteIds = ids)
            val preview = vault.visit(plan, true)
            assertEquals(ids, preview.notes.map { it.id }.toSet())
            assertTrue(preview.cuffs.isEmpty())
            assertTrue(
                runCatching { vault.visit(plan.copy(includeCuff = true), true) }.exceptionOrNull()
                    is SelectionTooLarge
            )
            assertTrue(
                runCatching {
                    vault.visit(
                        plan.copy(noteIds = (0..1000).map { UUID(0, it.toLong()) }.toSet()),
                        true
                    )
                }
                    .exceptionOrNull() is SelectionTooLarge
            )
            vault.remove(Category.JOURNAL, picker.entries.last().id)
            assertTrue(runCatching { vault.visit(plan, true) }.exceptionOrNull() is StaleSelection)
            assertTrue(
                runCatching { vault.ensureCurrent(preview) }.exceptionOrNull() is StaleSelection
            )
            assertEquals(2 * size - 1, vault.journal(JournalQuery(null)).entryCount)
        }
    }

    @Test
    fun exactDatesAndIndependentCutoffsApplyBeforePagingOrSelecting() = runBlocking {
        val date = day.minusYears(2)
        val old = date.atStartOfDay(zone).toInstant()
        val note = Note(old, ZoneOffset.ofHours(-5), at, "Older fictional note")
        val recent = Note(at, ZoneOffset.ofHours(-5), at, "Recent fictional note")
        val range = Period(date, date)
        val selection = Selection(range, Template.SYMPTOMS, noteIds = setOf(note.id))
        open().use { vault ->
            vault.note(note)
            vault.note(recent)
            vault.cuff(Cuff(old, note.offset, 128, 79, CuffMethod.UPPER_ARM))
            vault.addMoment(CheckIn(UUID.randomUUID(), old, note.offset))
            assertEquals(listOf(recent), vault.journal(JournalQuery(period)).entries)
            assertEquals(3, vault.journal(JournalQuery(null)).entryCount)
            assertEquals(listOf(note), vault.journal(JournalQuery(range, notesOnly = true)).entries)
            assertEquals(listOf(note), vault.visit(selection, true).notes)
            assertTrue(
                runCatching { vault.visit(selection.copy(period = period), true) }.exceptionOrNull()
                    is StaleSelection
            )
            vault.setRetention(Category.JOURNAL, 1)
            val older = vault.journal(JournalQuery(range))
            assertTrue(older.entries.single() is Cuff)
            assertEquals(1, older.markCount)
            assertTrue(
                runCatching { vault.visit(selection, true) }.exceptionOrNull() is StaleSelection
            )
            vault.setRetention(Category.MARKS, 1)
            assertEquals(0, vault.journal(JournalQuery(null)).markCount)
            assertEquals(2, vault.journal(JournalQuery(null)).entryCount)
        }
    }
}
