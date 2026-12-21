package dev.safekin.phone

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Outcome
import dev.safekin.data.HistoryRepository
import dev.safekin.domain.Category
import dev.safekin.domain.JournalQuery
import dev.safekin.link.Endpoint
import dev.safekin.link.LinkClient
import dev.safekin.link.Pairing
import dev.safekin.link.RPC_PATH
import dev.safekin.link.Route
import dev.safekin.link.virtualLab
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A synthetic peer drives the real phone receiver, TLS and database on a clean test emulator. */
@RunWith(AndroidJUnit4::class)
class PhoneLinkTest {
    private val app =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SafeKin
    private val history = app.history as HistoryRepository
    private val watch = Endpoint("safekin.test.watch")
    private var elapsed = 1L
    private var route = "test-watch"
    private var phone = PhoneLink(app, history) { elapsed }
    private val client = LinkClient(
        watch,
        Route { to, bytes ->
            check(to == "test-phone")
            Tasks.await(phone.message(route, RPC_PATH, bytes), 12, TimeUnit.SECONDS)
        }
    )

    @Before
    fun start() = runBlocking {
        check(app.packageName == "dev.safekin.local.paircheck" && Build.HARDWARE == "ranchu")
        assertFalse(virtualLab(app))
        assertTrue(watchInstructions(app).needsLock)
        assertFalse(history.synthetic)
        history.open()
        check(history.watch() == null)
        history.chooseImports(emptySet(), false, false)
        watch.replace()
        Unit
    }

    @After
    fun clear() = runBlocking {
        check(app.packageName == "dev.safekin.local.paircheck" && Build.HARDWARE == "ranchu")
        phone.remove()
        watch.forget()
        history.erase()
        Unit
    }

    private suspend fun candidate(): Pairing {
        phone.begin().join()
        val peer = client.discover("test-phone")
        val proposed = checkNotNull(phone.state.value.candidate)
        assertEquals(peer.copy(route = route), proposed)
        assertEquals(peer.phoneCode, proposed.phoneCode)
        assertEquals(peer.watchCode, proposed.watchCode)
        return peer
    }

    private suspend fun approve(peer: Pairing) {
        // Simulate only the UI's success callback, never replace the app's authenticator.
        phone.acceptLocally(peer.copy(route = route)).join()
        client.confirm(peer)
    }

    private fun mark(peer: Pairing) = Mark(
        peer.id,
        UUID.randomUUID(),
        1,
        Instant.now().minusSeconds(600),
        ZoneOffset.ofHoursMinutes(5, 30)
    )

    @Test
    fun requiresBothConfirmationsAndRejectsExpiredOrSubstitutedCodes() = runBlocking {
        assertTrue(runCatching { client.discover("test-phone") }.isFailure)
        val peer = candidate()
        assertTrue(runCatching { client.confirm(peer) }.isFailure)
        phone.acceptLocally(peer.copy(route = "wrong-watch")).join()
        assertFalse(phone.state.value.accepted)
        route = "another-watch"
        assertTrue(runCatching { client.discover("test-phone") }.isFailure)
        route = "test-watch"
        phone.acceptLocally(peer.copy(route = route)).join()
        assertTrue(phone.state.value.accepted)
        assertTrue(runCatching { client.deliver(peer, mark(peer)) }.isFailure)
        assertNull(history.watch())
        elapsed += 180_000
        assertTrue(runCatching { client.confirm(peer) }.isFailure)
        phone.remove()
        val next = candidate()
        phone.acceptLocally(peer.copy(route = route)).join()
        assertFalse(phone.state.value.accepted)
        assertFalse(next.phone == peer.phone)
        assertNull(history.watch())
    }

    @Test
    fun recordsOnceAcrossLostReceiptAndRestartThenHonorsDeletion() = runBlocking {
        val peer = candidate()
        approve(peer)
        val event = mark(peer)
        assertEquals(Outcome.STORED, client.deliver(peer, event).outcome)
        val first = history.journal(JournalQuery(null)).marks.single()
        assertEquals(event.id, first.id)
        assertEquals(event.occurredAt, first.at)
        assertEquals(event.offset, first.offset)
        assertNotNull(first.receivedAt)
        assertTrue(first.receivedAt!!.isAfter(first.at))
        // The service can start without an activity or any in-memory setup state.
        phone = PhoneLink(app, history)
        client.confirm(peer)
        assertEquals(Outcome.STORED, client.deliver(peer, event).outcome)
        assertEquals(first, history.journal(JournalQuery(null)).marks.single())
        val conflict = event.copy(offset = ZoneOffset.UTC)
        assertEquals(Outcome.CONFLICT, client.deliver(peer, conflict).outcome)
        history.remove(Category.MARKS, event.id)
        assertEquals(Outcome.REMOVED, client.deliver(peer, event).outcome)
        assertEquals(0, history.journal(JournalQuery(null)).markCount)
        assertTrue(history.access().granted.isEmpty())
    }

    @Test
    fun rejectsOldDeliveryAfterUnlinkOrReplacementAndRetainsPhoneHistory() = runBlocking {
        val first = candidate()
        approve(first)
        val event = mark(first)
        val queued = event.copy(sequence = 2, id = UUID.randomUUID())
        assertEquals(Outcome.STORED, client.deliver(first, event).outcome)
        route = "another-watch"
        assertTrue(runCatching { client.deliver(first, queued) }.isFailure)
        route = "test-watch"
        phone.remove()
        assertNull(history.watch())
        assertTrue(runCatching { client.deliver(first, queued) }.isFailure)
        val second = candidate()
        approve(second)
        assertTrue(runCatching { client.deliver(first, queued) }.isFailure)
        assertEquals(event.id, history.journal(JournalQuery(null)).marks.single().id)
        assertEquals(Outcome.STORED, client.deliver(second, mark(second)).outcome)
        assertEquals(2, history.journal(JournalQuery(null)).markCount)
    }
}
