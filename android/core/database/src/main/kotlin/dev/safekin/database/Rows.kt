package dev.safekin.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.safekin.domain.Context
import dev.safekin.domain.CuffMethod
import dev.safekin.domain.Day
import dev.safekin.domain.Issue
import dev.safekin.domain.Metric
import dev.safekin.domain.Recording
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.SleepPhase

@Entity
internal data class ProfileRow(
    @PrimaryKey val id: Int = 1,
    val zone: String,
    val revision: Long = 0,
    val imports: String = "",
    val appointment: Long? = null,
    val writer: String? = null,
    val scenario: Int = 0,
    val history: Boolean = false,
    val background: Boolean = false,
    val retention: String = "{}",
    val selection: String? = null,
    val onboarded: Boolean = false,
    val rules: String = RULES
)

internal const val RULES = "normalization-1,calculation-1,eligibility-1"

@Entity(
    foreignKeys =
        [ForeignKey(ProfileRow::class, ["id"], ["profile"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("profile")]
)
internal data class StoreRow(@PrimaryKey val id: String, val profile: Int = 1)

@Entity(
    primaryKeys = ["store", "writer"],
    foreignKeys = [ForeignKey(StoreRow::class, ["id"], ["store"], onDelete = ForeignKey.RESTRICT)]
)
internal data class WriterRow(val store: String, val writer: String)

@Entity(
    primaryKeys = ["store", "metric"],
    foreignKeys = [ForeignKey(StoreRow::class, ["id"], ["store"], onDelete = ForeignKey.RESTRICT)]
)
internal data class CheckpointRow(
    val store: String,
    val metric: Metric,
    val token: String? = null,
    val page: String? = null,
    val scanId: String? = null,
    val fromDay: Long? = null,
    val until: String? = null,
    val attempted: String? = null,
    val completed: String? = null,
    val latest: String? = null,
    val repairBefore: Long? = null,
    val status: RefreshStatus = RefreshStatus.NEVER
)

@Entity(
    foreignKeys =
        [
            ForeignKey(
                WriterRow::class,
                ["store", "writer"],
                ["store", "writer"],
                onDelete = ForeignKey.RESTRICT
            )
        ],
    indices =
        [
            Index("store", "writer"),
            Index("store", "metric", "sourceId", unique = true),
            Index("metric", "firstDay"),
            Index("metric", "lastDay")
        ]
)
internal data class RecordRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val store: String,
    val metric: Metric,
    val sourceId: String,
    val writer: String,
    val device: String?,
    val method: Recording,
    val context: Context,
    val start: String?,
    val end: String?,
    val startOffset: Int?,
    val endOffset: Int?,
    val firstDay: Long,
    val lastDay: Long,
    val sourceVersion: Long?,
    val modified: String?,
    val imported: String,
    val steps: Long?,
    val inputVersion: Long,
    val lastScan: String?,
    val normalization: Int = Day.NORMALIZATION
)

@Entity(
    primaryKeys = ["recordId", "ordinal"],
    foreignKeys =
        [ForeignKey(RecordRow::class, ["id"], ["recordId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("recordId", "at"), Index("day")]
)
internal data class PulseRow(
    val recordId: Long,
    val ordinal: Int,
    val day: Long,
    val at: String,
    val bpm: Long,
    val normalization: Int = Day.NORMALIZATION
)

@Entity(
    primaryKeys = ["recordId", "ordinal"],
    foreignKeys =
        [ForeignKey(RecordRow::class, ["id"], ["recordId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("day")]
)
internal data class SampleRow(
    val recordId: Long,
    val ordinal: Int,
    val day: Long,
    val at: String,
    val value: Double,
    val diastolic: Double?,
    val qualifier: String?,
    val baselineC: Double?
)

@Entity(
    foreignKeys =
        [ForeignKey(RecordRow::class, ["id"], ["recordId"], onDelete = ForeignKey.CASCADE)]
)
internal data class SessionRow(@PrimaryKey val recordId: Long, val stagesExpired: Boolean = false)

@Entity(
    primaryKeys = ["sessionId", "ordinal"],
    foreignKeys =
        [ForeignKey(SessionRow::class, ["recordId"], ["sessionId"], onDelete = ForeignKey.CASCADE)]
)
internal data class StageRow(
    val sessionId: Long,
    val ordinal: Int,
    val start: String,
    val end: String,
    val phase: SleepPhase
)

@Entity(
    foreignKeys =
        [ForeignKey(ProfileRow::class, ["id"], ["profile"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("profile", "day")]
)
internal data class CuffRow(
    @PrimaryKey val id: String,
    val day: Long,
    val at: String,
    val offset: Int,
    val systolic: Int,
    val diastolic: Int,
    val method: CuffMethod,
    val profile: Int = 1,
    val normalization: Int = Day.NORMALIZATION
)

@Entity(
    foreignKeys =
        [ForeignKey(ProfileRow::class, ["id"], ["profile"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("profile", "day")]
)
internal data class NoteRow(
    @PrimaryKey val id: String,
    val day: Long,
    val at: String,
    val offset: Int,
    val entered: String,
    val text: String,
    val profile: Int = 1
)

@Entity(
    foreignKeys =
        [ForeignKey(ProfileRow::class, ["id"], ["profile"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("profile", "day")]
)
internal data class MomentRow(
    @PrimaryKey val id: String,
    val day: Long,
    val at: String,
    val offset: Int,
    val profile: Int = 1,
    val receivedAt: String? = null
)

@Entity(
    foreignKeys =
        [ForeignKey(ProfileRow::class, ["id"], ["profile"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("profile", "metric", "zone", "day", unique = true), Index("dirty", "day")]
)
internal data class DayRow(
    @PrimaryKey val key: String,
    val metric: Metric,
    val zone: String,
    val day: Long,
    val inputVersion: Long,
    val dirty: Boolean = true,
    val revision: Long = 0,
    val profile: Int = 1
)

@Entity(
    foreignKeys = [ForeignKey(DayRow::class, ["key"], ["dayKey"], onDelete = ForeignKey.CASCADE)]
)
internal data class SummaryRow(
    @PrimaryKey val dayKey: String,
    val total: Long?,
    val sources: String,
    val issue: Issue?,
    val sessions: Int,
    val pulseGroups: String,
    val expired: Boolean,
    val inputVersion: Long,
    val revision: Long,
    val calculated: String,
    val normalization: Int,
    val calculation: Int,
    val eligibility: Int,
    val stageTotals: String? = null,
    val sampleGroups: String? = null,
    val sampleTimes: String? = null
)

@Entity(
    primaryKeys = ["dayKey", "recordId"],
    foreignKeys =
        [
            ForeignKey(SummaryRow::class, ["dayKey"], ["dayKey"], onDelete = ForeignKey.CASCADE),
            ForeignKey(RecordRow::class, ["id"], ["recordId"], onDelete = ForeignKey.CASCADE)
        ],
    indices = [Index("recordId", "dayKey")]
)
internal data class SummaryLink(val dayKey: String, val recordId: Long, val inputVersion: Long)
