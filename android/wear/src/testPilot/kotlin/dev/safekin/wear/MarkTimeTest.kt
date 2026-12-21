package dev.safekin.wear

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MarkTimeTest {
    @Test
    fun preservesTheActualDateSecondsAndOffsetThroughTravel() {
        val instant = Instant.parse("2027-01-02T00:04:02.777Z")
        val clock = Clock.fixed(instant, ZoneOffset.UTC)
        val west = markTime(clock, ZoneId.of("America/Los_Angeles"))
        val east = markTime(clock, ZoneId.of("Asia/Kathmandu"))
        assertEquals(instant, east.toInstant())
        assertEquals(instant, west.toInstant())
        assertEquals(ZoneOffset.ofHoursMinutes(5, 45), east.offset)
        assertNotEquals(west.toLocalDate(), east.toLocalDate())
    }

    @Test
    fun distinguishesBothOccurrencesOfAnAutumnClockTime() {
        val zone = ZoneId.of("America/New_York")
        val instant = Instant.parse("2026-11-01T05:30:00Z")
        val first = markTime(Clock.fixed(instant, ZoneOffset.UTC), zone)
        val second = markTime(Clock.fixed(instant.plusSeconds(3600), ZoneOffset.UTC), zone)
        assertEquals(first.toLocalDateTime(), second.toLocalDateTime())
        assertNotEquals(first.offset, second.offset)
        assertNotEquals(first.toInstant(), second.toInstant())
    }
}
