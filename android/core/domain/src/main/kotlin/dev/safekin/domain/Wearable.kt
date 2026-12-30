package dev.safekin.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A point uses its exact time. A value covering an interval uses the interval start. */
data class Sample(
    val at: Instant,
    val value: Double,
    val diastolic: Double? = null,
    val qualifier: String? = null,
    val baselineC: Double? = null
) {
    init {
        require(
            value.isFinite() && diastolic?.isFinite() != false && baselineC?.isFinite() != false
        )
        require(qualifier == null || code.matches(qualifier))
    }

    internal fun validFor(metric: Metric): Boolean =
        (diastolic != null) == (metric == Metric.BLOOD_PRESSURE) &&
            (baselineC == null || metric == Metric.SKIN_TEMPERATURE) &&
            when (metric) {
                Metric.OXYGEN, Metric.BODY_FAT -> value in 0.0..100.0
                Metric.SKIN_TEMPERATURE, Metric.BODY_TEMPERATURE -> true
                else -> value >= 0 && (diastolic == null || diastolic >= 0)
            }

    private companion object {
        val code = Regex("[A-Z][A-Z0-9_]{0,63}")
    }
}

data class SampleSource(val origin: Source, val qualifier: String?, val baselineC: Double?)

data class SampleStats(
    val source: SampleSource,
    val count: Int,
    val first: Instant?,
    val last: Instant?,
    val latest: Double,
    val diastolic: Double?,
    val low: Double?,
    val median: Double?,
    val high: Double?
)

/** Per-record descriptions only. Never add overlapping intervals or synthesize a pressure pair. */
fun summarizeSamples(
    metric: Metric,
    date: LocalDate,
    records: List<Reading>,
    zone: ZoneId,
    today: LocalDate
): Day {
    require(metric.shape != Shape.CORE)
    val grouped = linkedMapOf<SampleSource, MutableList<Sample>>()
    for (record in records) {
        if (record.metric != metric) continue
        for (sample in record.samples) {
            if (sample.at.atZone(zone).toLocalDate() != date) continue
            val key = SampleSource(record.source, sample.qualifier, sample.baselineC)
            grouped.getOrPut(key) { mutableListOf() }.add(sample)
        }
    }
    val stats = grouped.map { (key, samples) ->
        val last = samples.maxBy { it.at }
        val values = if (metric ==
            Metric.BLOOD_PRESSURE
        ) {
            emptyList()
        } else {
            samples.map { it.value }.sorted()
        }
        val median = if (values.isEmpty()) {
            null
        } else {
            values[(values.size - 1) / 2] / 2.0 + values[values.size / 2] / 2.0
        }
        SampleStats(
            key, samples.size, samples.minOf { it.at }, last.at, last.value, last.diastolic,
            values.firstOrNull(), median, values.lastOrNull()
        )
    }
    val reason = when {
        stats.isEmpty() -> Issue.MISSING
        date >= today -> Issue.PROVISIONAL
        else -> null
    }
    return Day(
        date,
        metric,
        null,
        grouped.keys.mapTo(mutableSetOf()) {
            it.origin.writer
        },
        reason,
        readings = stats
    )
}
