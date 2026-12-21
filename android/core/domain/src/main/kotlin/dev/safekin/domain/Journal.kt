package dev.safekin.domain

import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

sealed interface ManualEntry {
    val id: UUID
    val at: Instant
    val offset: ZoneOffset
}

/** A null range means all retained entries. A visit note picker always needs explicit dates. */
data class JournalQuery(
    val period: Period?,
    val entryPage: Int = 0,
    val markPage: Int = 0,
    val notesOnly: Boolean = false
) {
    init {
        require(entryPage >= 0 && markPage >= 0)
        require(!notesOnly || (period != null && markPage == 0))
    }

    companion object {
        const val ENTRIES = 10
        const val MARKS = 5
    }
}

data class JournalPage(
    val revision: Long,
    val entries: List<ManualEntry>,
    val marks: List<CheckIn>,
    val entryCount: Int,
    val markCount: Int,
    val entryPage: Int,
    val markPage: Int
)
