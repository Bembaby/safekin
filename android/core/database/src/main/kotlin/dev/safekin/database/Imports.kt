package dev.safekin.database

import androidx.room.withTransaction
import dev.safekin.domain.Category
import dev.safekin.domain.Day
import dev.safekin.domain.ImportState
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.Metric
import dev.safekin.domain.Mutation
import dev.safekin.domain.Reading
import dev.safekin.domain.RefreshStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class Cursor(
    val state: ImportState,
    val token: String?,
    val scan: String?,
    val nextPage: String?,
    val until: Instant?
)

private fun CheckpointRow.cursor() = Cursor(model(), token, scanId, page, until?.instant())

suspend fun Vault.cursor(metric: Metric): Cursor =
    (dao.checkpoint(STORE, metric) ?: CheckpointRow(STORE, metric)).cursor()

suspend fun Vault.scan(
    metric: Metric,
    since: LocalDate,
    token: String,
    until: Instant,
    repair: Boolean
): Cursor = db.withTransaction {
    val p = profile()
    check(metric in p.imports)
    val previous = dao.checkpoint(STORE, metric)
    val next =
        CheckpointRow(
            STORE,
            metric,
            token,
            null,
            UUID.randomUUID().toString(),
            since.epoch(),
            until.toString(),
            clock.instant().toString(),
            previous?.completed,
            previous?.latest,
            if (repair) since.epoch() else previous?.repairBefore,
            RefreshStatus.RUNNING
        )
    dao.save(next)
    dao.save(p.copy(revision = p.revision + 1, saved = if (repair) null else p.saved).entity())
    next.cursor()
}

suspend fun Vault.status(metric: Metric, status: RefreshStatus): Cursor = db.withTransaction {
    val p = profile()
    val previous = dao.checkpoint(STORE, metric) ?: CheckpointRow(STORE, metric)
    val now = clock.instant().toString()
    val reset = status == RefreshStatus.DENIED || status == RefreshStatus.NEEDS_REPAIR
    val row =
        previous.copy(
            status = status,
            token = if (reset) null else previous.token,
            page = if (reset) null else previous.page,
            scanId = if (reset) null else previous.scanId,
            attempted = if (status == RefreshStatus.COMPLETE) previous.attempted else now,
            completed = if (status == RefreshStatus.COMPLETE) now else previous.completed
        )
    dao.save(row)
    dao.save(p.copy(revision = p.revision + 1, saved = if (reset) null else p.saved).entity())
    row.cursor()
}

private fun dayKey(metric: Metric, zone: ZoneId, day: Long) = "${metric.name}|${zone.id}|$day"

private suspend fun Vault.invalidate(p: LocalProfile, metric: Metric, dates: Set<Long>) {
    val cutoff = p.cutoff(Category.TOTALS, today(p))
    for (date in dates) {
        if (date < cutoff) continue
        val key = dayKey(metric, p.zone, date)
        val old = dao.day(key)
        dao.invalidate(key)
        dao.save(
            old?.copy(inputVersion = old.inputVersion + 1, dirty = true)
                ?: DayRow(key, metric, p.zone.id, date, 1)
        )
    }
}

private suspend fun Vault.affected(row: RecordRow, changed: MutableSet<Long>) {
    for (day in row.firstDay..row.lastDay) changed.add(day)
    dao.links(row.id).mapNotNullTo(changed) { dao.day(it)?.day }
}

private fun eligible(r: Reading, p: LocalProfile, current: LocalDate): Reading? {
    val cutoff = p.cutoff(Category.DETAILS, current)
    return when (r.metric) {
        Metric.HEART ->
            r.copy(pulses = r.pulses.filter { it.at.day(p.zone) >= cutoff }).takeIf {
                it.pulses.isNotEmpty()
            }

        Metric.STEPS -> r.takeIf { r.start.day(p.zone) >= cutoff }

        Metric.SLEEP -> {
            val end = r.end.day(p.zone)
            when {
                end < p.cutoff(Category.SESSIONS, current) -> null
                end < cutoff -> r.copy(stages = emptyList(), stagesExpired = true)
                else -> r
            }
        }

        else -> {
            val kept = r.samples.filter { it.at.day(p.zone) >= cutoff }
            if (kept.isEmpty()) null else r.copy(samples = kept)
        }
    }
}

