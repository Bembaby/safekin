package dev.safekin.healthconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureMeasurementLocation
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import dev.safekin.domain.Metric
import dev.safekin.domain.Sample
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.reflect.KClass

internal val Metric.record: KClass<out Record>
    get() = when (this) {
        Metric.STEPS -> StepsRecord::class
        Metric.SLEEP -> SleepSessionRecord::class
        Metric.HEART -> HeartRateRecord::class
        Metric.OXYGEN -> OxygenSaturationRecord::class
        Metric.RESPIRATION -> RespiratoryRateRecord::class
        Metric.RESTING_HEART -> RestingHeartRateRecord::class
        Metric.HRV_RMSSD -> HeartRateVariabilityRmssdRecord::class
        Metric.SKIN_TEMPERATURE -> SkinTemperatureRecord::class
        Metric.BODY_TEMPERATURE -> BodyTemperatureRecord::class
        Metric.BLOOD_PRESSURE -> BloodPressureRecord::class
        Metric.STEP_CADENCE -> StepsCadenceRecord::class
        Metric.DISTANCE -> DistanceRecord::class
        Metric.SPEED -> SpeedRecord::class
        Metric.FLOORS -> FloorsClimbedRecord::class
        Metric.ELEVATION -> ElevationGainedRecord::class
        Metric.EXERCISE -> ExerciseSessionRecord::class
        Metric.ACTIVE_ENERGY -> ActiveCaloriesBurnedRecord::class
        Metric.TOTAL_ENERGY -> TotalCaloriesBurnedRecord::class
        Metric.POWER -> PowerRecord::class
        Metric.CYCLING_CADENCE -> CyclingPedalingCadenceRecord::class
        Metric.VO2_MAX -> Vo2MaxRecord::class
        Metric.PUSHES -> WheelchairPushesRecord::class
        Metric.WEIGHT -> WeightRecord::class
        Metric.BODY_FAT -> BodyFatRecord::class
        Metric.LEAN_MASS -> LeanBodyMassRecord::class
        Metric.BODY_WATER -> BodyWaterMassRecord::class
        Metric.BONE_MASS -> BoneMassRecord::class
        Metric.BASAL_ENERGY -> BasalMetabolicRateRecord::class
    }

internal val recordMetrics = Metric.entries.associateBy { it.record }

internal data class Span(
    val startTime: Instant,
    val endTime: Instant,
    val startZoneOffset: ZoneOffset?,
    val endZoneOffset: ZoneOffset?,
    val samples: List<Sample> = emptyList()
)

/** Read only the measurement fields. Ignore routes, free text, titles and external identifiers. */
internal fun Record.measuredSpan(): Span {
    fun point(at: Instant, offset: ZoneOffset?, samples: List<Sample>) =
        Span(at, at, offset, offset, samples)
    fun one(start: Instant, value: Double, qualifier: String? = null) =
        listOf(Sample(start, value, qualifier = qualifier))
    return when (this) {
        is HeartRateRecord -> Span(startTime, endTime, startZoneOffset, endZoneOffset)

        is StepsRecord -> Span(startTime, endTime, startZoneOffset, endZoneOffset)

        is SleepSessionRecord -> Span(startTime, endTime, startZoneOffset, endZoneOffset)

        is OxygenSaturationRecord -> point(time, zoneOffset, one(time, percentage.value))

        is RespiratoryRateRecord -> point(time, zoneOffset, one(time, rate))

        is RestingHeartRateRecord -> point(time, zoneOffset, one(time, beatsPerMinute.toDouble()))

        is HeartRateVariabilityRmssdRecord -> point(
            time,
            zoneOffset,
            one(time, heartRateVariabilityMillis)
        )

        is SkinTemperatureRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            deltas.map {
                Sample(
                    it.time,
                    it.delta.inCelsius,
                    qualifier = skinSite(measurementLocation),
                    baselineC = baseline?.inCelsius
                )
            }
        )

        is BodyTemperatureRecord -> point(
            time,
            zoneOffset,
            one(time, temperature.inCelsius, bodySite(measurementLocation))
        )

        is BloodPressureRecord -> point(
            time,
            zoneOffset,
            listOf(
                Sample(
                    time,
                    systolic.inMillimetersOfMercury,
                    diastolic.inMillimetersOfMercury,
                    pressureContext()
                )
            )
        )

        is StepsCadenceRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            samples.map {
                Sample(it.time, it.rate)
            }
        )

        is DistanceRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            one(startTime, distance.inMeters)
        )

        is SpeedRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            samples.map {
                Sample(it.time, it.speed.inMetersPerSecond)
            }
        )

        is FloorsClimbedRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            one(startTime, floors)
        )

        is ElevationGainedRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            one(startTime, elevation.inMeters)
        )

        is ExerciseSessionRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            one(
                startTime,
                Duration.between(startTime, endTime).toNanos() / 60e9,
                activity(exerciseType)
            )
        )

        is ActiveCaloriesBurnedRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            one(startTime, energy.inKilocalories)
        )

        is TotalCaloriesBurnedRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            one(startTime, energy.inKilocalories)
        )

        is PowerRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            samples.map {
                Sample(it.time, it.power.inWatts)
            }
        )

        is CyclingPedalingCadenceRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            samples.map {
                Sample(it.time, it.revolutionsPerMinute)
            }
        )

        is Vo2MaxRecord -> point(
            time,
            zoneOffset,
            one(time, vo2MillilitersPerMinuteKilogram, vo2Method(measurementMethod))
        )

        is WheelchairPushesRecord -> Span(
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            one(startTime, count.toDouble())
        )

        is WeightRecord -> point(time, zoneOffset, one(time, weight.inKilograms))

        is BodyFatRecord -> point(time, zoneOffset, one(time, percentage.value))

        is LeanBodyMassRecord -> point(time, zoneOffset, one(time, mass.inKilograms))

        is BodyWaterMassRecord -> point(time, zoneOffset, one(time, mass.inKilograms))

        is BoneMassRecord -> point(time, zoneOffset, one(time, mass.inKilograms))

        is BasalMetabolicRateRecord -> point(
            time,
            zoneOffset,
            one(time, basalMetabolicRate.inKilocaloriesPerDay)
        )

        else -> error("Unsupported measurement")
    }
}

