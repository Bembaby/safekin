package dev.safekin.publisher

import dev.safekin.client.UploadJournal
import java.io.File
import java.nio.ByteBuffer

/**
 * Sealed progress for an explicitly approved demo. Restriction recovery never depends on reading
 * it.
 */
internal class UploadStore(
    noBackup: File,
    private val withdrawals: WithdrawalStore,
    alias: String = ALIAS
) : UploadJournal {
    private val file = PrivateJournalFile(noBackup, FILE, alias, ALIAS, UploadJournal.LIMIT)

    private fun load(): String? = file.read { bytes ->
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    }

    override fun read(): String? = JournalLock.run {
        check(withdrawals.read() == null)
        load()
    }

    override fun replace(expected: String?, replacement: String): Unit = JournalLock.run {
        check(withdrawals.read() == null && load() == expected)
        check(replacement.length in 1..UploadJournal.LIMIT)
        file.write(replacement.toByteArray(Charsets.UTF_8))
        check(load() == replacement)
    }

    // Only the restriction path calls this, including when the upload file has been damaged.
    override fun discard(): Unit = JournalLock.run { file.discard() }

    companion object {
        internal const val FILE = "delivery-v1"
        private const val ALIAS = "safekin.trial.publisher.delivery.v1"
    }
}
