package dev.safekin.data

import android.content.Context
import dev.safekin.checkin.Mark
import dev.safekin.database.Vault
import dev.safekin.database.WatchBinding
import dev.safekin.database.acceptMark
import dev.safekin.database.bindWatch
import dev.safekin.database.cursor
import dev.safekin.database.journal
import dev.safekin.database.unbindWatch
import dev.safekin.database.watchBinding
import dev.safekin.domain.Access
import dev.safekin.domain.Category
import dev.safekin.domain.Cuff
import dev.safekin.domain.ExamplePort
import dev.safekin.domain.HealthPort
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.LocalHistory
import dev.safekin.domain.Metric
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Selection
import dev.safekin.domain.Visit
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class HistoryRepository(
    private val context: Context,
    private val clock: Clock,
    private val port: HealthPort
) : LocalHistory {
    override val synthetic: Boolean = port is ExamplePort
    private val lock = Mutex()
    private var opened: Vault? = null

    private suspend fun <T> safely(block: suspend Vault.() -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            val vault = opened ?: Vault.open(context, clock, clock.zone).also { opened = it }
            vault.block()
        }
    }

    override suspend fun open() = safely {
        val p = profile()
        if (port is ExamplePort) {
            port.select(p.scenario)
            if (!p.onboarded || p.imports != Metric.entries.toSet()) {
                preferences(Metric.entries.toSet(), true, false, null, null)
            }
            if (
                !p.onboarded ||
                Metric.entries.any { cursor(it).state.status != RefreshStatus.COMPLETE }
            ) {
                runRefresh(null, false, true, 35)
            }
        }
        Unit
    }

    suspend fun watch() = safely { watchBinding() }

    suspend fun approve(binding: WatchBinding) = safely { bindWatch(binding) }

    suspend fun disconnect(id: UUID) = safely { unbindWatch(id) }

    suspend fun accept(binding: WatchBinding, mark: Mark) = safely {
        enforceRetention()
        acceptMark(binding, mark)
    }

    override suspend fun revision() = safely { revisions() }

    override suspend fun profile() = safely { this.profile() }

    override suspend fun access(): Access = try {
        port.access()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        Access(false)
    }

    override suspend fun read(period: Period) = safely { history(period) }

    override suspend fun journal(query: JournalQuery) = safely { this.journal(query) }

    override suspend fun chooseImports(
        imports: Set<Metric>,
        extended: Boolean,
        background: Boolean
    ) = safely {
        val p = profile()
        preferences(imports, extended, background && imports.isNotEmpty(), p.writer, p.appointment)
    }

    override suspend fun chooseWriter(writer: String?) = safely {
        val p = profile()
        preferences(p.imports, p.history, p.background, writer, p.appointment)
    }

    override suspend fun appointment(date: LocalDate?) = safely {
        val p = profile()
        preferences(p.imports, p.history, p.background, p.writer, date)
    }

    private suspend fun Vault.runRefresh(
        metric: Metric?,
        background: Boolean,
        reconcile: Boolean,
        depth: Int
    ): Map<Metric, RefreshStatus> {
        enforceRetention()
        val refresh = Refresh(this, port, clock)
        return profile()
            .imports
            .filter { it == metric || metric == null }
            .associateWith {
                refresh.run(it, background, reconcile, depth)
            }
    }

    override suspend fun refresh(
        metric: Metric?,
        background: Boolean,
        reconcile: Boolean,
        depth: Int
    ) = safely { runRefresh(metric, background, reconcile, depth) }

    override suspend fun scenario(index: Int) = safely {
        check(port is ExamplePort)
        require(index in 0..3)
        port.select(index)
        selectExample(index)
        runRefresh(Metric.STEPS, false, true, 35)
        Unit
    }

    override suspend fun note(note: Note) = safely { this.note(note) }

    override suspend fun cuff(cuff: Cuff) = safely { this.cuff(cuff) }

    override suspend fun remove(category: Category, id: UUID) = safely { this.remove(category, id) }

    override suspend fun retention(category: Category, months: Int?) = safely {
        setRetention(category, months)
    }

    override suspend fun cleanup() = safely { enforceRetention() }

    override suspend fun erase() = safely { this.erase() }

    override suspend fun preview(selection: Selection) = safely { visit(selection, synthetic) }

    override suspend fun remember(visit: Visit) = safely {
        ensureCurrent(visit)
        saveSelection(visit.selection, visit.revision)
    }

    override suspend fun verify(visit: Visit) = safely { ensureCurrent(visit) }
}
