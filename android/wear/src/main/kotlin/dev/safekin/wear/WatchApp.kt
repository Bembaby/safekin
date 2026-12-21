package dev.safekin.wear

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.WearableListenerService
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.safekin.checkin.Outbox
import dev.safekin.checkin.Outcome
import dev.safekin.link.Destination
import dev.safekin.link.Endpoint
import dev.safekin.link.LinkClient
import dev.safekin.link.PHONE_CAPABILITY
import dev.safekin.link.Route
import dev.safekin.link.Routes
import dev.safekin.link.deviceRoutes
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@HiltAndroidApp
class WatchApp : Application() {
    @Inject internal lateinit var marks: Marking
}

@Module
@InstallIn(SingletonComponent::class)
object WatchBindings {
    @Provides fun clock(): Clock = Clock.systemUTC()

    @Provides fun routes(@ApplicationContext app: Context) = deviceRoutes(app)

    @Provides fun identity() = Endpoint("safekin.watch.tls.v1")

    @Provides internal fun work(@ApplicationContext app: Context): DeliverySchedule = WatchSchedule(
        app
    )
}

internal data class WatchState(
    val record: WatchRecord? = null,
    val options: List<Destination> = emptyList(),
    val status: String = "Opening…",
    val busy: Boolean = false,
    val sending: Boolean = false,
    val failed: Boolean = false
)

