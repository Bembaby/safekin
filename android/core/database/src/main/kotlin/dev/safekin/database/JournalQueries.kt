package dev.safekin.database

import androidx.room.withTransaction
import dev.safekin.domain.Category
import dev.safekin.domain.JournalPage
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.ManualEntry

/** Keep counts, ordered keys and the selected rows on the same encrypted Room snapshot. */
suspend fun Vault.journal(query: JournalQuery): JournalPage = db.withTransaction {
    val p = profile()
    val today = today(p)
    val from = query.period?.first?.epoch() ?: Long.MIN_VALUE
    val until = query.period?.last?.epoch() ?: Long.MAX_VALUE
    val notes = maxOf(from, p.cutoff(Category.JOURNAL, today))
    val cuffs = if (query.notesOnly) Long.MAX_VALUE else maxOf(from, p.cutoff(Category.CUFF, today))
    val moments = maxOf(from, p.cutoff(Category.MARKS, today))
    val count = dao.manualCount(notes, cuffs, until)
    val markCount = if (query.notesOnly) 0 else dao.momentCount(moments, until)
    val page = minOf(query.entryPage, maxOf(count - 1, 0) / JournalQuery.ENTRIES)
    val group = minOf(query.markPage, maxOf(markCount - 1, 0) / JournalQuery.MARKS)
    val keys =
        dao.manualKeys(notes, cuffs, until, JournalQuery.ENTRIES, page * JournalQuery.ENTRIES)
    val selected = mutableMapOf<ManualKey, ManualEntry>()
    val noteKeys = keys.filterNot { it.cuff }.map { it.id }
    val cuffKeys = keys.filter { it.cuff }.map { it.id }
    if (noteKeys.isNotEmpty()) {
        dao.notes(notes, until, noteKeys).forEach { selected[ManualKey(it.id, false)] = it.model() }
    }
    if (cuffKeys.isNotEmpty()) {
        dao.cuffPage(cuffs, until, cuffKeys).forEach {
            selected[ManualKey(it.id, true)] = it.model()
        }
    }
    val marks =
        if (markCount == 0) {
            emptyList()
        } else {
            dao.moments(moments, until, JournalQuery.MARKS, group * JournalQuery.MARKS).map {
                it.model()
            }
        }
    JournalPage(
        p.revision,
        keys.map { selected.getValue(it) },
        marks,
        count,
        markCount,
        page,
        group
    )
}
