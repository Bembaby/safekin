package dev.safekin.link

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.safekin.checkin.Contract
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Outcome
import dev.safekin.checkin.Receipt
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MutualLinkTest {
    private val phone = Endpoint("safekin.test.phone")
    private val watch = Endpoint("safekin.test.watch")
    private val outsider = Endpoint("safekin.test.other")
    private var paired = false
    private val marks = mutableListOf<Mark>()

    @Test
    fun applicationBytesRequireMutualTls() = runBlocking {
        val clientPin = watch.replace()
        val serverPin = phone.replace()
        val client = watch.open(true, clientPin, serverPin)
        val server = phone.open(false, serverPin, clientPin)
        val message = "example".toByteArray()
        var reply = byteArrayOf()
        var sent = false
        for (step in 0..6) {
            val part = client.exchange(reply, if (sent) null else message)
            sent = part.sent || sent
            assertTrue("client at $step", part.records.isNotEmpty())
            val received = server.exchange(part.records)
            if (received.content.isNotEmpty()) {
                assertArrayEquals(message, received.content)
                val acknowledgment = server.exchange(byteArrayOf(), byteArrayOf(4))
                assertArrayEquals(
                    byteArrayOf(4),
                    client.exchange(received.records + acknowledgment.records).content
                )
                return@runBlocking
            }
            reply = received.records
            assertTrue("server at $step", reply.isNotEmpty())
        }
        fail("Incomplete handshake")
    }

    @Test
    fun verifiesBothKeysBeforeDisclosingAnEvent() = runBlocking {
        val approved = Pairing(UUID.randomUUID(), "route", phone.replace(), watch.replace())
        val server =
            LinkServer(
                phone,
                object : Receiver {
                    override suspend fun offer(address: String, watchPin: String) =
                        approved.takeIf {
                            it.route == address && it.watch == watchPin
                        }

                    override suspend fun resolve(address: String, pairing: UUID) = approved.takeIf {
                        it.route == address && it.id == pairing
                    }

                    override suspend fun approve(peer: Pairing) {
                        check(peer == approved)
                        paired = true
                    }

                    override suspend fun record(peer: Pairing, event: Mark): Receipt {
                        check(paired && peer == approved)
                        marks.add(event)
                        return event.receipt(Outcome.STORED)
                    }
                }
            )
        val frames = mutableListOf<ByteArray>()
        val route = Route { address, bytes ->
            frames += bytes
            server.handle(address, bytes)
        }
        val client = LinkClient(watch, route)
        val peer = client.discover("route")
        assertEquals(approved, peer)
        assertFalse(paired)
        client.confirm(peer)
        assertTrue(paired)
        val mark =
            Mark(
                peer.id,
                UUID.randomUUID(),
                1,
                Instant.parse("2026-12-07T16:00:00Z"),
                ZoneOffset.UTC
            )
        assertEquals(mark.receipt(Outcome.STORED), client.deliver(peer, mark))
        val payload = Contract.encode(mark)
        assertFalse(frames.any { it.toList().windowed(payload.size).contains(payload.toList()) })
        assertTrue(server.handle("route", frames.last()).isEmpty())
        val other = outsider.replace()
        assertTrue(runCatching { client.deliver(peer.copy(phone = other), mark) }.isFailure)
        assertTrue(
            runCatching { LinkClient(outsider, route).deliver(peer.copy(watch = other), mark) }
                .isFailure
        )
        assertTrue(runCatching { client.deliver(peer.copy(route = "unknown"), mark) }.isFailure)
        assertTrue(
            runCatching { client.deliver(peer, mark.copy(pairingId = UUID.randomUUID())) }.isFailure
        )
        val tamper =
            LinkClient(watch) { address, bytes ->
                server.handle(
                    address,
                    bytes.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
                )
            }
        assertTrue(runCatching { tamper.deliver(peer, mark) }.isFailure)
        assertEquals(listOf(mark), marks)
        phone.forget()
        assertTrue(runCatching { client.deliver(peer, mark) }.isFailure)
        watch.forget()
        outsider.forget()
    }
}
