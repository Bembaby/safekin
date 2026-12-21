package dev.safekin.healthconnect

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import dev.safekin.domain.Access
import dev.safekin.domain.DeltaPage
import dev.safekin.domain.HealthPort
import dev.safekin.domain.Metric
import dev.safekin.domain.Mutation
import dev.safekin.domain.Pulse
import dev.safekin.domain.Reading
import dev.safekin.domain.RecordPage
import dev.safekin.domain.Recording
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Stage
import dev.safekin.domain.StepTotal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.reflect.KClass

private val Metric.record: KClass<out Record>
    get() =
        when (this) {
            Metric.STEPS -> StepsRecord::class
            Metric.SLEEP -> SleepSessionRecord::class
            Metric.HEART -> HeartRateRecord::class
        }

object AccessRequest {
    val history
        get() = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

    val background
        get() = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    fun read(metric: Metric) = HealthPermission.getReadPermission(metric.record)

    fun contract() = PermissionController.createRequestPermissionResultContract()

    fun settings() = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)
}

class HealthConnectPort(private val context: Context) : HealthPort {
    private val service by lazy { HealthConnectClient.getOrCreate(context.applicationContext) }

    override suspend fun access(): Access {
        if (HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) {
            return Access(false)
        }
        fun supports(code: Int) = service.features.getFeatureStatus(code) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        val grants = service.permissionController.getGrantedPermissions()
        val history = supports(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)
        val background = supports(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND)
        return Access(
            available = true,
            granted = Metric.entries.filter { AccessRequest.read(it) in grants }.toSet(),
            historySupported = history,
            history = history && AccessRequest.history in grants,
            backgroundSupported = background,
            background = background && AccessRequest.background in grants
        )
    }

    override suspend fun capture(metric: Metric): String =
        service.getChangesToken(ChangesTokenRequest(recordTypes = setOf(metric.record)))

    override suspend fun records(
        metric: Metric,
        from: Instant,
        until: Instant,
        page: String?
    ): RecordPage {
        val response =
            service.readRecords(
                ReadRecordsRequest(
                    recordType = metric.record,
                    timeRangeFilter = TimeRangeFilter.between(from, until),
                    pageSize = 250,
                    pageToken = page
                )
            )
        return RecordPage(response.records.map { normalize(it) }, response.pageToken)
    }

    override suspend fun changes(metric: Metric, token: String): DeltaPage {
        val result = service.getChanges(token)
        if (result.changesTokenExpired) return DeltaPage(emptyList(), "", false, true)
        return DeltaPage(
            result.changes.map {
                when (it) {
                    is UpsertionChange ->
                        Mutation.Put(normalize(it.record).also { r -> check(r.metric == metric) })

                    is DeletionChange -> Mutation.Remove(it.recordId)

                    else -> error("Unsupported change")
                }
            },
            result.nextChangesToken,
            result.hasMore
        )
    }

    override suspend fun combinedSteps(day: LocalDate, zone: ZoneId): StepTotal {
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        val result =
            service.aggregate(
                AggregateRequest(
                    metrics = setOf(StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(start, end)
                )
            )
        return StepTotal(
            result[StepsRecord.COUNT_TOTAL],
            result.dataOrigins.map { it.packageName }.toSet()
        )
    }
}

internal fun normalize(record: Record): Reading {
    data class Interval(
        val startTime: Instant,
        val endTime: Instant,
        val startZoneOffset: java.time.ZoneOffset?,
        val endZoneOffset: java.time.ZoneOffset?
    )
    val header =
        when (record) {
            is StepsRecord ->
                record.run { Interval(startTime, endTime, startZoneOffset, endZoneOffset) }

            is HeartRateRecord ->
                record.run { Interval(startTime, endTime, startZoneOffset, endZoneOffset) }

            is SleepSessionRecord ->
                record.run { Interval(startTime, endTime, startZoneOffset, endZoneOffset) }

            else -> error("Unsupported measurement")
        }
    val metadata = record.metadata
    val device =
        metadata.device?.let {
            listOfNotNull(it.manufacturer, it.model)
                .filter(String::isNotBlank)
                .joinToString(" ")
                .ifBlank { null }
        }
    val method =
        when (metadata.recordingMethod) {
            Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED -> Recording.AUTOMATIC
            Metadata.RECORDING_METHOD_ACTIVELY_RECORDED -> Recording.ACTIVE
            Metadata.RECORDING_METHOD_MANUAL_ENTRY -> Recording.MANUAL
            else -> Recording.UNKNOWN
        }
    val source = Source(metadata.dataOrigin.packageName, method, device)
    val metric =
        when (record) {
            is StepsRecord -> Metric.STEPS
            is HeartRateRecord -> Metric.HEART
            is SleepSessionRecord -> Metric.SLEEP
            else -> error("Unexpected record type")
        }
    return Reading(
        metadata.id,
        metric,
        source,
        header.startTime,
        header.endTime,
        header.startZoneOffset,
        header.endZoneOffset,
        metadata.clientRecordVersion.takeIf { metadata.clientRecordId != null },
        metadata.lastModifiedTime,
        (record as? StepsRecord)?.count,
        (record as? HeartRateRecord)?.samples?.map { Pulse(it.time, it.beatsPerMinute) }.orEmpty(),
        (record as? SleepSessionRecord)
            ?.stages
            ?.map { Stage(it.startTime, it.endTime, phase(it.stage)) }
            .orEmpty()
    )
}

private fun phase(type: Int) = when (type) {
    SleepSessionRecord.STAGE_TYPE_AWAKE -> SleepPhase.AWAKE
    SleepSessionRecord.STAGE_TYPE_SLEEPING -> SleepPhase.SLEEPING
    SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> SleepPhase.OUT_OF_BED
    SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepPhase.LIGHT
    SleepSessionRecord.STAGE_TYPE_DEEP -> SleepPhase.DEEP
    SleepSessionRecord.STAGE_TYPE_REM -> SleepPhase.REM
    SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> SleepPhase.AWAKE_IN_BED
    else -> SleepPhase.UNKNOWN
}