private suspend fun Vault.applyReading(
    p: LocalProfile,
    incoming: Reading,
    scan: String?,
    affected: MutableSet<Long>
) {
    val old = dao.find(STORE, incoming.metric, incoming.id)
    val current = today(p)
    val reading = eligible(incoming, p, current)
    if (
        old != null &&
        reading != null &&
        old.start != null &&
        old.normalization == Day.NORMALIZATION
    ) {
        val same = payloads(listOf(old), p, current).singleOrNull() == reading
        if (same) {
            if (scan != null && old.lastScan != scan) dao.seen(old.id, scan)
            return
        }
    }
    if (old != null) affected(old, affected)
    val dates = incoming.dates(p.zone)
    dates.mapTo(affected) { it.epoch() }
    if (reading == null && dates.all { it.epoch() < p.cutoff(Category.TOTALS, current) }) {
        if (old != null) dao.remove(old)
        return
    }
    val record = (reading ?: incoming).entity(STORE, p.zone, clock.instant(), old, scan)
    val stored = if (reading == null) record.minimal() else record
    dao.add(WriterRow(STORE, stored.writer))
    val id =
        if (old == null) {
            dao.add(stored)
        } else {
            dao.clearSleep(old.id)
            dao.clearPulses(old.id)
            dao.clearSamples(old.id)
            dao.update(stored)
            old.id
        }
    if (reading == null) return
    if (reading.samples.isNotEmpty()) {
        dao.addSamples(
            reading.samples.mapIndexed { index, sample ->
                SampleRow(
                    id,
                    index,
                    sample.at.day(p.zone),
                    sample.at.toString(),
                    sample.value,
                    sample.diastolic,
                    sample.qualifier,
                    sample.baselineC
                )
            }
        )
    }
    if (reading.metric == Metric.SLEEP) {
        dao.add(SessionRow(id, record.lastDay < p.cutoff(Category.DETAILS, current)))
        dao.addStages(
            reading.stages.mapIndexed { i, s ->
                StageRow(id, i, s.start.toString(), s.end.toString(), s.type)
            }
        )
    }
    if (reading.metric == Metric.HEART) {
        dao.addPulses(
            reading.pulses.mapIndexed { i, s ->
                PulseRow(id, i, s.at.day(p.zone), s.at.toString(), s.bpm)
            }
        )
    }
}

/** Commit a single initial or delta page. A failure leaves both cursor and records untouched. */
suspend fun Vault.commit(
    expected: Cursor,
    changes: List<Mutation>,
    nextPage: String? = null,
    nextToken: String? = expected.token
): Cursor = db.withTransaction {
    val metric = expected.state.metric
    val p = profile()
    val prior = checkNotNull(dao.checkpoint(STORE, metric))
    check(prior.cursor() == expected && metric in p.imports && expected.token != null)
    val days = mutableSetOf<Long>()
    var unknown = false
    for (change in changes) {
        when (change) {
            is Mutation.Put -> {
                val reading = change.reading
                require(reading.metric == metric)
                applyReading(p, reading, prior.scanId, days)
            }

            is Mutation.Remove -> {
                val old = dao.find(STORE, metric, change.id)
                if (old == null) {
                    unknown = true
                } else {
                    affected(old, days)
                    dao.remove(old)
                }
            }
        }
    }
    val finish = prior.scanId != null && nextPage == null
    if (finish) {
        // Absence can imply removal only for complete interior days in the equivalent scope.
        val first = requireNotNull(prior.fromDay)
        val until = requireNotNull(prior.until).instant().day(p.zone)
        while (true) {
            val absent = dao.absent(STORE, metric, first, until, requireNotNull(prior.scanId))
            if (absent.isEmpty()) break
            for (row in absent) {
                affected(row, days)
                dao.remove(row)
            }
        }
    }
    invalidate(p, metric, days)
    val row =
        prior.copy(
            scanId = if (finish || unknown) null else prior.scanId,
            page = nextPage,
            token = if (unknown) null else nextToken,
            latest = if (days.isEmpty()) prior.latest else dao.latest(STORE, metric),
            status = if (unknown) RefreshStatus.NEEDS_REPAIR else RefreshStatus.RUNNING
        )
    dao.save(row)
    if (days.isNotEmpty() || unknown) changed(p)
    row.cursor()
}

