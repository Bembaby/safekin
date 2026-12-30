package dev.safekin.phone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.Secondary
import dev.safekin.domain.JournalPage
import dev.safekin.domain.JournalQuery

internal data class JournalLoad(val page: JournalPage? = null, val failed: Boolean = false)

/** Reset the displayed page before changing the date range or the underlying data. */
@Composable
internal fun journalPage(model: VisitModel, query: JournalQuery, revision: Long): JournalPage? {
    var attempt by remember { mutableIntStateOf(0) }
    val load =
        key(model, query, revision, attempt) {
            val source = remember { model.journal(query, revision) }
            val state by source.collectAsStateWithLifecycle(initialValue = JournalLoad())
            state
        }
    if (load.failed) {
        Info("Could not load these entries. Your selection has not changed.")
        Secondary("Retry entries") { attempt++ }
    } else if (load.page == null) {
        Info("Loading entries…")
    }
    return load.page
}
