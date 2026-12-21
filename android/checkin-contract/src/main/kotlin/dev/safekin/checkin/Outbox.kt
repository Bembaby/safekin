package dev.safekin.checkin

import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** Ordered and bounded. Persist the whole next state before displaying a successful change. */
data class Outbox(val pairingId: UUID, val next: Long = 1, val pending: List<Mark> = emptyList()) {
    init {
        require(pairingId.version() == 4 && next > 0 && pending.size <= CAPACITY)
        require(pending.map(Mark::id).distinct().size == pending.size)
        pending.forEachIndexed { index, mark ->
            require(mark.pairingId == pairingId && mark.sequence == next - pending.size + index)
        }
    }

    fun mark(time: Instant, offset: ZoneOffset): Outbox {
        check(pending.size < CAPACITY && next < Long.MAX_VALUE)
        val mark = Mark(pairingId, UUID.randomUUID(), next, time, offset)
        return copy(pending = pending + mark, next = next + 1)
    }

    fun receive(reply: Receipt): Outbox {
        val head = pending.firstOrNull() ?: return this
        if (!reply.matches(head) || reply.outcome !in setOf(Outcome.STORED, Outcome.REMOVED)) {
            return this
        }
        return copy(pending = pending.drop(1))
    }

    companion object {
        const val CAPACITY = 64
    }
}
