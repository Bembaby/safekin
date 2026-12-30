package dev.safekin.phone

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.safekin.database.SelectionTooLarge
import dev.safekin.database.StaleSelection
import dev.safekin.domain.Access
import dev.safekin.domain.Category
import dev.safekin.domain.Cuff
import dev.safekin.domain.History
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.LocalHistory
import dev.safekin.domain.Metric
import dev.safekin.domain.Note
import dev.safekin.domain.Period
import dev.safekin.domain.RefreshStatus
import dev.safekin.domain.Selection
import dev.safekin.domain.Visit
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Theme {
    System,
    Light,
    Dark
}

data class PhoneState(
    val history: History? = null,
    val access: Access = Access(false),
    val busy: Boolean = false,
    val message: String? = null,
    val theme: Theme = Theme.System,
    val metric: Metric = Metric.STEPS,
    val visit: Visit? = null,
    val showing: Boolean = false,
    val exporting: Boolean = false,
    val now: Instant = Instant.EPOCH
) {
    val zone
        get() = requireNotNull(history).profile.zone

    val today
        get() = now.atZone(zone).toLocalDate()
}

@HiltViewModel
class VisitModel
@Inject
constructor(
    private val repo: LocalHistory,
    private val jobs: Jobs,
    private val clock: Clock,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val data = MutableStateFlow(PhoneState())
    val state = data.asStateFlow()
    private val appearance = stringPreferencesKey("theme")
    private var observer: Job? = null
    private var task: Job? = null

    init {
        viewModelScope.launch {
            context.displayStore.data
                .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
                .collect { settings ->
                    data.update {
                        it.copy(
                            theme =
                                Theme.entries.find { t -> t.name == settings[appearance] }
                                    ?: Theme.System
                        )
                    }
                }
        }
        retry()
    }

    fun retry() = runAction {
        repo.open()
        if (observer == null) {
            observer = viewModelScope.launch {
                repo.revision().distinctUntilChanged().collect { revision ->
                    val current = data.value
                    if (!current.busy && current.history?.profile?.revision != revision) reload()
                }
            }
        }
        null
    }

    private suspend fun load() {
        val now = clock.instant()
        val day = now.atZone(repo.profile().zone).toLocalDate()
        val history = repo.read(Period(day.minusYears(1).plusDays(1), day))
        val access = repo.access()
        val before = data.value
        val previous = before.history?.profile
        if (
            previous == null ||
            previous.onboarded != history.profile.onboarded ||
            previous.permitsBackground(before.access) != history.profile.permitsBackground(access)
        ) {
            jobs.schedule(history.profile, repo.synthetic, access)
        }
        data.update { old ->
            val stale =
                old.visit != null &&
                    (old.visit.revision != history.profile.revision || old.visit.today != day)
            old.copy(
                history = history,
                access = access,
                now = now,
                visit = if (stale) null else old.visit,
                // If a report is being shown, a refresh must never reveal the rest of the app.
                showing = old.showing,
                exporting = !stale && old.exporting,
                message = if (stale) "History changed. Prepare a new preview." else old.message
            )
        }
    }

    private fun runAction(action: suspend () -> String?) {
        if (data.value.busy) return
        data.update { it.copy(busy = true, message = null) }
        task = viewModelScope.launch {
            try {
                val message = action()
                load()
                if (message != null) notice(message)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: SelectionTooLarge) {
                notice(
                    "Too many records for one report. Choose fewer notes, a shorter period or fewer sections."
                )
            } catch (_: StaleSelection) {
                data.update {
                    it.copy(
                        visit = null,
                        exporting = false,
                        message = "History changed. Review the latest data."
                    )
                }
            } catch (_: IllegalArgumentException) {
                notice("Check the selected dates, entries and retention limits.")
            } catch (_: Exception) {
                data.update {
                    it.copy(
                        visit = null,
                        exporting = false,
                        message =
                            "Unable to complete this action. Unlock the phone and retry. No store was replaced."
                    )
                }
            } finally {
                data.update { it.copy(busy = false) }
            }
        }
    }

    internal fun journal(query: JournalQuery, revision: Long): Flow<JournalLoad> = flow {
        val page = repo.journal(query)
        if (page.revision != revision) {
            reload()
            emit(JournalLoad(failed = true))
        } else {
            emit(JournalLoad(page))
        }
    }
        .catch {
            if (it is CancellationException) throw it
            emit(JournalLoad(failed = true))
        }

    fun instant() = clock.instant()

    fun reload() = runAction {
        repo.cleanup()
        null
    }

    fun notice(text: String?) {
        data.update { it.copy(message = text) }
    }

    fun select(metric: Metric) {
        data.update { it.copy(metric = metric, message = null) }
    }

    fun setTheme(theme: Theme) {
        viewModelScope.launch { context.displayStore.edit { it[appearance] = theme.name } }
    }

    fun permissions(
        imports: Set<Metric>,
        extended: Boolean,
        background: Boolean,
        refresh: Boolean
    ) = runAction {
        val prior = repo.profile()
        repo.chooseImports(imports, extended, background)
        if (refresh) {
            val added = (imports - prior.imports).singleOrNull()
            val selected = added.takeIf { extended == prior.history }
            summarize(repo.refresh(metric = selected, reconcile = true))
        } else {
            "Settings saved."
        }
    }

    fun writer(value: String?) = runAction {
        repo.chooseWriter(value)
        summarize(repo.refresh(Metric.SLEEP))
    }

    fun refresh(depth: Int = 35) = runAction {
        summarize(repo.refresh(reconcile = depth > 35, depth = depth))
    }

    private fun summarize(outcomes: Map<Metric, RefreshStatus>): String {
        if (outcomes.isEmpty()) return "No categories enabled."
        val errors = outcomes.filterValues { it != RefreshStatus.COMPLETE }.keys
        return if (errors.isEmpty()) {
            "Refresh complete. Check dates and coverage."
        } else {
            "Refresh incomplete for " +
                errors.joinToString { it.title } +
                ". Check Settings for access and retry."
        }
    }

    fun scenario(index: Int) = runAction {
        repo.scenario(index)
        select(Metric.STEPS)
        "Step example updated."
    }

    fun note(note: Note) = runAction {
        repo.note(note)
        "Journal entry saved on this phone."
    }

    fun cuff(cuff: Cuff) = runAction {
        repo.cuff(cuff)
        "Cuff reading saved on this phone."
    }

    fun remove(category: Category, id: UUID) = runAction {
        repo.remove(category, id)
        "Removed from this phone."
    }

    fun appointment(date: LocalDate?) = runAction {
        repo.appointment(date)
        "Previous appointment updated."
    }

    fun retention(category: Category, months: Int?) = runAction {
        repo.retention(category, months)
        "Retention updated. A longer period cannot restore removed records."
    }

    fun erase() = runAction {
        (context.applicationContext as SafeKin).companion.remove()
        dev.safekin.security.Copies.revoke(context)
        repo.erase()
        data.update {
            it.copy(
                history = null,
                visit = null,
                metric = Metric.STEPS,
                showing = false,
                exporting = false
            )
        }
        repo.open()
        if (EXAMPLE) {
            "Lab restored to the original examples."
        } else {
            "Local history erased. System permissions are managed in Health Connect."
        }
    }

    fun preview(selection: Selection, show: Boolean = false, save: Boolean = false) = runAction {
        val visit = repo.preview(selection)
        if (save) repo.remember(visit)
        data.update { it.copy(visit = visit, showing = show) }
        if (save) "Saved the selection on this phone. A change to the history clears it." else null
    }

    fun exitVisit() {
        data.update { it.copy(showing = false) }
    }

    fun clearPreview() {
        data.update { it.copy(visit = null, showing = false, exporting = false, message = null) }
    }

    fun exporting(value: Boolean) {
        data.update { it.copy(exporting = value && it.visit != null, message = null) }
    }

    suspend fun verify(visit: Visit) {
        if (!data.value.exporting || data.value.visit !== visit) throw StaleSelection()
        repo.verify(visit)
    }
}