@Singleton
internal class Marking
@Inject
constructor(
    private val store: QueueStore,
    private val clock: Clock,
    private val routes: Routes,
    private val identity: Endpoint,
    private val scheduler: DeliverySchedule
) {
    private val state = MutableStateFlow(WatchState())
    val view = state.asStateFlow()
    private val userAction = Mutex()
    private val gate = Mutex()
    private val transmitting = Mutex()
    private val client = LinkClient(identity, routes)

    private fun update(record: WatchRecord?, status: String, sending: Boolean = false) {
        state.value = WatchState(record, status = status, sending = sending)
    }

    // Coalesce a second tap while a user action is pending. A worker committing a receipt
    // can delay a tap briefly, but it must never silently consume the tap.
    private suspend fun interact(
        refresh: Boolean = false,
        failure: String = "Check storage or reconnect",
        block: suspend () -> Unit
    ) {
        // Refresh joins the same queue as writes without consuming a deliberate tap.
        if (!refresh && !userAction.tryLock()) return
        try {
            withContext(Dispatchers.IO) {
                gate.withLock {
                    state.update { it.copy(busy = true) }
                    try {
                        block()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        state.update {
                            it.copy(status = failure, failed = true)
                        }
                    } finally {
                        state.update { it.copy(busy = false) }
                    }
                }
            }
        } finally {
            if (!refresh) userAction.unlock()
        }
    }

    private fun verified(record: WatchRecord): Boolean {
        val matches = try {
            identity.fingerprint() == record.peer.watch
        } catch (_: Exception) {
            false
        }
        if (!matches) {
            state.value = WatchState(
                record,
                status = "Cannot verify this watch. Unlock and retry.",
                failed = true
            )
        }
        return matches
    }

    suspend fun resume() = interact(refresh = true) {
        val record = store.read()
        if (record != null && !verified(record)) return@interact
        if (record == null && state.value.options.isNotEmpty()) return@interact
        update(
            record,
            when {
                record == null -> "Connect your phone"
                !record.active -> "Compare both codes"
                record.queue.pending.isNotEmpty() -> "Waiting for phone"
                else -> "Ready"
            }
        )
        if (record?.queue?.pending?.isNotEmpty() == true) schedule(false)
    }

    suspend fun search() = interact {
        check(store.read() == null)
        try {
            val devices = routes.devices()
            state.value =
                WatchState(
                    options = devices,
                    status = if (devices.isEmpty()) "No phone found" else "Select a phone"
                )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            update(null, "Check phone connection")
        }
    }

    suspend fun choose(device: Destination) = interact {
        check(store.read() == null && device in state.value.options)
        identity.replace()
        val peer =
            try {
                client.discover(device.address)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                update(null, "Start setup on phone")
                return@interact
            }
        val next = WatchRecord(peer, false, Outbox(peer.id))
        store.save(next)
        update(next, "Compare both codes")
    }

    suspend fun finish() = interact {
        val saved = checkNotNull(store.read())
        check(!saved.active)
        try {
            client.confirm(saved.peer)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            update(saved, "Approve on phone first. If setup expired, cancel and start again.")
            return@interact
        }
        val active = saved.copy(active = true)
        store.save(active)
        update(active, "Ready")
    }

    suspend fun mark(): Boolean {
        val at = markTime(clock)
        var committed = false
        interact(failure = "Save unconfirmed. Unlock and check the queue.") {
            val saved = checkNotNull(store.read())
            check(saved.active)
            if (!verified(saved)) return@interact
            if (saved.queue.pending.size == Outbox.CAPACITY) {
                update(saved, "Queue full. Reconnect.")
                return@interact
            }
            val queue = try {
                saved.queue.mark(at.toInstant(), at.offset)
            } catch (_: IllegalArgumentException) {
                update(saved, "Not saved. Check the watch date.")
                return@interact
            }
            val next = saved.copy(queue = queue)
            store.save(next)
            committed = true
            update(next, "Saved. Waiting for phone", state.value.sending)
            // An older worker may be finishing after committing its last receipt.
            schedule(saved.queue.pending.isEmpty())
        }
        return committed
    }

    private fun schedule(fresh: Boolean) {
        try {
            scheduler.enqueue(fresh)
        } catch (_: RuntimeException) {
            state.update { it.copy(status = "Saved on watch. Retry to send.") }
        }
    }

    // WearableListenerService runs callbacks on a background thread. Ignore new nodes when
    // there is nothing to deliver, including an unconfirmed setup or a different phone.
    fun available(connected: Set<String>) {
        if (connected.isEmpty()) return
        val record = try {
            store.read()
        } catch (_: Exception) {
            return
        } ?: return
        if (record.active && record.peer.route in connected && record.queue.pending.isNotEmpty()) {
            schedule(false)
        }
    }

    /** Read and commit under a lock. Do not hold it over a network round trip. */
    suspend fun drain(): Boolean = withContext(Dispatchers.IO) {
        transmitting.withLock {
            try {
                sendPending()
            } finally {
                state.update {
                    if (it.sending) it.copy(status = "Waiting for phone", sending = false) else it
                }
            }
        }
    }

    private suspend fun sendPending(): Boolean {
        repeat(Outbox.CAPACITY) { index ->
            val current = gate.withLock {
                val saved = store.read()
                if (saved == null || !saved.active || saved.queue.pending.isEmpty()) {
                    return true
                }
                // Do not start discovery or spend retries on a missing or replaced local key.
                if (index == 0 && !verified(saved)) return true
                update(saved, "Sending to phone", true)
                saved
            }
            val event = current.queue.pending.first()
            val response =
                try {
                    check(routes.devices().any { it.address == current.peer.route })
                    val approved = Route { address, bytes ->
                        // Manual retries and a worker can both outlive an unlink. Check before
                        // each TLS flight. A frame already in transit cannot be recalled.
                        gate.withLock {
                            val active = state.value.record
                            check(active?.active == true && active.peer == current.peer)
                        }
                        routes.request(address, bytes)
                    }
                    LinkClient(identity, approved).deliver(current.peer, event)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    null
                }
            gate.withLock {
                val saved = store.read()
                if (
                    saved == null ||
                    !saved.active ||
                    saved.peer != current.peer ||
                    saved.queue.pending.firstOrNull() != event
                ) {
                    return true
                }
                val next =
                    if (response == null) saved.queue else saved.queue.receive(response)
                if (next == saved.queue) {
                    val status =
                        when (response?.outcome) {
                            Outcome.INCOMPATIBLE -> "Update both apps"

                            Outcome.CONFLICT,
                            Outcome.UNAUTHORIZED -> "Check pairing"

                            else -> "Waiting for phone"
                        }
                    update(saved, status)
                    return response != null &&
                        response.outcome != Outcome.TEMPORARY
                }
                val updated = saved.copy(queue = next)
                store.save(updated)
                val status =
                    when {
                        next.pending.isNotEmpty() -> "Waiting for phone"
                        response?.outcome == Outcome.REMOVED -> "Removed on phone"
                        else -> "Saved on phone"
                    }
                update(updated, status)
                if (next.pending.isEmpty()) return true
            }
        }
        return false
    }

    suspend fun retry() {
        try {
            if (!drain()) schedule(false)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            state.update { it.copy(status = "Could not confirm. Retry.", sending = false) }
        }
    }

    suspend fun forget() = interact {
        identity.forget()
        store.forget()
        try {
            scheduler.cancel()
        } catch (_: RuntimeException) {
            // A surviving worker must re-read the deleted binding before it can send.
        }
        update(null, "Unlinked")
    }
}

class DeliveryWorker(app: Context, params: WorkerParameters) : CoroutineWorker(app, params) {
    override suspend fun doWork(): Result {
        val done =
            try {
                (applicationContext as WatchApp).marks.drain()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                false
            }
        return if (done ||
            runAttemptCount + 1 >= DELIVERY_ATTEMPTS
        ) {
            Result.success()
        } else {
            Result.retry()
        }
    }
}

class PhoneAvailable : WearableListenerService() {
    override fun onCapabilityChanged(info: CapabilityInfo) {
        if (info.name == PHONE_CAPABILITY) {
            (application as WatchApp).marks.available(info.nodes.map { it.id }.toSet())
        }
    }
}

@HiltViewModel
internal class WatchModel @Inject constructor(private val marking: Marking) : ViewModel() {
    val state = marking.view

    fun refresh() = viewModelScope.launch { marking.resume() }

    fun search() = viewModelScope.launch { marking.search() }

    fun select(device: Destination) = viewModelScope.launch { marking.choose(device) }

    fun finish() = viewModelScope.launch { marking.finish() }

    fun mark() = viewModelScope.async { marking.mark() }

    fun retry() = viewModelScope.launch { marking.retry() }

    fun unlink() = viewModelScope.launch { marking.forget() }
}
