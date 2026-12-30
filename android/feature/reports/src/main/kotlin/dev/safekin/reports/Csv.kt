package dev.safekin.reports

import dev.safekin.domain.Metric
import dev.safekin.domain.Reading
import dev.safekin.domain.Shape
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Visit
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.util.Locale

enum class Dataset(val filename: String, val title: String, val description: String) {
    DAILY(
        "daily.csv",
        "Daily summaries",
        "One row per date, measurement and source group, including gaps."
    ),
    PULSE(
        "heart_rate.csv",
        "Heart samples",
        "Timed samples grouped by origin, method and context. No wear-time estimate."
    ),
    CUFF(
        "blood_pressure.csv",
        "Manual cuff readings",
        "One paired reading in mmHg at its measurement time."
    ),
    SESSIONS(
        "sleep_sessions.csv",
        "Sleep sessions",
        "Assigned by end date. A session can begin before the period and include awake time."
    ),
    STAGES(
        "sleep_stages.csv",
        "Recorded sleep stages",
        "Intervals tied to this selection's numbered sessions. Missing stages are not inferred."
    ),
    WEARABLE(
        "wearable.csv",
        "Other wearable readings",
        "Selected point readings, timed samples and whole intervals. Coverage can be incomplete."
    ),
    ACTIVITY(
        "activity.csv",
        "Activity intervals",
        "Whole intervals within the selected dates can overlap. Never add these to the combined total."
    );

    fun available(visit: Visit): Boolean = when (this) {
        DAILY -> visit.selection.metrics.isNotEmpty()
        PULSE -> visit.observations.any { it.pulses.isNotEmpty() }
        CUFF -> visit.cuffs.isNotEmpty()
        SESSIONS -> visit.observations.any { it.metric == Metric.SLEEP }
        STAGES -> visit.selection.stageSummary && visit.observations.any { it.stages.isNotEmpty() }
        WEARABLE -> visit.observations.any { it.samples.isNotEmpty() }
        ACTIVITY -> visit.observations.any { it.metric == Metric.STEPS }
    }
}

/** Controlled codes only. No application labels, raw writing app, stable IDs or free text. */
private class Rows(
    val visit: Visit,
    val dataset: Dataset,
    columns: String,
    private val version: Int = 1
) {
    private val out = ByteArrayOutputStream()
    private val ends = mutableListOf<Int>()
    private val extra = columns.split(',')
    private val allowed = Regex("[a-zA-Z0-9][a-zA-Z0-9./:+_~-]{0,124}")
    private val signedInteger = Regex("-?[0-9]{1,9}")
    private val common =
        listOf("schema_version", "prepared_utc", "zone", "data_kind", "report_date")
    private val prefix =
        listOf(
            version.toString(),
            visit.prepared.toString(),
            visit.zone.id,
            if (visit.synthetic) "EXAMPLE" else "DEVICE"
        )

    init {
        append(common + extra)
    }

    private fun append(values: List<String>) {
        require(values.size == common.size + extra.size)
        for ((index, field) in values.withIndex()) {
            if (field.isEmpty()) continue
            val column = extra.getOrNull(index - common.size)
            if (column?.endsWith("_offset_seconds") == true && field.first() == '-') {
                require(signedInteger.matches(field) && field.toInt() in -64800..64800)
            } else if (column in numericColumns && field.startsWith('-')) {
                require(negativeDecimal.matches(field))
            } else {
                require(allowed.matches(field))
            }
        }
        val encoded = (values.joinToString(",") + "\r\n").toByteArray(Charsets.UTF_8)
        if (out.size() + encoded.size > MAX_BYTES || ends.size > 60_000) throw TooLarge()
        out.write(encoded)
        ends.add(out.size())
    }

    fun add(day: java.time.LocalDate, vararg fields: Any?) {
        require(day in visit.selection.period)
        append(
            prefix +
                day.toString() +
                fields.map { field ->
                    when (field) {
                        null -> ""

                        is Double -> {
                            require(field.isFinite())
                            if (dataset == Dataset.DAILY && version == 1) {
                                String.format(Locale.ROOT, "%.1f", field)
                            } else {
                                java.math.BigDecimal.valueOf(
                                    field
                                ).stripTrailingZeros().toPlainString()
                            }
                        }

                        is Enum<*> -> field.name

                        is Instant,
                        is Int,
                        is Long,
                        is Boolean,
                        is String -> field.toString()

                        else -> error("Unsupported column")
                    }
                }
        )
    }

    fun file() = PreparedFile(dataset.filename, "text/csv", out.toByteArray(), ends.toIntArray())
}

