package dev.safekin.reports

import java.io.Closeable
import java.io.OutputStream

class TooLarge : IllegalArgumentException("Choose a shorter period or fewer sections")

class NeedsAppendix : IllegalArgumentException("Include the appendix or reduce selected context")

class UnsupportedText : IllegalArgumentException("Some characters need a different font")

/** Limited to one reviewed artifact. The original byte array is never handed to a receiver. */
class PreparedFile
internal constructor(
    val name: String,
    val mime: String,
    private val bytes: ByteArray,
    private val boundaries: IntArray = intArrayOf(),
    val pages: List<List<String>> = emptyList()
) : Closeable {
    val rowCount
        get() = boundaries.size - 1

    val size
        get() = bytes.size

    private var closed = false

    @Synchronized
    fun text(index: Int): String {
        check(!closed && index in boundaries.indices)
        val start = if (index == 0) 0 else boundaries[index - 1]
        return String(bytes, start, boundaries[index] - start - 2, Charsets.UTF_8)
    }

    @Synchronized
    fun copyTo(destination: OutputStream) {
        check(!closed)
        destination.write(bytes)
    }

    @Synchronized
    override fun close() {
        bytes.fill(0)
        closed = true
    }

    override fun toString() = "PreparedFile(redacted)"
}

internal const val MAX_BYTES = 8 * 1024 * 1024