private fun activity(type: Int) = when (type) {
    ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "WALKING"
    ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "RUNNING"
    ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "TREADMILL"
    ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "HIKING"
    ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "STRENGTH_TRAINING"
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "CYCLING"
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "STATIONARY_CYCLING"
    ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> "POOL_SWIM"
    ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "OPEN_WATER_SWIM"
    ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "YOGA"
    else -> "ACTIVITY_$type"
}

private fun skinSite(site: Int) = when (site) {
    SkinTemperatureRecord.MEASUREMENT_LOCATION_WRIST -> "WRIST"
    SkinTemperatureRecord.MEASUREMENT_LOCATION_FINGER -> "FINGER"
    SkinTemperatureRecord.MEASUREMENT_LOCATION_TOE -> "TOE"
    SkinTemperatureRecord.MEASUREMENT_LOCATION_UNKNOWN -> "UNKNOWN_SITE"
    else -> "SITE_$site"
}

private fun bodySite(site: Int) = when (site) {
    BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_WRIST -> "WRIST"
    BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_EAR -> "EAR"
    BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_MOUTH -> "MOUTH"
    BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_FOREHEAD -> "FOREHEAD"
    BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_ARMPIT -> "ARMPIT"
    BodyTemperatureMeasurementLocation.MEASUREMENT_LOCATION_UNKNOWN -> "UNKNOWN_SITE"
    else -> "SITE_$site"
}

private fun BloodPressureRecord.pressureContext(): String {
    val site = when (measurementLocation) {
        BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_WRIST -> "LEFT_WRIST"
        BloodPressureRecord.MEASUREMENT_LOCATION_RIGHT_WRIST -> "RIGHT_WRIST"
        BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_UPPER_ARM -> "LEFT_UPPER_ARM"
        BloodPressureRecord.MEASUREMENT_LOCATION_RIGHT_UPPER_ARM -> "RIGHT_UPPER_ARM"
        BloodPressureRecord.MEASUREMENT_LOCATION_UNKNOWN -> "UNKNOWN_SITE"
        else -> "SITE_$measurementLocation"
    }
    val position = when (bodyPosition) {
        BloodPressureRecord.BODY_POSITION_STANDING_UP -> "STANDING"
        BloodPressureRecord.BODY_POSITION_SITTING_DOWN -> "SITTING"
        BloodPressureRecord.BODY_POSITION_LYING_DOWN -> "LYING"
        BloodPressureRecord.BODY_POSITION_RECLINING -> "RECLINING"
        BloodPressureRecord.BODY_POSITION_UNKNOWN -> "UNKNOWN_POSITION"
        else -> "POSITION_$bodyPosition"
    }
    return "${site}_$position"
}

private fun vo2Method(method: Int) = when (method) {
    Vo2MaxRecord.MEASUREMENT_METHOD_METABOLIC_CART -> "METABOLIC_CART"
    Vo2MaxRecord.MEASUREMENT_METHOD_HEART_RATE_RATIO -> "HEART_RATE_RATIO"
    Vo2MaxRecord.MEASUREMENT_METHOD_COOPER_TEST -> "COOPER_TEST"
    Vo2MaxRecord.MEASUREMENT_METHOD_MULTISTAGE_FITNESS_TEST -> "MULTISTAGE_FITNESS_TEST"
    Vo2MaxRecord.MEASUREMENT_METHOD_ROCKPORT_FITNESS_TEST -> "ROCKPORT_FITNESS_TEST"
    Vo2MaxRecord.MEASUREMENT_METHOD_OTHER -> "OTHER"
    else -> "METHOD_$method"
}