class Rebuild
internal constructor(
    val metric: Metric,
    val date: LocalDate,
    val zone: ZoneId,
    val inputs: List<Reading>,
    val inputVersion: Long,
    val writer: String?,
    val unavailable: Boolean,
    internal val links: Map<Long, Long>
)

suspend fun Vault.pending(metric: Metric): List<LocalDate> =
    dao.dirty(profile().zone.id, metric).map { it.day.date() }

suspend fun Vault.newlyClosed(metric: Metric, today: LocalDate): List<LocalDate> =
    dao.closedDays(profile().zone.id, metric, today.epoch()).map { it.date() }

suspend fun Vault.inputs(metric: Metric, date: LocalDate): Rebuild? = db.withTransaction {
    val p = profile()
    val day = date.epoch()
    val current = today(p)
    if (day < p.cutoff(Category.TOTALS, current)) return@withTransaction null
    val key = dayKey(metric, p.zone, day)
    val version = dao.day(key)?.inputVersion ?: 0
    val rows =
        if (metric == Metric.STEPS) emptyList() else dao.records(STORE, metric, day, day, 10_001)
    val unavailable =
        rows.any { it.start == null } ||
            (!metric.comparable && day < p.cutoff(Category.DETAILS, current)) ||
            (metric == Metric.SLEEP && day < p.cutoff(Category.SESSIONS, current))
    val readings =
        if (unavailable) {
            emptyList()
        } else {
            payloads(rows, p, current).filter { date in it.dates(p.zone) }
        }
    val ids =
        readings
            .filter { metric != Metric.SLEEP || p.writer == null || it.source.writer == p.writer }
            .map { it.id }
            .toSet()
    Rebuild(
        metric,
        date,
        p.zone,
        readings,
        version,
        p.writer,
        unavailable,
        rows.filter { it.sourceId in ids }.associate { it.id to it.inputVersion }
    )
}

/** The version check closes the race between a slow SDK aggregate and an ID-only deletion. */
suspend fun Vault.save(rebuild: Rebuild, day: Day): Boolean = db.withTransaction {
    val p = profile()
    val metric = rebuild.metric
    require(day.metric == metric && day.date == rebuild.date)
    val ordinal = day.date.epoch()
    val key = dayKey(metric, rebuild.zone, ordinal)
    val state = dao.day(key) ?: DayRow(key, metric, p.zone.id, ordinal, 0)
    val current = today(p)
    if (
        state.inputVersion != rebuild.inputVersion ||
        p.zone != rebuild.zone ||
        p.writer != rebuild.writer ||
        metric !in p.imports ||
        ordinal < p.cutoff(Category.TOTALS, current) ||
        day.rule != Day.CALCULATION ||
        day.normalization != Day.NORMALIZATION ||
        day.eligibility != Day.ELIGIBILITY
    ) {
        return@withTransaction false
    }
    val expired = day.detailExpired || ordinal < p.cutoff(Category.DETAILS, current)
    val result = day.copy(
        detailExpired = expired,
        sleepDetail = day.sleepDetail.takeUnless { expired }
    )
    val old = dao.summaries(listOf(key)).singleOrNull()
    if (!state.dirty && state.model(old) == result) return@withTransaction true
    val next = state.copy(dirty = false, revision = state.revision + 1)
    dao.invalidate(key)
    dao.save(next)
    dao.save(result.entity(next, clock.instant()))
    dao.addLinks(rebuild.links.map { (id, version) -> SummaryLink(key, id, version) })
    changed(p)
    true
}
