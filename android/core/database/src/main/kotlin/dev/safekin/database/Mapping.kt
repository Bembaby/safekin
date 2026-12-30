package dev.safekin.database

import dev.safekin.domain.Category
import dev.safekin.domain.CheckIn
import dev.safekin.domain.Context
import dev.safekin.domain.Cuff
import dev.safekin.domain.Day
import dev.safekin.domain.HeartStats
import dev.safekin.domain.ImportState
import dev.safekin.domain.Issue
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.Metric
import dev.safekin.domain.Note
import dev.safekin.domain.OriginGroup
import dev.safekin.domain.Period
import dev.safekin.domain.Pulse
import dev.safekin.domain.Reading
import dev.safekin.domain.Recording
import dev.safekin.domain.Retention
import dev.safekin.domain.Sample
import dev.safekin.domain.SampleSource
import dev.safekin.domain.SampleStats
import dev.safekin.domain.Selection
import dev.safekin.domain.SleepDetail
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Source
import dev.safekin.domain.Stage
import dev.safekin.domain.Template
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal fun LocalDate.epoch() = toEpochDay()

internal fun Long.date(): LocalDate = LocalDate.ofEpochDay(this)

internal fun Instant.day(zone: ZoneId) = atZone(zone).toLocalDate().epoch()

internal fun String.instant(): Instant = Instant.parse(this)

internal fun Int.offset(): ZoneOffset = ZoneOffset.ofTotalSeconds(this)

private fun JSONArray.strings() = (0 until length()).map { getString(it) }

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONObject.optional(key: String): String? = if (isNull(key)) null else getString(key)

internal fun ProfileRow.model(): LocalProfile {
    val rules = JSONObject(retention)
    return LocalProfile(
        ZoneId.of(zone),
        revision,
        imports.split(',').filter(String::isNotBlank).map(Metric::valueOf).toSet(),
        appointment?.date(),
        writer,
        scenario,
        history,
        background,
        Category.entries.associateWith { category ->
            val policy = rules.optJSONObject(category.name)
            if (policy == null) {
                Retention(category.defaultMonths)
            } else {
                Retention(
                    policy.optional("months")?.toInt(),
                    policy.optional("cutoff")?.toLong()?.date()
                )
            }
        },
        selection?.let { readSelection(JSONObject(it)) },
        onboarded
    )
}

internal fun LocalProfile.entity(): ProfileRow {
    val policies = JSONObject()
    retention.forEach { (category, rule) ->
        policies.put(
            category.name,
            JSONObject()
                .put("months", rule.months?.toString())
                .put("cutoff", rule.applied?.epoch()?.toString())
        )
    }
    return ProfileRow(
        zone = zone.id,
        revision = revision,
        imports = imports.sorted().joinToString(",") { it.name },
        appointment = appointment?.epoch(),
        writer = writer,
        scenario = scenario,
        history = history,
        background = background,
        retention = policies.toString(),
        selection = saved?.json(),
        onboarded = onboarded
    )
}

private fun Selection.json() = JSONObject()
    .put("start", period.first.epoch())
    .put("end", period.last.epoch())
    .put("template", template.name)
    .put("metrics", JSONArray(metrics.map { it.name }))
    .put("cuff", includeCuff)
    .put("notes", JSONArray(noteIds.map { it.toString() }))
    .put("question", question)
    .put("name", name)
    .put("age", age?.toString())
    .put("compare", compare)
    .put("detail", detail)
    .put("stageSummary", stageSummary)
    .toString()

private fun readSelection(json: JSONObject) = Selection(
    Period(json.getLong("start").date(), json.getLong("end").date()),
    Template.valueOf(json.getString("template")),
    json.getJSONArray("metrics").strings().map(Metric::valueOf).toSet(),
    json.getBoolean("cuff"),
    json.getJSONArray("notes").strings().map(UUID::fromString).toSet(),
    json.getString("question"),
    json.getString("name"),
    json.optional("age")?.toInt(),
    json.getBoolean("compare"),
    json.getBoolean("detail"),
    json.optBoolean("stageSummary", json.getBoolean("detail"))
)

internal fun CheckpointRow.model() = ImportState(
    metric,
    status,
    attempted?.instant(),
    completed?.instant(),
    latest?.instant(),
    fromDay?.date(),
    repairBefore?.date()
)

internal fun Reading.entity(
    store: String,
    zone: ZoneId,
    now: Instant,
    old: RecordRow?,
    scan: String?
): RecordRow {
    val dates = dates(zone)
    return RecordRow(
        old?.id ?: 0,
        store,
        metric,
        id,
        source.writer,
        source.device,
        source.method,
        source.context,
        start.toString(),
        end.toString(),
        startOffset?.totalSeconds,
        endOffset?.totalSeconds,
        dates.minOrNull()?.epoch() ?: start.day(zone),
        dates.maxOrNull()?.epoch() ?: end.day(zone),
        version,
        modified?.toString(),
        now.toString(),
        steps,
        (old?.inputVersion ?: 0) + 1,
        scan
    )
}

