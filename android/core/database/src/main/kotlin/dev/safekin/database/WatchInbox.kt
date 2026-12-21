package dev.safekin.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.withTransaction
import dev.safekin.checkin.Contract
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Outcome
import dev.safekin.checkin.Receipt
import dev.safekin.domain.Category
import java.security.MessageDigest
import java.util.UUID

data class WatchBinding(
    val pairingId: UUID,
    val route: String,
    val phonePin: String,
    val watchPin: String
) {
    init {
        require(pairingId.version() == 4 && route.length in 1..160)
        require(
            phonePin != watchPin &&
                listOf(phonePin, watchPin).all { Regex("[0-9a-f]{64}").matches(it) }
        )
    }

    override fun toString() = "WatchBinding(redacted)"
}

@Entity(
    foreignKeys =
        [ForeignKey(ProfileRow::class, ["id"], ["profile"], onDelete = ForeignKey.RESTRICT)]
)
internal data class WatchRow(
    @PrimaryKey val profile: Int = 1,
    val pairingId: String,
    val route: String,
    val phonePin: String,
    val watchPin: String,
    val sequence: Long = 0,
    val lastId: String? = null,
    val digest: ByteArray? = null
) {
    fun binding() = WatchBinding(UUID.fromString(pairingId), route, phonePin, watchPin)
}

suspend fun Vault.watchBinding(): WatchBinding? = dao.watch()?.binding()

suspend fun Vault.bindWatch(binding: WatchBinding) = db.withTransaction {
    val p = profile()
    check(p.onboarded)
    val old = dao.watch()
    if (old != null) {
        check(old.binding() == binding)
        return@withTransaction
    }
    dao.save(
        WatchRow(1, binding.pairingId.toString(), binding.route, binding.phonePin, binding.watchPin)
    )
    changed(p)
}

suspend fun Vault.unbindWatch(expected: UUID) = db.withTransaction {
    if (watchBinding()?.pairingId == expected) {
        dao.clearWatch()
        changed(profile())
    }
}

/**
 * The channel authenticates the peer. Recheck that exact binding in the same commit as the mark.
 */
suspend fun Vault.acceptMark(verified: WatchBinding, event: Mark): Receipt = db.withTransaction {
    val binding = dao.watch()
    if (binding == null || verified != binding.binding() || event.pairingId != verified.pairingId) {
        return@withTransaction event.receipt(Outcome.UNAUTHORIZED)
    }
    val fingerprint = MessageDigest.getInstance("SHA-256").digest(Contract.encode(event))
    val id = event.id.toString()
    val p = profile()
    val day = event.occurredAt.day(p.zone)
    val expired = day < p.cutoff(Category.MARKS, today(p))
    if (
        event.sequence == binding.sequence &&
        binding.lastId == id &&
        MessageDigest.isEqual(fingerprint, binding.digest)
    ) {
        val present = !expired && dao.moment(id) != null
        return@withTransaction event.receipt(if (present) Outcome.STORED else Outcome.REMOVED)
    }
    if (event.sequence != binding.sequence + 1 || id == binding.lastId || dao.moment(id) != null) {
        return@withTransaction event.receipt(Outcome.CONFLICT)
    }
    if (!expired) {
        val inserted =
            dao.add(
                MomentRow(
                    id,
                    day,
                    event.occurredAt.toString(),
                    event.offset.totalSeconds,
                    receivedAt = clock.instant().toString()
                )
            )
        check(inserted != -1L)
        changed(p)
    }
    dao.save(binding.copy(sequence = event.sequence, lastId = id, digest = fingerprint))
    event.receipt(if (expired) Outcome.REMOVED else Outcome.STORED)
}
