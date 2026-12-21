package dev.safekin.phone

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JournalTimeTest {
    private val zone = ZoneId.of("America/New_York")

    @Test
    fun bothOccurrencesOfTheSameWatchTimeKeepTheirOwnInstant() {
        val first = Instant.parse("2026-11-01T05:30:16.123Z")
        val second = first.plusSeconds(3600)
        for (instant in listOf(first, second)) {
            val mark = instant.atZone(zone)
            val form = JournalTime("2026-11-01 01:30:16", mark)
            assertEquals(2, form.offsets.size)
            assertEquals(mark.offset, form.initialOffset)
            assertEquals(instant, form.instant(form.initialOffset))
        }
        val edited = JournalTime("2026-11-01 01:30:16", second.atZone(zone))
        assertEquals(Instant.parse("2026-11-01T05:30:16Z"), edited.instant(ZoneOffset.ofHours(-4)))
    }

    @Test
    fun editedNotesUseTheProfileZoneAndRejectSkippedTimesOrInvalidOffsets() {
        val mark = Instant.parse("2026-03-08T06:15:41.876Z").atZone(zone)
        val edited = JournalTime("2026-03-08 03:01", mark)
        assertEquals(Instant.parse("2026-03-08T07:01:00Z"), edited.instant(edited.initialOffset))
        assertNull(edited.instant(mark.offset))
        val gap = JournalTime("2026-03-08 02:15:41", mark)
        assertNull(gap.initialOffset)
        assertNull(gap.instant(mark.offset))
        assertNull(JournalTime("invalid", mark).instant(null))
    }
}
