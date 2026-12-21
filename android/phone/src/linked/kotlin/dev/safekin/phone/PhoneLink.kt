package dev.safekin.phone

import android.content.Context
import android.os.SystemClock
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.WearableListenerService
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Receipt
import dev.safekin.data.HistoryRepository
import dev.safekin.database.WatchBinding
import dev.safekin.domain.LocalHistory
import dev.safekin.link.Endpoint
import dev.safekin.link.LinkServer
import dev.safekin.link.PHONE_CAPABILITY
import dev.safekin.link.Pairing
import dev.safekin.link.Receiver
import dev.safekin.link.isWearRequest
import dev.safekin.link.listenInLab
import dev.safekin.link.virtualLab
import java.util.UUID
import java.util.concurrent.Semaphore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

const val WATCH_ENABLED = true

fun platformCompanion(context: Context, history: LocalHistory): PhoneCompanion =
    PhoneLink(context, history as HistoryRepository)

private fun WatchBinding.pair() = Pairing(pairingId, route, phonePin, watchPin)

private fun Pairing.binding() = WatchBinding(id, route, phone, watch)

internal data class PhonePairState(
    val active: Pairing? = null,
    val open: Boolean = false,
    val candidate: Pairing? = null,
    val accepted: Boolean = false,
    val message: String? = null
)

internal class PhoneLink(
    private val context: Context,
    private val history: HistoryRepository,
    private val now: () -> Long = SystemClock::elapsedRealtime
) : PhoneCompanion,
    Receiver {
    private val endpoint = Endpoint("safekin.phone.tls.v1")
    private val server = LinkServer(endpoint, this)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inbound = Semaphore(4)
    private val gate = Mutex()
    private val mutable = MutableStateFlow(PhonePairState())
    val state = mutable.asStateFlow()
    private var timeout: Job? = null
    private var expires = 0L

    override fun start() {
        scope.launch {
            try {
                gate.withLock {
                    if (!mutable.value.open) {
                        mutable.value = PhonePairState(active = history.watch()?.pair())
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                mutable.value = PhonePairState(message = "Unlock the phone and try again.")
            }
        }
        if (EXAMPLE && virtualLab(context)) {
            scope.launch {
                try {
                    listenInLab(context, server)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    mutable.value =
                        mutable.value.copy(message = "The emulator link is unavailable.")
                }
            }
        }
    }

    fun message(address: String, path: String, bytes: ByteArray): Task<ByteArray> {
        if (!isWearRequest(address, path, bytes) ||
            virtualLab(context) || !inbound.tryAcquire()
        ) {
            return com.google.android.gms.tasks.Tasks.forResult(byteArrayOf())
        }
        val task = TaskCompletionSource<ByteArray>()
        scope
            .launch {
                // Leave time for Play services to return a negative receipt to the watch.
                val response = withTimeoutOrNull(9_000) { server.handle(address, bytes) }
                task.trySetResult(response ?: byteArrayOf())
            }
            .invokeOnCompletion {
                inbound.release()
                task.trySetResult(byteArrayOf())
            }
        return task.task
    }

    fun begin() = scope.launch {
        gate.withLock {
            try {
                if (mutable.value.open && !expired()) return@withLock
                val previous = history.watch()
                if (previous != null) {
                    mutable.value = PhonePairState(active = previous.pair())
                    return@withLock
                }
                check(history.profile().onboarded)
                val capabilities = context.resources.getStringArray(
                    R.array.android_wear_capabilities
                )
                check(capabilities.single() == PHONE_CAPABILITY)
                endpoint.replace()
                expires = now() + SETUP_MILLIS
                mutable.value = PhonePairState(open = true)
                timeout?.cancel()
                timeout = scope.launch {
                    delay(SETUP_MILLIS)
                    gate.withLock {
                        if (mutable.value.open && expired()) {
                            mutable.value =
                                PhonePairState(message = "Setup expired. Start a new pairing.")
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                mutable.value =
                    PhonePairState(
                        message = "Cannot open pairing. Check your screen lock and retry."
                    )
            }
        }
    }

    private fun expired() = now() >= expires

    override suspend fun offer(address: String, watchPin: String): Pairing? = gate.withLock {
        val previous = mutable.value
        if (!previous.open || expired() || history.watch() != null) return@withLock null
        val current = previous.candidate
        if (current != null) {
            return@withLock current.takeIf { it.route == address && it.watch == watchPin }
        }
        val next = Pairing(UUID.randomUUID(), address, endpoint.fingerprint(), watchPin)
        mutable.value = previous.copy(candidate = next)
        next
    }

    fun acceptLocally(verified: Pairing) = scope.launch {
        gate.withLock {
            val current = mutable.value
            if (current.candidate == verified && current.open && !expired()) {
                mutable.value = current.copy(accepted = true)
            }
        }
    }

    override suspend fun resolve(address: String, pairing: UUID): Pairing? = gate.withLock {
        val current = mutable.value
        val paired = history.watch()?.pair()
        val allowed = paired ?: current.candidate?.takeIf { current.accepted && !expired() }
        allowed?.takeIf { it.route == address && it.id == pairing }
    }

    override suspend fun approve(peer: Pairing) = gate.withLock {
        val current = mutable.value
        val binding = history.watch()
        if (binding != null) {
            check(binding.pair() == peer)
            return@withLock
        }
        check(current.open && !expired() && current.candidate == peer && current.accepted)
        history.approve(peer.binding())
        timeout?.cancel()
        mutable.value = PhonePairState(active = peer)
    }

    override suspend fun record(peer: Pairing, event: Mark): Receipt = gate.withLock {
        check(history.watch()?.pair() == peer)
        history.accept(peer.binding(), event)
    }

    fun stop() = scope.launch {
        try {
            remove()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            mutable.value = mutable.value.copy(
                message = "Could not finish unlinking. Keep this phone unlocked and retry."
            )
        }
    }

    override suspend fun remove() = withContext(Dispatchers.IO) {
        gate.withLock {
            timeout?.cancel()
            expires = 0
            history.watch()?.let { history.disconnect(it.pairingId) }
            mutable.value = PhonePairState()
            endpoint.forget()
        }
    }
}

private const val SETUP_MILLIS = 180_000L

/**
 * The Wearable SDK verifies the Play services caller. The inner channel verifies the approved peer.
 */
class WatchMessages : WearableListenerService() {
    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray> =
        ((application as SafeKin).companion as PhoneLink).message(nodeId, path, request)
}
