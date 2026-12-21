package dev.safekin.domain

import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.Flow

interface LocalHistory {
    val synthetic: Boolean

    suspend fun open()

    suspend fun profile(): LocalProfile

    suspend fun revision(): Flow<Long>

    suspend fun access(): Access

    suspend fun read(period: Period): History

    suspend fun journal(query: JournalQuery): JournalPage

    suspend fun chooseImports(imports: Set<Metric>, extended: Boolean, background: Boolean)

    suspend fun chooseWriter(writer: String?)

    suspend fun appointment(date: LocalDate?)

    suspend fun refresh(
        metric: Metric? = null,
        background: Boolean = false,
        reconcile: Boolean = false,
        depth: Int = 35
    ): Map<Metric, RefreshStatus>

    suspend fun scenario(index: Int)

    suspend fun note(note: Note)

    suspend fun cuff(cuff: Cuff)

    suspend fun remove(category: Category, id: UUID)

    suspend fun retention(category: Category, months: Int?)

    suspend fun cleanup()

    suspend fun erase()

    suspend fun preview(selection: Selection): Visit

    suspend fun remember(visit: Visit)

    suspend fun verify(visit: Visit)
}

interface ExamplePort : HealthPort {
    fun select(scenario: Int)
}
