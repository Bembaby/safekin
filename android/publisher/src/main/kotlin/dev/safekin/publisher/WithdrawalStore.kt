package dev.safekin.publisher

import dev.safekin.client.WithdrawalJournal
import dev.safekin.client.WithdrawalJournal.Pending
import dev.safekin.client.WithdrawalJournal.Scope
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/** Single restriction in the original fixed-width v1 format. It always outranks an upload. */
internal class WithdrawalStore(noBackup: File, alias: String = ALIAS) : WithdrawalJournal {
    private val file = PrivateJournalFile(noBackup, FILE, alias, ALIAS, 49)

    private fun load(): Pending? = file.read { plain ->
        check(plain.size == 33 || plain.size == 49)
        val input = ByteBuffer.wrap(plain)
        val scope =
            when (input.get().toInt()) {
                1 -> Scope.GRANT
                2 -> Scope.PUBLISHING
                else -> error("Unknown withdrawal scope.")
            }
        val request =
            Pending(
                input.uuid(),
                input.uuid(),
                scope,
                if (scope == Scope.GRANT) input.uuid() else null
            )
        check(!input.hasRemaining())
        request
    }

    override fun read(): Pending? = JournalLock.run { load() }

    override fun save(request: Pending): Unit = JournalLock.run {
        val existing = load()
        if (existing != null) {
            check(existing == request)
        } else {
            val one = request.scope() == Scope.GRANT
            val plain = ByteBuffer.allocate(if (one) 49 else 33)
            plain.put(if (one) 1.toByte() else 2.toByte())
            plain.uuid(request.owner())
            plain.uuid(request.device())
            if (one) plain.uuid(checkNotNull(request.grant()))
            file.write(plain.array())
            check(load() == request)
        }
    }

    override fun confirmed(request: Pending): Unit = JournalLock.run {
        check(load() == request)
        file.discard()
        check(load() == null)
    }

    private fun ByteBuffer.uuid() = UUID(long, long)

    private fun ByteBuffer.uuid(id: UUID) {
        putLong(id.mostSignificantBits)
        putLong(id.leastSignificantBits)
    }

    companion object {
        internal const val FILE = "withdrawal-v1"
        private const val ALIAS = "safekin.trial.publisher.withdrawal.v1"
    }
}
