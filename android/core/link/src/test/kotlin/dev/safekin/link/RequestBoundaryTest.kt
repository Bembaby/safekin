package dev.safekin.link

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestBoundaryTest {
    private val hello = byteArrayOf(1, 1) + "a0".repeat(32).toByteArray()
    private val exchange = byteArrayOf(1, 2) + ByteArray(33)

    @Test
    fun acceptsOnlyTheWearTransportAtTheDedicatedPath() {
        assertTrue(isWearRequest("watch-1", RPC_PATH, hello))
        assertTrue(isWearRequest("w".repeat(160), RPC_PATH, exchange))
        for (node in listOf("", "   ", "\u0000", "watch\n", "w".repeat(161), VIRTUAL_ROUTE)) {
            assertFalse(isWearRequest(node, RPC_PATH, hello))
        }
        for (other in listOf("", "/", RPC_PATH + "/", RPC_PATH + "?next", RPC_PATH.uppercase())) {
            assertFalse(isWearRequest("watch-1", other, exchange))
        }
    }

    @Test
    fun rejectsTruncationUnknownVersionsAndNoncanonicalDigests() {
        val invalid =
            listOf(
                byteArrayOf(),
                byteArrayOf(1),
                exchange.copyOf(34),
                exchange.copyOf(MAX_FRAME + 1),
                hello.copyOf(65),
                hello.copyOf(67),
                hello.copyOf().apply { this[0] = 2 },
                hello.copyOf().apply { this[1] = 4 },
                hello.copyOf().apply { this[65] = 'A'.code.toByte() },
                hello.copyOf().apply { this[2] = 0 },
                hello.copyOf().apply { this[34] = -1 }
            )
        invalid.forEach { assertFalse(isWearRequest("watch-1", RPC_PATH, it)) }
        assertTrue(isWearRequest("watch-1", RPC_PATH, exchange.copyOf(MAX_FRAME)))
    }
}
