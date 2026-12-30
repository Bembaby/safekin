package dev.safekin.data

import dev.safekin.database.Cursor
import dev.safekin.database.Vault
import dev.safekin.database.commit
import dev.safekin.database.cursor
import dev.safekin.database.inputs
import dev.safekin.database.newlyClosed
import dev.safekin.database.pending
import dev.safekin.database.save
import dev.safekin.database.scan
import dev.safekin.database.status
import dev.safekin.domain.Day
import dev.safekin.domain.HealthPort
import dev.safekin.domain.Issue
import dev.safekin.domain.LocalProfile
import dev.safekin.domain.Metric
import dev.safekin.domain.Mutation
import dev.safekin.domain.Period
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Shape
import dev.safekin.domain.heart
import dev.safekin.domain.sleep
import dev.safekin.domain.steps
import dev.safekin.domain.summarizeSamples
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One permission, writer scope, cursor and failure boundary per metric. */
class Refresh(private val vault: Vault, private val source: HealthPort, private val clock: Clock) {
    private class Unavailable : Exception()

    private class Repair : Exception()

    suspend fun run(
        metric: Metric,
        background: Boolean = false,
        reconcile: Boolean = false,
        depth: Int = 35
    ): RefreshStatus {
        require(depth in 1..365)
        val profile = vault.profile()
        if (metric !in profile.imports || (background && !profile.background)) {
            return RefreshStatus.DENIED
        }
        val outcome =
            try {
                Window(metric, profile, background, depth).refresh(reconcile)
                RefreshStatus.COMPLETE
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Unavailable) {
                RefreshStatus.UNAVAILABLE
            } catch (_: SecurityException) {
                RefreshStatus.DENIED
            } catch (_: Repair) {
                RefreshStatus.NEEDS_REPAIR
            } catch (_: Exception) {
                RefreshStatus.FAILED
            }
        vault.status(metric, outcome)
        return outcome
    }

    private inner class Window(
        val metric: Metric,
        val profile: LocalProfile,
        val background: Boolean,
        depth: Int
    ) {
        val today: LocalDate = clock.instant().atZone(profile.zone).toLocalDate()

        // Stay inside complete calendar days after an ordinary 30-day grant.
        val from: LocalDate =
            today.minusDays(if (profile.history) depth.toLong() else minOf(depth, 29).toLong())
        private var pages = 0
        private var replacedPage = false
        private var scanned = false

        private suspend fun authorize() {
            currentCoroutineContext().ensureActive()
            val access = source.access()
            if (!access.available || metric in access.unsupported) throw Unavailable()
            if (
                metric !in access.granted ||
                (background && !access.background) ||
                (profile.history && !access.history)
            ) {
                throw SecurityException()
            }
        }

        // An in-flight provider call can complete after the wearer revokes a permission.
        private suspend fun <T> read(block: suspend () -> T): T {
            authorize()
            val result = block()
            authorize()
            return result
        }

        suspend fun refresh(reconcile: Boolean) {
            authorize()
            val last = vault.cursor(metric)
            var cursor = vault.status(metric, RefreshStatus.RUNNING)
            val resume =
                last.scan != null &&
                    last.nextPage != null &&
                    last.state.since == from &&
                    last.until?.atZone(profile.zone)?.toLocalDate() == today
            if (
                !resume &&
                (
                    cursor.token == null ||
                        cursor.scan != null ||
                        reconcile ||
                        (cursor.state.since ?: today) > from
                    )
            ) {
                cursor =
                    newScan(
                        last.state.status in setOf(RefreshStatus.DENIED, RefreshStatus.NEEDS_REPAIR)
                    )
            }
            var repaired = false
            while (true) {
                while (cursor.scan != null) cursor = nextPage(cursor)
                if (++pages > 2_000) throw Repair()
                val token = cursor.token ?: throw Repair()
                val page = read { source.changes(metric, token) }
                if (!page.expired) {
                    if (page.nextToken.isBlank() || (page.more && page.nextToken == token)) {
                        throw Repair()
                    }
                    cursor = vault.commit(cursor, page.changes, nextToken = page.nextToken)
                }
                if (page.expired || cursor.state.status == RefreshStatus.NEEDS_REPAIR) {
                    if (repaired) throw Repair()
                    repaired = true
                    cursor = newScan(true)
                } else if (!page.more) {
                    break
                }
            }
            // An ordinary background delta needs dirty days plus days that may have closed
            // since the last successful run started. Include its start across midnight.
            // Explicit refresh, repair and recovery recheck all priority-aware step totals.
            val previousStart = last.state.attempted?.atZone(profile.zone)?.toLocalDate()
            val incremental =
                background &&
                    !reconcile &&
                    !scanned &&
                    last.state.status == RefreshStatus.COMPLETE
            val first =
                if (incremental && previousStart != null && previousStart in from..today) {
                    previousStart
                } else {
                    from
                }
            rebuild(first)
            authorize()
        }

        private suspend fun newScan(repair: Boolean): Cursor {
            scanned = true
            val token = read { source.capture(metric) }
            if (token.isBlank()) throw Repair()
            return vault.scan(metric, from, token, clock.instant(), repair)
        }

        private suspend fun nextPage(cursor: Cursor): Cursor {
            if (++pages > 2_000) throw Repair()
            val until = cursor.until ?: throw Repair()
            val page =
                try {
                    read {
                        source.records(
                            metric,
                            from.atStartOfDay(profile.zone).toInstant(),
                            until,
                            cursor.nextPage
                        )
                    }
                } catch (failed: IllegalArgumentException) {
                    // A rejected continuation cannot be resumed. Keep previously committed rows
                    // until
                    // a complete new snapshot proves absence. Transient failures retain their
                    // cursor.
                    if (cursor.nextPage == null) throw failed
                    if (replacedPage) throw Repair()
                    replacedPage = true
                    return newScan(false)
                }
            val next = page.next
            if (next != null && (next.isBlank() || next == cursor.nextPage)) throw Repair()
            return vault.commit(cursor, page.items.map(Mutation::Put), nextPage = page.next)
        }

        private suspend fun rebuild(first: LocalDate) {
            // An absent sample day is already a gap. Only changes and closing days need a write.
            val requested = if (metric.shape == Shape.CORE) {
                Period(first, today).dates
            } else {
                vault.newlyClosed(metric, today)
            }
            val dirty = vault.pending(metric).toSet()
            val dates = (requested + dirty).distinct().filter { it <= today }
            for (day in dates) {
                currentCoroutineContext().ensureActive()
                val inputs = vault.inputs(metric, day) ?: continue
                // Preserve a still-valid old summary after ordinary detail expiry.
                if (inputs.unavailable && day !in dirty) continue
                val summary =
                    when {
                        inputs.unavailable ->
                            Day(
                                day,
                                metric,
                                null,
                                emptySet(),
                                Issue.RETENTION,
                                detailExpired = true
                            )

                        metric == Metric.STEPS && day < from ->
                            Day(day, metric, null, emptySet(), Issue.UNVERIFIED)

                        metric == Metric.STEPS ->
                            steps(day, read { source.combinedSteps(day, profile.zone) }, today)

                        metric == Metric.SLEEP ->
                            sleep(day, inputs.inputs, profile.zone, today, inputs.writer)

                        metric == Metric.HEART -> heart(day, inputs.inputs, profile.zone, today)

                        else -> summarizeSamples(metric, day, inputs.inputs, profile.zone, today)
                    }
                if (!vault.save(inputs, summary)) throw Repair()
            }
        }
    }
}
