package dev.safekin.database

import android.content.Context as AndroidContext
import androidx.room.withTransaction
import dev.safekin.domain.Category
import dev.safekin.domain.CheckIn
import dev.safekin.domain.Context
import dev.safekin.domain.Cuff
import dev.safekin.domain.History
import dev.safekin.domain.Issue
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.Metric
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import dev.safekin.domain.Reading
import dev.safekin.domain.Recording
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Retention
import dev.safekin.domain.Selection
import dev.safekin.domain.Shape
import dev.safekin.domain.Visit
import dev.safekin.domain.buildVisit
import dev.safekin.domain.sleep
import java.io.Closeable
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class SelectionTooLarge : IllegalArgumentException("Narrow the chosen dates")

class StaleSelection : IllegalStateException("Review the updated selection")

internal const val STORE = "primary"
private const val MAX_RECORDS = 10_000
private const val MAX_CHILDREN = 60_000

/** The Room implementation and all storage identifiers stay behind this boundary. */
class Vault
private constructor(
    internal val db: VaultDatabase,
    private val bytes: ByteArray,
    internal val clock: Clock
) : Closeable {
    internal val dao
        get() = db.history()

    override fun close() {
        db.close()
        bytes.fill(0)
    }

    companion object {
        suspend fun open(
            context: AndroidContext,
            clock: Clock,
            initialZone: ZoneId,
            profile: String = "default"
        ): Vault = withContext(Dispatchers.IO) {
            val (db, key) = VaultKeys.open(context, profile)
            val vault = Vault(db, key, clock)
            try {
                db.withTransaction {
                    val dao = db.history()
                    val old = dao.profile()
                    if (old == null) {
                        dao.save(ProfileRow(zone = initialZone.id))
                    } else if (old.rules != RULES) {
                        dao.clearDays()
                        dao.clearCheckpoints()
                        dao.save(
                            old.copy(
                                revision = old.revision + 1,
                                selection = null,
                                rules = RULES
                            )
                        )
                    }
                    dao.add(StoreRow(STORE))
                    // Reconcile older checkpoints once when opening the encrypted database.
                    var repaired = false
                    for (cursor in dao.checkpoints(STORE)) {
                        val end = dao.latest(STORE, cursor.metric)
                        if (end != cursor.latest) {
                            dao.save(cursor.copy(latest = end))
                            repaired = true
                        }
                    }
                    if (repaired) vault.changed(vault.profile())
                }
                vault.enforceRetention()
                vault
            } catch (failure: Throwable) {
                vault.close()
                throw failure
            }
        }
    }

    fun revisions(): Flow<Long> = dao.revisions()

    suspend fun profile(): LocalProfile = checkNotNull(dao.profile()).model()

    internal suspend fun changed(current: LocalProfile) {
        dao.save(current.copy(revision = current.revision + 1, saved = null).entity())
    }

    suspend fun preferences(
        imports: Set<Metric>,
        history: Boolean,
        background: Boolean,
        writer: String?,
        appointment: LocalDate?,
        onboarded: Boolean = true
    ) = db.withTransaction {
        val p = profile()
        require(appointment == null || appointment <= today(p))
        val updated =
            p.copy(
                imports = imports,
                history = history,
                background = background,
                writer = writer,
                appointment = appointment,
                onboarded = onboarded
            )
        if (p != updated) {
            if (p.history != history || p.imports != imports) {
                for (cursor in dao.checkpoints(STORE)) {
                    if (cursor.metric !in imports || p.history != history) {
                        dao.save(
                            cursor.copy(
                                token = null,
                                scanId = null,
                                page = null,
                                status =
                                    if (cursor.metric in imports) {
                                        RefreshStatus.NEEDS_REPAIR
                                    } else {
                                        RefreshStatus.DENIED
                                    }
                            )
                        )
                    }
                }
            }
            if (p.writer != writer) {
                dao.invalidateSleep()
            }
            changed(updated)
        }
    }

    fun today(p: LocalProfile): LocalDate = clock.instant().atZone(p.zone).toLocalDate()

    suspend fun selectExample(index: Int) = db.withTransaction {
        val p = profile()
        if (p.scenario != index) changed(p.copy(scenario = index))
    }

    suspend fun saveSelection(selection: Selection, expected: Long) = db.withTransaction {
        val p = profile()
        if (p.revision != expected) throw StaleSelection()
        dao.save(p.copy(saved = selection).entity())
    }

    suspend fun note(note: Note) = db.withTransaction {
        val p = profile()
        val day = note.event.day(p.zone)
        require(note.event <= clock.instant() && day >= p.cutoff(Category.JOURNAL, today(p)))
        dao.save(
            NoteRow(
                note.id.toString(),
                day,
                note.event.toString(),
                note.offset.totalSeconds,
                note.entered.toString(),
                note.text
            )
        )
        changed(p)
    }

    suspend fun cuff(reading: Cuff) = db.withTransaction {
        val p = profile()
        val day = reading.at.day(p.zone)
        require(reading.at <= clock.instant() && day >= p.cutoff(Category.CUFF, today(p)))
        dao.save(
            CuffRow(
                reading.id.toString(),
                day,
                reading.at.toString(),
                reading.offset.totalSeconds,
                reading.systolic,
                reading.diastolic,
                reading.method
            )
        )
        changed(p)
    }

    suspend fun addMoment(mark: CheckIn) = db.withTransaction {
        val p = profile()
        val day = mark.at.day(p.zone)
        require(day >= p.cutoff(Category.MARKS, today(p)))
        if (
            dao.add(
                MomentRow(mark.id.toString(), day, mark.at.toString(), mark.offset.totalSeconds)
            ) != -1L
        ) {
            changed(p)
        }
    }

    suspend fun remove(category: Category, id: UUID) = db.withTransaction {
        when (category) {
            Category.JOURNAL -> dao.removeNote(id.toString())
            Category.CUFF -> dao.removeCuff(id.toString())
            Category.MARKS -> dao.removeMoment(id.toString())
            else -> throw IllegalArgumentException()
        }
        changed(profile())
    }

    suspend fun erase() = db.withTransaction {
        val old = profile()
        dao.clearWatch()
        dao.clearDays()
        dao.clearCheckpoints()
        dao.clearRecords()
        dao.clearWriters()
        dao.pruneCuff(Long.MAX_VALUE)
        dao.pruneNotes(Long.MAX_VALUE)
        dao.pruneMoments(Long.MAX_VALUE)
        dao.save(ProfileRow(zone = old.zone.id, revision = old.revision + 1))
    }

    /** Overview and daily history never need manual readings, note text or marks. */
    suspend fun history(period: Period): History = readRange(period, null)

    private suspend fun readRange(period: Period, selection: Selection?): History =
        db.withTransaction {
            val p = profile()
            val start = period.first.epoch()
            val end = period.last.epoch()
            val current = today(p)
            val cursors = dao.checkpoints(STORE).associate { it.metric to it.model() }
            val states = dao.days(p.zone.id, maxOf(start, p.cutoff(Category.TOTALS, current)), end)
                .filter { selection == null || it.metric in selection.metrics }
            val rows =
                states
                    .map { it.key }
                    .chunked(400)
                    .flatMap { dao.summaries(it) }
                    .associateBy { it.dayKey }
            val selected = selection?.noteIds.orEmpty()
            if (selected.size > 1_000) throw SelectionTooLarge()
            val notes =
                selected.map(UUID::toString).chunked(400).flatMap {
                    dao.notes(maxOf(start, p.cutoff(Category.JOURNAL, current)), end, it)
                }
            if (notes.size != selected.size) throw StaleSelection()
            val cuffs =
                if (selection?.includeCuff == true) {
                    dao.cuffs(maxOf(start, p.cutoff(Category.CUFF, current)), end)
                } else {
                    emptyList()
                }
            if (cuffs.size > 1_000) throw SelectionTooLarge()
            History(
                p,
                states.map { state ->
                    val original = rows[state.key]
                    val row = if (state.day < p.cutoff(Category.DETAILS, current)) {
                        original?.copy(expired = true, stageTotals = null, sampleTimes = null)
                    } else {
                        original
                    }
                    val day = state.model(row)
                    val unknownBefore = cursors[state.metric]?.repairBefore
                    if (unknownBefore != null && day.date < unknownBefore) {
                        day.copy(
                            total = null,
                            sessions = 0,
                            sources = emptySet(),
                            heart = emptyList(),
                            readings = emptyList(),
                            sleepDetail = null,
                            reason = Issue.UNVERIFIED
                        )
                    } else if (day.metric == Metric.SLEEP && day.total != null) {
                        val expired =
                            day.detailExpired || state.day < p.cutoff(Category.DETAILS, current) ||
                                state.day < p.cutoff(Category.SESSIONS, current)
                        when {
                            expired -> day.copy(detailExpired = true, sleepDetail = null)

                            selection?.stageSummary == false -> day.copy(sleepDetail = null)

                            day.sleepDetail != null || day.sources.size != 1 -> day

                            else -> {
                                // Older databases have the original stages but no daily breakdown.
                                val sessions = dao.records(
                                    STORE,
                                    Metric.SLEEP,
                                    state.day,
                                    state.day,
                                    MAX_RECORDS + 1
                                )
                                val rebuilt =
                                    sleep(
                                        day.date,
                                        payloads(sessions, p, current),
                                        p.zone,
                                        current,
                                        p.writer
                                    )
                                if (rebuilt.total == day.total && rebuilt.sources == day.sources &&
                                    rebuilt.sessions == day.sessions
                                ) {
                                    day.copy(sleepDetail = rebuilt.sleepDetail)
                                } else {
                                    day
                                }
                            }
                        }
                    } else {
                        day
                    }
                },
                cursors,
                notes.map { it.model() }.sortedBy { it.event },
                cuffs.map { it.model() },
                dao.sleepWriters(STORE).toSet()
            )
        }

    /** Limit a visit before materializing detailed records. No truncation on overflow. */
    suspend fun visit(selection: Selection, synthetic: Boolean): Visit {
        val p = profile()
        val now = clock.instant()
        val period = selection.period
        val history = readRange(period, selection)
        val candidates = mutableListOf<RecordRow>()
        if (selection.detail) {
            for (metric in selection.metrics) {
                val rows =
                    dao.records(
                        STORE,
                        metric,
                        period.first.epoch(),
                        period.last.epoch(),
                        MAX_RECORDS + 1
                    )
                val verifiedFrom = history.imports[metric]?.repairBefore
                rows.filterTo(candidates) { row ->
                    (verifiedFrom == null || row.firstDay >= verifiedFrom.epoch()) &&
                        (metric != Metric.SLEEP || p.writer == null || row.writer == p.writer)
                }
                if (rows.size > MAX_RECORDS || candidates.size > MAX_RECORDS) {
                    throw SelectionTooLarge()
                }
            }
        }
        val records = payloads(candidates, p, today(p), selection.stageSummary)
        if (p.revision != history.profile.revision || p.revision != profile().revision) {
            throw StaleSelection()
        }
        return buildVisit(history, selection, now, synthetic, records)
    }

    suspend fun ensureCurrent(visit: Visit) {
        val p = profile()
        if (visit.revision != p.revision || visit.zone != p.zone || today(p) != visit.today) {
            throw StaleSelection()
        }
    }

    internal suspend fun payloads(
        rows: List<RecordRow>,
        p: LocalProfile,
        current: LocalDate,
        includeStages: Boolean = true
    ): List<Reading> {
        if (rows.size > MAX_RECORDS) throw SelectionTooLarge()
        val detail = p.cutoff(Category.DETAILS, current)
        val sessions = p.cutoff(Category.SESSIONS, current)
        val items = rows.filter {
            it.start != null &&
                when (it.metric) {
                    Metric.STEPS -> it.firstDay >= detail
                    Metric.SLEEP -> it.lastDay >= sessions
                    else -> it.lastDay >= detail
                }
        }
        var count = 0
        return items.chunked(250).flatMap { page ->
            val heartIds = page.filter { it.metric == Metric.HEART }.map { it.id }
            val sleepIds = page.filter {
                includeStages && it.metric == Metric.SLEEP && it.lastDay >= detail
            }.map { it.id }
            val sampleIds = page.filter { it.metric.shape != Shape.CORE }.map { it.id }
            if (heartIds.isNotEmpty()) count += dao.pulseCount(heartIds)
            if (sleepIds.isNotEmpty()) count += dao.stageCount(sleepIds)
            if (sampleIds.isNotEmpty()) count += dao.sampleCount(sampleIds)
            if (count > MAX_CHILDREN) throw SelectionTooLarge()
            val pulses = if (heartIds.isEmpty()) {
                emptyMap()
            } else {
                dao.pulses(heartIds).filter { it.day >= detail }.groupBy { it.recordId }
            }
            val stages = if (sleepIds.isEmpty()) {
                emptyMap()
            } else {
                dao.stages(sleepIds).groupBy { it.sessionId }
            }
            val samples = if (sampleIds.isEmpty()) {
                emptyMap()
            } else {
                dao.samples(sampleIds).filter { it.day >= detail }.groupBy { it.recordId }
            }
            page.map { record ->
                val reading = record.model(
                    pulses[record.id].orEmpty(),
                    stages[record.id].orEmpty(),
                    samples[record.id].orEmpty()
                )
                if (record.metric == Metric.SLEEP && record.lastDay < detail) {
                    reading.copy(stagesExpired = true)
                } else {
                    reading
                }
            }
        }
    }

    suspend fun setRetention(category: Category, months: Int?) = db.withTransaction {
        val p = profile()
        val rule = p.retention.getValue(category)
        val newRule = Retention(months, rule.applied)
        if (rule != newRule) {
            changed(p.copy(retention = p.retention + (category to newRule)))
            enforceRetention()
        }
    }

    suspend fun enforceRetention() = db.withTransaction {
        val p = profile()
        val current = today(p)
        val policies = p.retention.mapValues { (_, r) -> r.copy(applied = r.cutoff(current)) }
        if (policies == p.retention) return@withTransaction
        val updated = p.copy(retention = policies)
        val details = updated.cutoff(Category.DETAILS, current)
        val summaries = updated.cutoff(Category.TOTALS, current)
        val sessions = updated.cutoff(Category.SESSIONS, current)
        dao.pruneNotes(updated.cutoff(Category.JOURNAL, current))
        dao.pruneCuff(updated.cutoff(Category.CUFF, current))
        dao.pruneMoments(updated.cutoff(Category.MARKS, current))
        dao.pruneTotals(summaries)
        dao.prunePulses(details)
        dao.pruneSamples(details)
        dao.pruneStages(details)
        dao.markStages(details)
        dao.expireDetail(details)
        dao.expireSessions(sessions)
        for (metric in Metric.entries) {
            val cutoff = if (metric == Metric.SLEEP) sessions else details
            while (true) {
                val page = dao.expired(metric, cutoff)
                if (page.isEmpty()) break
                for (old in page) {
                    dao.clearSleep(old.id)
                    dao.update(old.minimal())
                }
            }
        }
        dao.pruneBoundarySteps(details)
        dao.pruneIndex(summaries)
        for (cursor in dao.checkpoints(STORE)) {
            val last = dao.latest(STORE, cursor.metric)
            if (last != cursor.latest) dao.save(cursor.copy(latest = last))
        }
        changed(updated)
    }
}

internal fun RecordRow.minimal() = copy(
    start = null,
    end = null,
    startOffset = null,
    endOffset = null,
    method = Recording.UNKNOWN,
    context = Context.UNKNOWN,
    device = null,
    steps = null,
    modified = null,
    sourceVersion = null
)

internal fun LocalProfile.cutoff(category: Category, today: LocalDate): Long =
    retention.getValue(category).cutoff(today)?.epoch() ?: LocalDate.MIN.epoch()