internal fun RecordRow.model(
    pulses: List<PulseRow>,
    stages: List<StageRow>,
    samples: List<SampleRow>
): Reading = Reading(
    sourceId,
    metric,
    Source(writer, method, device, context),
    requireNotNull(start).instant(),
    requireNotNull(end).instant(),
    startOffset?.offset(),
    endOffset?.offset(),
    sourceVersion,
    modified?.instant(),
    steps,
    pulses.map { Pulse(it.at.instant(), it.bpm) },
    stages.map { Stage(it.start.instant(), it.end.instant(), it.phase) },
    samples.map { Sample(it.at.instant(), it.value, it.diastolic, it.qualifier, it.baselineC) }
)

private fun SleepDetail.json() = JSONObject()
    .put("issue", issue?.name)
    .put("unclassified", unclassified)
    .put("seconds", JSONObject(seconds.mapKeys { it.key.name }))

private fun JSONObject.sleepDetail(): SleepDetail {
    val totals = getJSONObject("seconds")
    return SleepDetail(
        SleepPhase.entries.filter { totals.has(it.name) }.associateWith { totals.getLong(it.name) },
        optional("unclassified")?.toLong(),
        optional("issue")?.let(Issue::valueOf)
    )
}

private fun SampleStats.json() = JSONObject()
    .put("writer", source.origin.writer)
    .put("device", source.origin.device)
    .put("method", source.origin.method.name)
    .put("context", source.origin.context.name)
    .put("qualifier", source.qualifier)
    .put("baseline", source.baselineC)
    .put("count", count)
    .put("latest", latest)
    .put("diastolic", diastolic)
    .put("low", low)
    .put("median", median)
    .put("high", high)

// Kept in group order but stored separately so expiry can remove precise times in one update.
private fun SampleStats.times() = JSONObject()
    .put("first", requireNotNull(first).toString())
    .put("last", requireNotNull(last).toString())

private fun JSONObject.sampleStats(times: JSONObject?) = SampleStats(
    SampleSource(
        Source(
            getString("writer"),
            Recording.valueOf(getString("method")),
            optional("device"),
            Context.valueOf(getString("context"))
        ),
        optional("qualifier"),
        optional("baseline")?.toDouble()
    ),
    getInt("count"), times?.getString("first")?.instant(), times?.getString("last")?.instant(),
    getDouble("latest"), optional("diastolic")?.toDouble(), optional("low")?.toDouble(),
    optional("median")?.toDouble(), optional("high")?.toDouble()
)

private fun HeartStats.json() = JSONObject()
    .put("writer", group.writer)
    .put("device", group.device)
    .put("method", group.method.name)
    .put("context", group.context.name)
    .put("low", low)
    .put("high", high)
    .put("median", median)
    .put("count", count)
    .put("first", first.toString())
    .put("last", last.toString())

private fun JSONObject.stats() = HeartStats(
    OriginGroup(
        getString("writer"),
        optional("device"),
        Recording.valueOf(getString("method")),
        Context.valueOf(getString("context"))
    ),
    getLong("low"),
    getLong("high"),
    getDouble("median"),
    getInt("count"),
    getString("first").instant(),
    getString("last").instant()
)

internal fun Day.entity(state: DayRow, now: Instant) = SummaryRow(
    state.key,
    total,
    JSONArray(sources.sorted()).toString(),
    reason,
    sessions,
    JSONArray(heart.map { it.json() }).toString(),
    detailExpired,
    state.inputVersion,
    state.revision,
    now.toString(),
    normalization,
    rule,
    eligibility,
    sleepDetail?.json()?.toString(),
    readings.takeIf { it.isNotEmpty() }?.let { JSONArray(it.map(SampleStats::json)).toString() },
    readings.takeIf { it.isNotEmpty() && !detailExpired }?.let {
        JSONArray(it.map(SampleStats::times)).toString()
    }
)

internal fun DayRow.model(row: SummaryRow?): Day {
    if (dirty || row == null || row.inputVersion != inputVersion) {
        return Day(day.date(), metric, null, emptySet(), Issue.PENDING)
    }
    return Day(
        day.date(),
        metric,
        row.total,
        JSONArray(row.sources).strings().toSet(),
        row.issue,
        row.sessions,
        JSONArray(row.pulseGroups).objects().map { it.stats() },
        row.expired,
        row.normalization,
        row.calculation,
        row.eligibility,
        row.stageTotals?.let { JSONObject(it).sleepDetail() },
        row.sampleGroups?.let {
            val times = row.sampleTimes?.let(::JSONArray)
            JSONArray(it).objects().mapIndexed { index, group ->
                group.sampleStats(times?.getJSONObject(index))
            }
        }.orEmpty()
    )
}

internal fun NoteRow.model() =
    Note(at.instant(), offset.offset(), entered.instant(), text, UUID.fromString(id))

internal fun CuffRow.model() =
    Cuff(at.instant(), offset.offset(), systolic, diastolic, method, UUID.fromString(id))

internal fun MomentRow.model() =
    CheckIn(UUID.fromString(id), at.instant(), offset.offset(), receivedAt?.instant())