private val negativeDecimal = Regex("-[0-9]{1,15}(\\.[0-9]{1,99})?")
private val numericColumns = setOf("quantity", "low", "high", "baseline_c", "latest_value")

private val Metric.csvUnit: String
    get() = when (unit) {
        "%" -> "percent"
        "°C" -> "Cel"
        else -> unit
    }

private fun daily(visit: Visit): PreparedFile {
    val expanded = (visit.selection.stageSummary && Metric.SLEEP in visit.selection.metrics) ||
        visit.selection.metrics.any { it.shape != Shape.CORE }
    val fields = if (expanded) {
        ",stage_status,light_seconds,deep_seconds,rem_seconds,sleeping_unspecified_seconds," +
            "awake_seconds,awake_in_bed_seconds,out_of_bed_seconds,unclassified_seconds," +
            "qualifier,baseline_c,latest_value,latest_diastolic,first_utc,last_utc"
    } else {
        ""
    }
    val table =
        Rows(
            visit,
            Dataset.DAILY,
            "metric,quantity,unit,source,group_ref,method,context,samples," +
                "low,high,sessions,quality,eligible,exclusion," +
                "detail_expired,normalization_version," +
                "calculation_version,eligibility_version" + fields,
            if (expanded) 2 else 1
        )
    val groups = linkedMapOf<Any, Int>()
    for (day in visit.days.sortedWith(compareBy({ it.date }, { it.metric }))) {
        for (index in 0 until maxOf(day.heart.size, day.readings.size, 1)) {
            val heart = day.heart.getOrNull(index)
            val sample = day.readings.getOrNull(index)
            val source =
                when (day.metric) {
                    Metric.STEPS -> "COMBINED"

                    Metric.SLEEP -> "SESSION"

                    Metric.HEART -> "SAMPLE_MEDIAN"

                    Metric.BLOOD_PRESSURE -> "LATEST_PAIR"

                    else -> if (day.metric.shape == Shape.INTERVAL) {
                        "INTERVAL_MEDIAN"
                    } else {
                        "SAMPLE_MEDIAN"
                    }
                }
            val group = heart?.group ?: sample?.source ?: day.sources.takeIf { it.isNotEmpty() }
            val ref = group?.let { groups.getOrPut(it) { groups.size + 1 } }
            val reason =
                if (!day.metric.comparable && day.reason == null) {
                    "DESCRIPTIVE_ONLY"
                } else {
                    day.reason?.name
                }
            val detail = day.sleepDetail.takeIf { visit.selection.stageSummary }
            val stageStatus = when {
                !visit.selection.stageSummary || day.metric != Metric.SLEEP -> null
                day.detailExpired -> "EXPIRED"
                else -> detail?.status ?: day.reason?.name ?: "UNAVAILABLE"
            }
            val other = if (expanded) {
                arrayOf<Any?>(
                    stageStatus, detail?.seconds?.get(SleepPhase.LIGHT),
                    detail?.seconds?.get(SleepPhase.DEEP),
                    detail?.seconds?.get(SleepPhase.REM), detail?.seconds?.get(SleepPhase.SLEEPING),
                    detail?.seconds?.get(SleepPhase.AWAKE),
                    detail?.seconds?.get(SleepPhase.AWAKE_IN_BED),
                    detail?.seconds?.get(SleepPhase.OUT_OF_BED), detail?.unclassified,
                    sample?.source?.qualifier, sample?.source?.baselineC,
                    sample?.latest, sample?.diastolic,
                    sample?.first, sample?.last
                )
            } else {
                emptyArray<Any?>()
            }
            table.add(
                day.date,
                day.metric,
                heart?.median ?: sample?.median ?: sample?.latest ?: day.total,
                day.metric.csvUnit,
                source,
                ref,
                heart?.group?.method ?: sample?.source?.origin?.method,
                heart?.group?.context ?: sample?.source?.origin?.context,
                heart?.count ?: sample?.count,
                heart?.low ?: sample?.low,
                heart?.high ?: sample?.high,
                if (day.metric == Metric.SLEEP && day.sessions > 0) day.sessions else null,
                day.reason?.name ?: "RECORDED",
                day.usable,
                reason,
                day.detailExpired,
                day.normalization,
                day.rule,
                day.eligibility,
                *other
            )
        }
    }
    return table.file()
}

