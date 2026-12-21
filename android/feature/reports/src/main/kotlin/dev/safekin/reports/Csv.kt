package dev.safekin.reports

import dev.safekin.domain.HeartStats
import dev.safekin.domain.Metric
import dev.safekin.domain.Reading
import dev.safekin.domain.Source
import dev.safekin.domain.Visit
import dev.safekin.domain.stages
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
        STAGES -> visit.observations.any { it.stages.isNotEmpty() }
        ACTIVITY -> visit.observations.any { it.metric == Metric.STEPS }
    }
}

/** Controlled codes only. No application labels, raw writing app, stable IDs or free text. */
private class Rows(val visit: Visit, val dataset: Dataset, columns: String) {
    private val out = ByteArrayOutputStream()
    private val ends = mutableListOf<Int>()
    private val extra = columns.split(',')
    private val allowed = Regex("[a-zA-Z0-9][a-zA-Z0-9./:+_~-]{0,124}")
    private val signedInteger = Regex("-?[0-9]{1,9}")
    private val common =
        listOf("schema_version", "prepared_utc", "zone", "data_kind", "report_date")
    private val prefix =
        listOf(
            "1",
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

                        is Double ->
                            String.format(
                                Locale.ROOT,
                                "%.1f",
                                field.also { require(it.isFinite() && it >= 0) }
                            )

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

private fun daily(visit: Visit): PreparedFile {
    val table =
        Rows(
            visit,
            Dataset.DAILY,
            "metric,quantity,unit,source,group_ref,method,context,samples," +
                "low,high,sessions,quality,eligible,exclusion," +
                "detail_expired,normalization_version,calculation_version,eligibility_version"
        )
    val groups = linkedMapOf<Any, Int>()
    for (day in visit.days.sortedWith(compareBy({ it.date }, { it.metric }))) {
        for (heart in day.heart.ifEmpty { listOf<HeartStats?>(null) }) {
            val source =
                when (day.metric) {
                    Metric.STEPS -> "COMBINED"
                    Metric.SLEEP -> "SESSION"
                    Metric.HEART -> "SAMPLE_MEDIAN"
                }
            val group = heart?.group ?: day.sources.takeIf { it.isNotEmpty() }
            val ref = group?.let { groups.getOrPut(it) { groups.size + 1 } }
            val reason =
                if (day.metric == Metric.HEART && day.reason == null) {
                    "DESCRIPTIVE_ONLY"
                } else {
                    day.reason?.name
                }
            table.add(
                day.date,
                day.metric,
                heart?.median ?: day.total,
                day.metric.unit,
                source,
                ref,
                heart?.group?.method,
                heart?.group?.context,
                heart?.count,
                heart?.low,
                heart?.high,
                if (day.metric == Metric.SLEEP && day.sessions > 0) day.sessions else null,
                day.reason?.name ?: "RECORDED",
                day.usable,
                reason,
                day.detailExpired,
                day.normalization,
                day.rule,
                day.eligibility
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
                            stages(r).issue?.name
                                ?: if (r.stages.isEmpty()) "NO_STAGES" else "REPORTED"
                        )
                    }
                }
                .file()

        Dataset.STAGES ->
            Rows(visit, dataset, "session_ref,start_utc,end_utc,phase,source,quality")
                .apply {
                    sessions.forEachIndexed { i, r ->
                        val issue = stages(r).issue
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
