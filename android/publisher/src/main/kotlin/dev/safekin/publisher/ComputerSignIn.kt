package dev.safekin.publisher

import dev.safekin.client.Login
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * Emulator-only loopback callback forwarded by adb for a computer browser. Nothing received on this
 * socket is a delivery credential. The phone performs the PKCE exchange.
 */
internal class ComputerSignIn : Closeable {
    private val listener = ServerSocket()
    private val local = "127.0.0.1:18882"

    fun await(login: Login, listening: () -> Unit): URI {
        listener.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 18882), 3)
        listener.soTimeout = 1000
        listening()
        val opened = TimeSource.Monotonic.markNow()
        var started = false
        while (!listener.isClosed && opened.elapsedNow() < 3.minutes) {
            val socket =
                try {
                    listener.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
            socket.use {
                runCatching {
                    it.soTimeout = 2000
                    val target = request(it)
                    when {
                        target == "/ready" -> reply(it, "200 OK", "Ready")

                        target == "/start" && !started -> {
                            reply(
                                it,
                                "302 Found",
                                "Continue in the browser.",
                                login.authorization().toASCIIString()
                            )
                            started = true
                        }

                        target.startsWith("/authorize?") && started -> {
                            val callback = URI("http://$local$target")
                            if (!login.matches(callback)) {
                                reply(it, "400 Bad Request", "Request rejected.")
                                return@runCatching
                            }
                            reply(
                                it,
                                "200 OK",
                                "Return to the SafeKin sender on the emulator to verify sign-in."
                            )
                            return callback
                        }

                        else -> reply(it, "404 Not Found", "Not available.")
                    }
                }
            }
        }
        error("Sign-in expired")
    }

    private fun request(socket: Socket): String {
        val stream = socket.getInputStream().buffered()
        val header = StringBuilder()
        while (header.length < 12288 && !header.endsWith("\r\n\r\n")) {
            val c = stream.read()
            require(c == 13 || c == 10 || c in 32..126)
            header.append(c.toChar())
        }
        require(header.endsWith("\r\n\r\n"))
        val lines = header.split("\r\n")
        val parts = lines.first().split(" ")
        require(parts.size == 3 && parts.first() == "GET" && parts.last() == "HTTP/1.1")
        require(
            lines
                .filter { it.startsWith("Host:", ignoreCase = true) }
                .single()
                .substringAfter(':')
                .trim() == local
        )
        require(parts[1].length <= 3072)
        return parts[1]
    }

    private fun reply(socket: Socket, status: String, text: String, redirect: String? = null) {
        val bytes = text.toByteArray()
        val response = buildString {
            append("HTTP/1.1 $status\r\nCache-Control: no-store\r\nConnection: close\r\n")
            append(
                "Referrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; frame-ancestors 'none'\r\n"
            )
            append("Content-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n")
            if (redirect != null) append("Location: $redirect\r\n")
            append("\r\n")
        }
        socket.getOutputStream().apply {
            write(response.toByteArray())
            write(bytes)
            flush()
        }
    }

    override fun close() = listener.close()
}
