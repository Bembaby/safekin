package dev.safekin.checkin

import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {
    private val at = Instant.parse("2026-12-07T17:30:52.354Z")
    private val offset = ZoneOffset.ofHoursMinutes(5, 30)
    private val empty = Outbox(UUID.randomUUID())

    @Test
    fun staleAndDuplicateReceiptsAreHarmless() {
        val queue = empty.mark(at, offset).mark(at, offset)
        val (first, second) = queue.pending
        val receipt = first.receipt(Outcome.STORED)
        assertSame(queue, queue.receive(second.receipt(Outcome.STORED)))
        assertSame(queue, queue.receive(receipt.copy(pairingId = UUID.randomUUID())))
        assertSame(queue, queue.receive(receipt.copy(sequence = 2)))
        for (outcome in Outcome.entries - setOf(Outcome.STORED, Outcome.REMOVED)) {
            assertSame(queue, queue.receive(receipt.copy(outcome = outcome)))
        }
        val result = queue.receive(receipt).receive(receipt)
        assertEquals(listOf(second), result.pending)
        val final = result.receive(second.receipt(Outcome.REMOVED))
        assertEquals(3L, final.next)
        assertTrue(final.pending.isEmpty())
        assertSame(final, final.receive(receipt))
    }

    @Test
    fun strictRoundTripAndCorruption() {
        val event = empty.mark(at, offset).pending.single()
        val bytes = Contract.encode(event)
        assertEquals(Contract.MARK_BYTES, bytes.size)
        assertEquals(event, Contract.mark(bytes))
        for (
        corrupt in
        listOf(
            bytes + 1.toByte(),
            bytes.copyOf(6),
            bytes.clone().apply { this[0] = 9 },
            bytes.clone().apply { this[lastIndex] = 4 },
            bytes.clone().apply { this[50] = -1 }
        )
        ) {
            assertTrue(runCatching { Contract.mark(corrupt) }.isFailure)
        }
        for (outcome in Outcome.entries) {
            val receipt = event.receipt(outcome)
            val ack = Contract.encode(receipt)
            assertEquals(Contract.RECEIPT_BYTES, ack.size)
            assertEquals(receipt, Contract.receipt(ack))
            assertTrue(runCatching { Contract.receipt(ack + 0.toByte()) }.isFailure)
            assertTrue(
                runCatching { Contract.receipt(ack.clone().apply { this[lastIndex] = 100 }) }
                    .isFailure
            )
        }
    }

    @Test
    fun neverEvictWhenFull() {
        var box = empty
        repeat(Outbox.CAPACITY) { box = box.mark(at, offset) }
        assertThrows(IllegalStateException::class.java) { box.mark(at, offset) }
        assertThrows(IllegalArgumentException::class.java) {
            box.copy(pending = box.pending.reversed())
        }
        assertEquals(1L, box.pending.first().sequence)
    }
}
