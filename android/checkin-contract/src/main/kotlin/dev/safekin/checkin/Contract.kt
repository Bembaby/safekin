package dev.safekin.checkin

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

data class Mark(
    val pairingId: UUID,
    val id: UUID,
    val sequence: Long,
    val occurredAt: Instant,
    val offset: ZoneOffset
) {
    init {
        require(pairingId.version() == 4 && id.version() == 4 && sequence > 0)
        require(occurredAt.epochSecond in 946684800L..4102444799L)
    }

    fun receipt(outcome: Outcome) = Receipt(pairingId, id, sequence, outcome)

    override fun toString() = "Mark(redacted)"
}

enum class Outcome(val code: Int) {
    STORED(1),
    REMOVED(2),
    TEMPORARY(3),
    INCOMPATIBLE(4),
    UNAUTHORIZED(5),
    CONFLICT(6)
}

data class Receipt(val pairingId: UUID, val id: UUID, val sequence: Long, val outcome: Outcome) {
    init {
        require(pairingId.version() == 4 && id.version() == 4 && sequence > 0)
    }

    fun matches(mark: Mark) =
        mark.pairingId == pairingId && mark.id == id && mark.sequence == sequence

    override fun toString() = "Receipt($outcome)"
}

/** Big endian. The only supported event type is a deliberate timestamped mark. */
object Contract {
    const val VERSION = 1
    private const val MARK = 1
    private const val RECEIPT = 2
    const val MARK_BYTES = 59
    const val RECEIPT_BYTES = 43

    private fun DataOutputStream.uuid(id: UUID) {
        writeLong(id.mostSignificantBits)
        writeLong(id.leastSignificantBits)
    }

    private fun DataInputStream.uuid() = UUID(readLong(), readLong())

    private fun encode(kind: Int, payload: DataOutputStream.() -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use {
            it.writeByte(VERSION)
            it.writeByte(kind)
            it.payload()
        }
        return out.toByteArray()
    }

    private fun <T> decode(
        bytes: ByteArray,
        size: Int,
        kind: Int,
        payload: DataInputStream.() -> T
    ): T {
        require(bytes.size == size)
        return DataInputStream(ByteArrayInputStream(bytes)).use {
            require(it.readUnsignedByte() == VERSION && it.readUnsignedByte() == kind)
            val result = it.payload()
            check(it.read() == -1)
            result
        }
    }

    fun encode(mark: Mark): ByteArray = encode(MARK) {
        uuid(mark.pairingId)
        uuid(mark.id)
        writeLong(mark.sequence)
        writeLong(mark.occurredAt.epochSecond)
        writeInt(mark.occurredAt.nano)
        writeInt(mark.offset.totalSeconds)
        writeByte(1)
    }

    fun mark(bytes: ByteArray): Mark = decode(bytes, MARK_BYTES, MARK) {
        val pairing = uuid()
        val id = uuid()
        val sequence = readLong()
        val seconds = readLong()
        val nanos = readInt()
        require(nanos in 0..999999999)
        val offset = ZoneOffset.ofTotalSeconds(readInt())
        require(readUnsignedByte() == 1)
        Mark(pairing, id, sequence, Instant.ofEpochSecond(seconds, nanos.toLong()), offset)
    }

    fun encode(reply: Receipt): ByteArray = encode(RECEIPT) {
        uuid(reply.pairingId)
        uuid(reply.id)
        writeLong(reply.sequence)
        writeByte(reply.outcome.code)
    }

    fun receipt(bytes: ByteArray): Receipt = decode(bytes, RECEIPT_BYTES, RECEIPT) {
        val pairing = uuid()
        val id = uuid()
        val sequence = readLong()
        val code = readUnsignedByte()
        Receipt(pairing, id, sequence, Outcome.entries.single { it.code == code })
    }
}
