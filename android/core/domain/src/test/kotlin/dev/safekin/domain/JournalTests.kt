package dev.safekin.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalTests {
    @Test
    fun browsingAllDatesNeverBecomesAnUnboundedReportQuery() {
        val period = Period.closed(LocalDate.of(2026, 12, 8), 35)
        assertNull(JournalQuery(null).period)
        assertTrue(JournalQuery(period, notesOnly = true).notesOnly)
        assertThrows(IllegalArgumentException::class.java) { JournalQuery(null, notesOnly = true) }
        assertThrows(IllegalArgumentException::class.java) {
            JournalQuery(period, markPage = 1, notesOnly = true)
        }
        assertThrows(IllegalArgumentException::class.java) { JournalQuery(null, entryPage = -1) }
        assertThrows(IllegalArgumentException::class.java) { JournalQuery(null, markPage = -1) }
    }

    @Test
    fun journalTimeFollowsTheEventEvenWhenEnteredLater() {
        val event = Instant.parse("2026-11-01T05:45:00Z")
        val at = event.plusSeconds(3600)
        val note = Note(event, ZoneOffset.ofHours(-4), at, "Sample")
        val cuff = Cuff(at, ZoneOffset.ofHours(-5), 122, 77, CuffMethod.UPPER_ARM)
        val mark = CheckIn(UUID.randomUUID(), event, note.offset, at)
        val page = JournalPage(7, listOf(cuff, note), listOf(mark), 2, 1, 0, 0)
        assertEquals(listOf(at, event), page.entries.map { it.at })
        assertEquals(event, page.marks.single().at)
        assertEquals(at, page.marks.single().receivedAt)
        assertNotEquals(note.offset, cuff.offset)
    }
}
