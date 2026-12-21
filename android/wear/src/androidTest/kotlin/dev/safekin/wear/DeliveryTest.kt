package dev.safekin.wear

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Outbox
import dev.safekin.checkin.Outcome
import dev.safekin.checkin.Receipt
import dev.safekin.link.Destination
import dev.safekin.link.Endpoint
import dev.safekin.link.LinkServer
import dev.safekin.link.Pairing
import dev.safekin.link.Receiver
import dev.safekin.link.Routes
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the production delivery loop and encrypted queue. No real device or network is used. */
@RunWith(AndroidJUnit4::class)
class DeliveryTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = QueueStore(app)
    private val clock = Clock.fixed(Instant.parse("2026-12-07T16:32:01.876Z"), ZoneOffset.UTC)
    private val watch = Endpoint("safekin.test.watch")
    private val phone = Endpoint("safekin.test.phone")
    private val scheduled = mutableListOf<Boolean>()
    private var cancellations = 0
    private var lookups = 0
    private var owned = false
    private var reachable = true
    private var lost = false
    private var disconnectAfterReceipt = false
    private var pause: (suspend () -> Unit)? = null
    private var confirmed = false
    private val received = mutableListOf<Mark>()
    private var outcome = Outcome.STORED
    private lateinit var pair: Pairing
    private val destination = Destination("synthetic-phone", "Example")
    private val scheduler = object : DeliverySchedule {
        override fun enqueue(fresh: Boolean) {
            scheduled.add(fresh)
        }

        override fun cancel() {
            cancellations++
        }
    }

    private val server = LinkServer(
        phone,
        object : Receiver {
            override suspend fun offer(address: String, watchPin: String): Pairing {
                pair = Pairing(UUID.randomUUID(), address, phone.fingerprint(), watchPin)
                return pair
            }

            override suspend fun resolve(address: String, pairing: UUID) = pair.takeIf {
                it.id == pairing && address == it.route
            }

            override suspend fun approve(peer: Pairing) {
                check(peer == pair)
                confirmed = true
            }

            override suspend fun record(peer: Pairing, event: Mark): Receipt {
                check(confirmed && peer == pair)
                received.add(event)
                return event.receipt(outcome)
            }
        }
    )

    private val routes = object : Routes {
        override suspend fun devices(): List<Destination> {
            lookups++
            return if (reachable) listOf(destination) else emptyList()
        }

        override suspend fun request(destination: String, bytes: ByteArray): ByteArray {
            check(reachable && destination == this@DeliveryTest.destination.address)
            val count = received.size
            val response = server.handle("synthetic-watch", bytes)
            if (received.size > count && disconnectAfterReceipt) {
                reachable = false
                disconnectAfterReceipt = false
            }
            pause?.let {
                pause = null
                it()
            }
            if (received.size > count && lost) {
                lost = false
                return byteArrayOf()
            }
            return response
        }
    }

    private fun reopened() = Marking(QueueStore(app), clock, routes, watch, scheduler)

    private suspend fun connect(): Marking {
        val marking = reopened()
        marking.search()
        marking.choose(destination)
        assertFalse(store.read()!!.active)
        marking.finish()
        assertTrue(store.read()!!.active)
        return marking
    }

    @Before
    fun setup() {
        check(app.packageName == "dev.safekin.trial" && Build.HARDWARE == "ranchu")
        check(store.read() == null)
        owned = true
        phone.replace()
    }

    @After
    fun clean() {
        if (!owned) return
        store.forget()
        phone.forget()
        watch.forget()
    }

    @Test
    fun offlineRestartLostReceiptAndReconnectKeepOriginalEventsInOrder() = runBlocking {
        val marking = connect()
        reachable = false
        assertTrue(marking.mark())
        assertTrue(marking.mark())
        val original = store.read()!!.queue.pending
        assertEquals(2, original.size)
        assertEquals(clock.instant(), original.first().occurredAt)
        assertEquals(ZoneOffset.ofHours(-5), original.first().offset)
        assertFalse(marking.drain())
        assertEquals(listOf(true, false), scheduled)
        val resumed = reopened()
        resumed.resume()
        assertEquals(original, resumed.view.value.record!!.queue.pending)
        reachable = true
        lost = true
        assertFalse(resumed.drain())
        assertEquals(original, store.read()!!.queue.pending)
        assertEquals(listOf(original.first()), received)
        assertTrue(resumed.drain())
        assertEquals(listOf(original.first()) + original, received)
        assertEquals("Saved on phone", resumed.view.value.status)
        assertTrue(store.read()!!.queue.pending.isEmpty())
        assertEquals(3L, store.read()!!.queue.next)
    }

    @Test
    fun losingOrReplacingTheWatchKeyPreservesEventsAndStopsDiscovery() = runBlocking {
        val marking = connect()
        marking.mark()
        val saved = store.read()!!
        val before = lookups
        watch.forget()
        val reboot = reopened()
        reboot.resume()
        assertTrue(reboot.view.value.failed)
        assertEquals(saved.queue, reboot.view.value.record!!.queue)
        assertTrue(reboot.drain())
        watch.replace()
        assertFalse(reboot.mark())
        assertTrue(reboot.view.value.failed)
        assertTrue(reboot.drain())
        assertEquals(before, lookups)
        assertEquals(saved, store.read())
        assertTrue(received.isEmpty())
        assertEquals(listOf(true), scheduled)
        reboot.forget()
        assertNull(store.read())
    }

    @Test
    fun unreadableQueueCannotBeOverwrittenOrReportedAsSaved() = runBlocking {
        val marking = connect()
        marking.mark()
        val saved = store.read()!!
        val file = File(app.noBackupFilesDir, "outbox-v1")
        val original = file.readBytes()
        val damaged = original.copyOf(original.size - 1)
        file.writeBytes(damaged)
        assertFalse(marking.mark())
        assertTrue(marking.view.value.failed)
        assertTrue(marking.view.value.status.startsWith("Save unconfirmed"))
        marking.available(setOf(destination.address))
        assertEquals(listOf(true), scheduled)
        assertArrayEquals(damaged, file.readBytes())
        assertTrue(received.isEmpty())
        file.writeBytes(original)
        marking.resume()
        assertFalse(marking.view.value.failed)
        assertEquals(saved, marking.view.value.record)
        assertTrue(marking.drain())
        assertEquals(saved.queue.pending, received)
    }

    @Test
    fun schedulesOnlyForWaitingMarksAndTheApprovedPhone() = runBlocking {
        val idle = reopened()
        val nearby = setOf(destination.address)
        idle.resume()
        idle.available(nearby)
        val marking = connect()
        marking.resume()
        marking.available(nearby)
        assertTrue(scheduled.isEmpty())
        marking.mark()
        marking.available(setOf("unrelated"))
        marking.available(emptySet())
        assertEquals(listOf(true), scheduled)
        marking.available(nearby)
        assertEquals(listOf(true, false), scheduled)
        assertTrue(marking.drain())
        marking.available(nearby)
        marking.mark()
        assertEquals(listOf(true, false, true), scheduled)
        marking.forget()
        assertEquals(1, cancellations)
        marking.available(nearby)
        assertEquals(3, scheduled.size)
        assertNull(store.read())
    }

    @Test
    fun aSecondTapDuringTransmissionRemainsPendingWhenTheFirstIsRemoved() = runBlocking {
        withTimeout(30_000) {
            val marking = connect()
            marking.mark()
            val first = store.read()!!.queue.pending.single()
            val waiting = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            pause = {
                waiting.complete(Unit)
                resume.await()
            }
            outcome = Outcome.REMOVED
            val worker = async { marking.drain() }
            waiting.await()
            marking.mark()
            val second = store.read()!!.queue.pending.last()
            assertEquals(2L, second.sequence)
            // Only the first event can be delivered during this connection.
            disconnectAfterReceipt = true
            resume.complete(Unit)
            assertFalse(worker.await())
            assertEquals(listOf(first), received)
            assertEquals(listOf(second), store.read()!!.queue.pending)
            reachable = true
            assertTrue(marking.drain())
            assertTrue(store.read()!!.queue.pending.isEmpty())
            assertEquals("Removed on phone", marking.view.value.status)
            assertEquals(second, received.last())
        }
    }

    @Test
    fun unlinkStopsFurtherHandshakeFramesAndNeverRevivesTheQueue() = runBlocking {
        withTimeout(30_000) {
            val marking = connect()
            marking.mark()
            val waiting = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            pause = {
                waiting.complete(Unit)
                resume.await()
            }
            val worker = async { marking.drain() }
            waiting.await()
            marking.forget()
            resume.complete(Unit)
            assertTrue(worker.await())
            assertNull(store.read())
            assertTrue(received.isEmpty())
            assertFalse(marking.view.value.sending)
        }
    }

    @Test
    fun capacityAndPermanentErrorsDoNotEvictOrMislabelPendingMarks() = runBlocking {
        val marking = connect()
        val saved = store.read()!!
        var queue = saved.queue
        repeat(Outbox.CAPACITY) {
            queue = queue.mark(clock.instant(), ZoneOffset.UTC)
        }
        store.save(saved.copy(queue = queue))
        assertFalse(marking.mark())
        assertEquals("Queue full. Reconnect.", marking.view.value.status)
        assertEquals(queue, store.read()!!.queue)
        outcome = Outcome.INCOMPATIBLE
        assertTrue(marking.drain())
        assertEquals("Update both apps", marking.view.value.status)
        assertEquals(queue, store.read()!!.queue)
        outcome = Outcome.TEMPORARY
        assertFalse(marking.drain())
        assertEquals(queue, store.read()!!.queue)
        outcome = Outcome.UNAUTHORIZED
        assertTrue(marking.drain())
        assertEquals("Check pairing", marking.view.value.status)
        assertEquals(queue, store.read()!!.queue)
    }
}
