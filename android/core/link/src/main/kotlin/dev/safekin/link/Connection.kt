package dev.safekin.link

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult.HandshakeStatus
import javax.net.ssl.SSLEngineResult.Status
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MAX_PACKET = 32768

internal data class Flight(val records: ByteArray, val content: ByteArray, val sent: Boolean)

/**
 * Transport complete TLS records through a finite series of request/reply calls. Android's TLS
 * stack performs all authentication, key exchange and record protection. No resumption cache, early
 * data or plaintext fallback.
 */
internal class Connection(private val engine: SSLEngine, private val expected: String) {
    private var verified = false

    private fun verifyPeer() {
        if (verified) return
        val session = engine.session
        check(session.protocol == "TLSv1.3")
        check(sha256(session.peerCertificates.single().encoded) == expected)
        verified = true
    }

    suspend fun exchange(packet: ByteArray, send: ByteArray? = null): Flight {
        require(packet.size <= MAX_PACKET && (send == null || send.size in 1..512))
        val incoming = ByteBuffer.wrap(packet)
        val records = ByteArrayOutputStream()
        val clear = ByteArrayOutputStream()
        val buffer = ByteBuffer.allocate(MAX_PACKET)
        val empty = ByteBuffer.allocate(0)
        var sent = false
        repeat(40) {
            currentCoroutineContext().ensureActive()
            buffer.clear()
            val status = engine.handshakeStatus
            when {
                status == HandshakeStatus.NEED_TASK -> checkNotNull(engine.delegatedTask).run()

                status == HandshakeStatus.NEED_WRAP -> {
                    val result = engine.wrap(empty, buffer)
                    check(result.status == Status.OK)
                    records.write(buffer.array(), 0, buffer.position())
                }

                incoming.hasRemaining() -> {
                    val result = engine.unwrap(incoming, buffer)
                    check(result.status == Status.OK)
                    if (buffer.position() > 0) {
                        verifyPeer()
                        clear.write(buffer.array(), 0, buffer.position())
                    }
                }

                status == HandshakeStatus.NOT_HANDSHAKING && !sent && send != null -> {
                    verifyPeer()
                    val result = engine.wrap(ByteBuffer.wrap(send), buffer)
                    check(result.status == Status.OK && result.bytesConsumed() == send.size)
                    records.write(buffer.array(), 0, buffer.position())
                    sent = true
                }

                else -> return Flight(records.toByteArray(), clear.toByteArray(), sent)
            }
            check(clear.size() <= 512 && records.size() <= MAX_PACKET)
        }
        error("Channel did not settle")
    }
}
