package dev.safekin.link

import android.os.SystemClock
import dev.safekin.checkin.Contract
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Receipt
import java.nio.ByteBuffer
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val RPC_PATH = "/safekin/checkin/v1"
const val PHONE_CAPABILITY = "safekin_receiver_v1"
internal const val VIRTUAL_ROUTE = "synthetic-virtual-cable"
const val MAX_FRAME = MAX_PACKET + 34
private const val GREETING: Byte = 1
private const val EXCHANGE: Byte = 2
private const val BIND: Byte = 3
private const val ACCEPT: Byte = 4
private const val WIRE: Byte = 1

private fun isAddress(value: String): Boolean =
    value.length in 1..160 && value.isNotBlank() && value.none { it.isISOControl() }

internal fun isWearNode(node: String): Boolean = node != VIRTUAL_ROUTE && isAddress(node)

private fun isEnvelope(frame: ByteArray): Boolean {
    if (frame.size !in 35..MAX_FRAME || frame[0] != WIRE) return false
    return when (frame[1]) {
        GREETING ->
            frame.size == 66 &&
                (2..65).all {
                    val c = frame[it].toInt().toChar()
                    c in 'a'..'f' || c in '0'..'9'
                }

        EXCHANGE -> true

        else -> false
    }
}

/** Only a transport filter. Local approval and authenticated TLS are still required. */
fun isWearRequest(nodeId: String, path: String, frame: ByteArray): Boolean =
    path == RPC_PATH && isWearNode(nodeId) && isEnvelope(frame)

private fun ByteBuffer.uuid(id: UUID): ByteBuffer =
    putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)

private fun ByteBuffer.uuid() = UUID(long, long)

private fun bind(kind: Byte, id: UUID): ByteArray =
    ByteBuffer.allocate(18).put(WIRE).put(kind).uuid(id).array()

/**
 * Route is an address. Full pinned certificate digests, checked inside mutual TLS, identify
 * endpoints.
 */
data class Pairing(val id: UUID, val route: String, val phone: String, val watch: String) {
    init {
        require(id.version() == 4 && isAddress(route) && phone != watch)
        require(listOf(phone, watch).all { it.matches(Regex("[0-9a-f]{64}")) })
    }

    val watchCode
        get() = watch.take(20).uppercase().chunked(5).joinToString(" ")

    val phoneCode
        get() = phone.take(20).uppercase().chunked(5).joinToString(" ")

    override fun toString() = "Pairing(redacted)"
}

fun interface Route {
    suspend fun request(destination: String, bytes: ByteArray): ByteArray
}

class LinkClient(private val key: Endpoint, private val route: Route) {
    /** Public fingerprints only. This step gives neither endpoint permission to send a mark. */
    suspend fun discover(destination: String): Pairing {
        val pin = key.fingerprint()
        val hello = ByteBuffer.allocate(66).put(WIRE).put(GREETING).put(pin.toByteArray()).array()
        val reply = route.request(destination, hello)
        require(reply.size == 82)
        val buffer = ByteBuffer.wrap(reply)
        require(buffer.get() == WIRE && buffer.get() == GREETING)
        val id = buffer.uuid()
        val phone = ByteArray(64).also { buffer.get(it) }.decodeToString()
        return Pairing(id, destination, phone, pin)
    }

    suspend fun confirm(peer: Pairing) {
        val response = secure(peer, bind(BIND, peer.id))
        check(response.contentEquals(bind(ACCEPT, peer.id)))
    }

    suspend fun deliver(peer: Pairing, mark: Mark): Receipt {
        require(mark.pairingId == peer.id)
        return Contract.receipt(secure(peer, Contract.encode(mark))).also {
            check(it.matches(mark))
        }
    }

    private suspend fun secure(peer: Pairing, data: ByteArray): ByteArray {
        val tls = key.open(true, peer.watch, peer.phone)
        val ticket = UUID.randomUUID()
        var input = byteArrayOf()
        var sent = false
        repeat(8) {
            val step = tls.exchange(input, if (sent) null else data)
            sent = sent || step.sent
            if (step.content.isNotEmpty()) {
                check(sent)
                return step.content
            }
            check(step.records.isNotEmpty())
            val frame =
                ByteBuffer.allocate(34 + step.records.size)
                    .put(WIRE)
                    .put(EXCHANGE)
                    .uuid(peer.id)
                    .uuid(ticket)
                    .put(step.records)
                    .array()
            input = route.request(peer.route, frame)
            require(input.size in 1..MAX_PACKET)
        }
        error("Incomplete TLS session")
    }
}

interface Receiver {
    /** Return a candidate only while setup is open. No approval through the network. */
    suspend fun offer(address: String, watchPin: String): Pairing?

    /** Require a locally confirmed candidate or an existing, active binding. */
    suspend fun resolve(address: String, pairing: UUID): Pairing?

    suspend fun approve(peer: Pairing)

    suspend fun record(peer: Pairing, event: Mark): Receipt
}

class LinkServer(private val key: Endpoint, private val receiver: Receiver) {
    private class Ongoing(val peer: Pairing, val tls: Connection, val until: Long)

    private val inbound = mutableMapOf<UUID, Ongoing>()
    private val gate = Mutex()

    suspend fun handle(address: String, frame: ByteArray): ByteArray = gate.withLock {
        try {
            check(isAddress(address) && isEnvelope(frame))
            val packet = ByteBuffer.wrap(frame)
            require(packet.get() == WIRE)
            val now = SystemClock.elapsedRealtime()
            inbound.entries.removeAll { it.value.until <= now }
            when (packet.get()) {
                GREETING -> {
                    check(packet.remaining() == 64)
                    val fingerprint = ByteArray(64).also { packet.get(it) }.decodeToString()
                    require(fingerprint.matches(Regex("[0-9a-f]{64}")))
                    val candidate = checkNotNull(receiver.offer(address, fingerprint))
                    check(candidate.route == address && candidate.watch == fingerprint)
                    ByteBuffer.allocate(82)
                        .put(WIRE)
                        .put(GREETING)
                        .uuid(candidate.id)
                        .put(candidate.phone.toByteArray())
                        .array()
                }

                EXCHANGE -> {
                    val id = packet.uuid()
                    val ticket = packet.uuid()
                    val peer = checkNotNull(receiver.resolve(address, id))
                    check(peer.id == id && peer.route == address)
                    val saved = inbound.remove(ticket)
                    check(inbound.size < 4)
                    val current =
                        saved
                            ?: Ongoing(peer, key.open(false, peer.phone, peer.watch), now + 20_000)
                    check(current.peer == peer)
                    val result = current.tls.exchange(frame.copyOfRange(34, frame.size))
                    if (result.content.isEmpty()) {
                        check(result.records.isNotEmpty())
                        inbound[ticket] = current
                        result.records
                    } else {
                        check(receiver.resolve(address, id) == peer)
                        val response =
                            if (result.content.contentEquals(bind(BIND, peer.id))) {
                                receiver.approve(peer)
                                bind(ACCEPT, peer.id)
                            } else {
                                val mark = Contract.mark(result.content)
                                check(mark.pairingId == peer.id)
                                Contract.encode(receiver.record(peer, mark))
                            }
                        val reply = current.tls.exchange(byteArrayOf(), response)
                        check(reply.sent)
                        result.records + reply.records
                    }
                }

                else -> error("Unsupported envelope")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Identical failure for unknown peers, malformed traffic, retired bindings and locked
            // storage.
            byteArrayOf()
        }
    }
}