fun csv(visit: Visit, dataset: Dataset): PreparedFile {
    require(dataset.available(visit))
    fun date(at: Instant) = at.atZone(visit.zone).toLocalDate()
    val intervals = visit.observations.sortedWith(compareBy({ it.start }, { it.end }, { it.id }))
    val sessions = intervals.filter { it.metric == Metric.SLEEP }
    val groups = linkedMapOf<Source, Int>()
    fun ref(record: Reading) = groups.getOrPut(record.source) { groups.size + 1 }
    val origin = "source,group_ref,method,context,quality"
    val times = "start_utc,end_utc,original_start_offset_seconds,original_end_offset_seconds"
    return when (dataset) {
        Dataset.DAILY -> daily(visit)

        Dataset.WEARABLE -> Rows(
            visit,
            dataset,
            "metric,shape,time_utc,interval_end_utc," +
                "original_start_offset_seconds,original_end_offset_seconds," +
                "quantity,diastolic,unit,qualifier,baseline_c,$origin"
        ).apply {
            for (record in intervals) {
                for (sample in record.samples.sortedBy { it.at }) {
                    val interval = record.metric.shape == Shape.INTERVAL
                    add(
                        date(sample.at), record.metric, record.metric.shape, sample.at,
                        record.end.takeIf { interval }, record.startOffset?.totalSeconds,
                        record.endOffset?.totalSeconds, sample.value, sample.diastolic,
                        record.metric.csvUnit, sample.qualifier, sample.baselineC, "REPORTED",
                        ref(record), record.source.method,
                        record.source.context, if (interval) "MAY_OVERLAP" else "REPORTED"
                    )
                }
            }
        }.file()

        Dataset.CUFF ->
            Rows(
                visit,
                dataset,
                "measured_utc,original_offset_seconds,systolic,diastolic,unit,source,method,quality"
            )
                .apply {
                    visit.cuffs
                        .sortedBy { it.at }
                        .forEach { c ->
                            add(
                                date(c.at),
                                c.at,
                                c.offset.totalSeconds,
                                c.systolic,
                                c.diastolic,
                                "mmHg",
                                "MANUAL",
                                c.method,
                                "ENTERED"
                            )
                        }
                }
                .file()

        Dataset.PULSE ->
            Rows(visit, dataset, "time_utc,bpm,$origin")
                .apply {
                    for (r in intervals.filter { it.metric == Metric.HEART }) {
                        for (p in r.pulses.sortedBy { it.at }) {
                            add(
                                date(p.at),
                                p.at,
                                p.bpm,
                                "RECORDED",
                                ref(r),
                                r.source.method,
                                r.source.context,
                                "REPORTED"
                            )
                        }
                    }
                }
                .file()

        Dataset.ACTIVITY ->
            Rows(visit, dataset, "$times,quantity,unit,$origin")
                .apply {
                    for (r in intervals.filter { it.metric == Metric.STEPS }) {
                        add(
                            date(r.start),
                            r.start,
                            r.end,
                            r.startOffset?.totalSeconds,
                            r.endOffset?.totalSeconds,
                            r.steps,
                            "steps",
                            "INTERVAL",
                            ref(r),
                            r.source.method,
                            r.source.context,
                            "MAY_OVERLAP"
                        )
                    }
                }
                .file()

        Dataset.SESSIONS ->
            Rows(visit, dataset, "session_ref,$times,elapsed_seconds,$origin")
                .apply {
                    sessions.forEachIndexed { i, r ->
                        add(
                            date(r.end),
                            i + 1,
                            r.start,
                            r.end,
                            r.startOffset?.totalSeconds,
                            r.endOffset?.totalSeconds,
                            Duration.between(r.start, r.end).seconds,
                            "SESSION",
                            ref(r),
                            r.source.method,
                            r.source.context,
                            when {
                                !visit.selection.stageSummary -> "NOT_SELECTED"
                                r.stagesExpired -> "EXPIRED"
                                else -> requireNotNull(r.stageSummary).status
                            }
                        )
                    }
                }
                .file()

        Dataset.STAGES ->
            Rows(visit, dataset, "session_ref,start_utc,end_utc,phase,source,quality")
                .apply {
                    sessions.forEachIndexed { i, r ->
                        val issue = requireNotNull(r.stageSummary).issue
                        for (s in r.stages.sortedBy { it.start }) {
                            require(s.start >= r.start && s.end <= r.end && s.start < s.end)
                            add(
                                date(r.end),
                                i + 1,
                                s.start,
                                s.end,
                                s.type,
                                "STAGE",
                                issue?.name ?: "REPORTED"
                            )
                        }
                    }
                }
                .file()
    }
}
