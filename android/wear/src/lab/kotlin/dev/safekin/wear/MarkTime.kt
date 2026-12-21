package dev.safekin.wear

import java.time.Clock
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

// The fictional phone fixture ends on this closed day.
internal fun markTime(clock: Clock): OffsetDateTime = clock.instant()
    .atZone(ZoneId.of("America/New_York"))
    .with(LocalDate.of(2026, 12, 7))
    .toOffsetDateTime()
