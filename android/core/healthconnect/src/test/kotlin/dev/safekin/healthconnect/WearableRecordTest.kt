package dev.safekin.healthconnect

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Percentage
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.Temperature
import androidx.health.connect.client.units.TemperatureDelta
import androidx.health.connect.client.units.Velocity
import dev.safekin.domain.Metric
import dev.safekin.domain.Shape
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WearableRecordTest {
    private val at = Instant.parse("2026-11-04T03:00:00Z")
    private val until = at.plusSeconds(90)
    private val sampleTime = at.plusSeconds(1)
    private val offset = ZoneOffset.ofHours(-5)
    private val meta = Metadata.manualEntry()

    @Test
    fun allOptionalRecordTypesKeepTheirTimeBasisAndCanonicalUnit() {
        val checked = mutableSetOf<Metric>()
        fun verify(metric: Metric, input: Record, number: Double, qualifier: String? = null) {
            val span = input.measuredSpan()
            assertEquals(metric, recordMetrics.getValue(input::class))
            assertEquals(at, span.startTime)
            assertEquals(offset, span.startZoneOffset)
            assertEquals(if (metric.shape == Shape.POINT) at else until, span.endTime)
            assertEquals(if (metric.shape == Shape.POINT) offset else null, span.endZoneOffset)
            val sample = span.samples.single()
            assertEquals(if (metric.shape == Shape.SERIES) sampleTime else at, sample.at)
            assertEquals(number, sample.value, 0.000001)
            assertEquals(qualifier, sample.qualifier)
            if (metric ==
                Metric.BLOOD_PRESSURE
            ) {
                assertEquals(73.0, sample.diastolic)
            } else {
                assertNull(sample.diastolic)
            }
            if (metric ==
                Metric.SKIN_TEMPERATURE
            ) {
                assertEquals(34.0, sample.baselineC)
            } else {
                assertNull(sample.baselineC)
            }
            checked.add(metric)
        }
        verify(Metric.OXYGEN, OxygenSaturationRecord(at, offset, Percentage(97.5), meta), 97.5)
        verify(Metric.RESPIRATION, RespiratoryRateRecord(at, offset, 15.5, meta), 15.5)
        verify(Metric.RESTING_HEART, RestingHeartRateRecord(at, offset, 64, meta), 64.0)
        verify(Metric.HRV_RMSSD, HeartRateVariabilityRmssdRecord(at, offset, 32.1, meta), 32.1)
        verify(
            Metric.SKIN_TEMPERATURE,
            SkinTemperatureRecord(
                at,
                offset,
                until,
                null,
                meta,
                listOf(SkinTemperatureRecord.Delta(sampleTime, TemperatureDelta.celsius(-0.25))),
                Temperature.celsius(34.0),
                SkinTemperatureRecord.MEASUREMENT_LOCATION_WRIST
            ),
            -0.25,
            "WRIST"
        )
        verify(
            Metric.BODY_TEMPERATURE,
            BodyTemperatureRecord(at, offset, meta, Temperature.fahrenheit(98.6)),
            37.0,
            "UNKNOWN_SITE"
        )
        verify(
            Metric.BLOOD_PRESSURE,
            BloodPressureRecord(
                at,
                offset,
                meta,
                Pressure.millimetersOfMercury(118.0),
                Pressure.millimetersOfMercury(73.0),
                bodyPosition = BloodPressureRecord.BODY_POSITION_SITTING_DOWN,
                measurementLocation = BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_UPPER_ARM
            ),
            118.0,
            "LEFT_UPPER_ARM_SITTING"
        )
        verify(
            Metric.STEP_CADENCE,
            StepsCadenceRecord(
                at,
                offset,
                until,
                null,
                listOf(StepsCadenceRecord.Sample(sampleTime, 94.25)),
                meta
            ),
            94.25
        )
        verify(
            Metric.DISTANCE,
            DistanceRecord(at, offset, until, null, Length.kilometers(1.25), meta),
            1250.0
        )
        verify(
            Metric.SPEED,
            SpeedRecord(
                at,
                offset,
                until,
                null,
                listOf(SpeedRecord.Sample(sampleTime, Velocity.metersPerSecond(1.5))),
                meta
            ),
            1.5
        )
        verify(Metric.FLOORS, FloorsClimbedRecord(at, offset, until, null, 3.5, meta), 3.5)
        verify(
            Metric.ELEVATION,
            ElevationGainedRecord(at, offset, until, null, Length.meters(10.5), meta),
            10.5
        )
        verify(
            Metric.EXERCISE,
            ExerciseSessionRecord(
                at,
                offset,
                until,
                null,
                meta,
                ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
                title = "Private example",
                notes = "Excluded"
            ),
            1.5,
            "WALKING"
        )
        verify(
            Metric.ACTIVE_ENERGY,
            ActiveCaloriesBurnedRecord(
                at,
                offset,
                until,
                null,
                Energy.calories(12400.0),
                meta
            ),
            12.4
        )
        verify(
            Metric.TOTAL_ENERGY,
            TotalCaloriesBurnedRecord(
                at,
                offset,
                until,
                null,
                Energy.kilocalories(32.5),
                meta
            ),
            32.5
        )
        verify(
            Metric.POWER,
            PowerRecord(
                at,
                offset,
                until,
                null,
                listOf(PowerRecord.Sample(sampleTime, Power.watts(101.1))),
                meta
            ),
            101.1
        )
        verify(
            Metric.CYCLING_CADENCE,
            CyclingPedalingCadenceRecord(
                at,
                offset,
                until,
                null,
                listOf(CyclingPedalingCadenceRecord.Sample(sampleTime, 65.5)),
                meta
            ),
            65.5
        )
        verify(
            Metric.VO2_MAX,
            Vo2MaxRecord(
                at,
                offset,
                meta,
                32.5,
                Vo2MaxRecord.MEASUREMENT_METHOD_HEART_RATE_RATIO
            ),
            32.5,
            "HEART_RATE_RATIO"
        )
        verify(Metric.PUSHES, WheelchairPushesRecord(at, offset, until, null, 150, meta), 150.0)
        verify(Metric.WEIGHT, WeightRecord(at, offset, Mass.grams(72000.0), meta), 72.0)
        verify(Metric.BODY_FAT, BodyFatRecord(at, offset, Percentage(24.0), meta), 24.0)
        verify(Metric.LEAN_MASS, LeanBodyMassRecord(at, offset, Mass.kilograms(54.0), meta), 54.0)
        verify(Metric.BODY_WATER, BodyWaterMassRecord(at, offset, Mass.kilograms(40.0), meta), 40.0)
        verify(Metric.BONE_MASS, BoneMassRecord(at, offset, Mass.kilograms(3.0), meta), 3.0)
        verify(
            Metric.BASAL_ENERGY,
            BasalMetabolicRateRecord(
                at,
                offset,
                Power.kilocaloriesPerDay(1550.0),
                meta
            ),
            1550.0
        )
        assertEquals(Metric.entries.toSet() - Metric.standard, checked)
    }

    @Test
    fun permissionNamesMatchTheSdkIncludingTwoSharedGrants() {
        val expected = mapOf(
            Metric.OXYGEN to "OXYGEN_SATURATION",
            Metric.RESPIRATION to "RESPIRATORY_RATE",
            Metric.RESTING_HEART to "RESTING_HEART_RATE",
            Metric.HRV_RMSSD to "HEART_RATE_VARIABILITY",
            Metric.SKIN_TEMPERATURE to "SKIN_TEMPERATURE",
            Metric.BODY_TEMPERATURE to "BODY_TEMPERATURE",
            Metric.BLOOD_PRESSURE to "BLOOD_PRESSURE",
            Metric.STEP_CADENCE to "STEPS",
            Metric.DISTANCE to "DISTANCE",
            Metric.SPEED to "SPEED",
            Metric.FLOORS to "FLOORS_CLIMBED",
            Metric.ELEVATION to "ELEVATION_GAINED",
            Metric.EXERCISE to "EXERCISE",
            Metric.ACTIVE_ENERGY to "ACTIVE_CALORIES_BURNED",
            Metric.TOTAL_ENERGY to "TOTAL_CALORIES_BURNED",
            Metric.POWER to "POWER",
            Metric.CYCLING_CADENCE to "EXERCISE",
            Metric.VO2_MAX to "VO2_MAX",
            Metric.PUSHES to "WHEELCHAIR_PUSHES",
            Metric.WEIGHT to "WEIGHT",
            Metric.BODY_FAT to "BODY_FAT",
            Metric.LEAN_MASS to "LEAN_BODY_MASS",
            Metric.BODY_WATER to "BODY_WATER_MASS",
            Metric.BONE_MASS to "BONE_MASS",
            Metric.BASAL_ENERGY to "BASAL_METABOLIC_RATE"
        )
        for ((metric, permission) in expected) {
            assertEquals("android.permission.health.READ_$permission", AccessRequest.read(metric))
        }
        assertEquals(Metric.entries.size, recordMetrics.size)
        assertEquals(26, Metric.entries.map(AccessRequest::read).distinct().size)
    }
}
