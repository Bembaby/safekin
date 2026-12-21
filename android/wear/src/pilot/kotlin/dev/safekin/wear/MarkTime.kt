package dev.safekin.wear

import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneId

// Resolve the current watch offset on every tap, including after travel or a clock change.
internal fun markTime(clock: Clock, zone: ZoneId = ZoneId.systemDefault()): OffsetDateTime =
    clock.instant().atZone(zone).toOffsetDateTime()
