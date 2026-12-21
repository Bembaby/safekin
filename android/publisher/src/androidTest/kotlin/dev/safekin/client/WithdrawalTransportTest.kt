package dev.safekin.client

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WithdrawalTransportTest {
    @Test
    fun aBodylessWithdrawalMustReachTheApiWithoutFormEncoding() {
        // Dedicated check AVD only. No identity or credentials, no connection to a real service.
        ServerSocket(18766, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 8000
            val captured = FutureTask {
                listener.accept().use { socket ->
                    socket.soTimeout = 8000
                    val lines = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val start = lines.readLine()
                    val headers = generateSequence {
                        lines.readLine()
                    }
                        .takeWhile { it.isNotEmpty() }
                        .take(50)
                        .associate {
                            it.substringBefore(":").lowercase() to it.substringAfter(":").trim()
                        }
                    socket
                        .getOutputStream()
                        .write(
                            "HTTP/1.1 204 No Content\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
                                .toByteArray()
                        )
                    start to headers
                }
            }
            Thread(captured).start()
            val reply =
                Wire.send(
                    Wire.API + "/me/grants/00000000-0000-4000-8000-000000000001",
                    "DELETE",
                    emptyMap(),
                    null
                )
            val (request, headers) = captured.get(10, TimeUnit.SECONDS)
            assertEquals(
                "DELETE /api/v1/me/grants/00000000-0000-4000-8000-000000000001 HTTP/1.1",
                request
            )
            assertEquals("127.0.0.1:18766", headers["host"])
            assertTrue(
                "Unexpected media type " + headers["content-type"],
                headers["content-type"] == "application/json"
            )
            assertTrue(headers["content-length"] in listOf(null, "0"))
            assertNull(headers["cookie"])
            assertNull(headers["origin"])
            assertEquals(204, reply.status())
        }
    }
}
