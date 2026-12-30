package dev.safekin.phone

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Section
import dev.safekin.designsystem.Title
import dev.safekin.domain.Category
import dev.safekin.domain.Retention

@Composable
fun SettingsScreen(s: PhoneState, model: VisitModel, go: (Destination) -> Unit) {
    val history = requireNotNull(s.history)
    val p = history.profile
    var erase by remember { mutableStateOf(false) }
    var retention by remember { mutableStateOf<Pair<Category, Int?>?>(null) }
    var backfill by remember { mutableStateOf(false) }
    Title("Settings", true)
    Section("Display") {
        Option("Theme", Theme.entries, s.theme, { it.name }, model::setTheme)
        Detail("Reporting zone: ${p.zone.id}. Saved dates keep this zone when you travel.")
    }
    if (EXAMPLE) {
        Section("Explore step data") {
            val options =
                listOf(
                    "Original example",
                    "Correct Dec 2 to 5,600",
                    "Record zero on Dec 4",
                    "Remove Dec 2 and 6"
                )
            Option("Steps", options.indices.toList(), p.scenario, { options[it] }) {
                model.scenario(it)
                go(Destination.Home)
            }
        }
    }
    WatchPanel(model)
    PermissionChoices(s, model)
    if (!EXAMPLE && p.history && s.access.history && p.imports.isNotEmpty()) {
        Secondary("Import a longer period") { backfill = true }
    }
    if (history.sleepWriters.size > 1 || p.writer != null) {
        Section("Sleep source") {
            Option(
                "Writer",
                listOf(null) + history.sleepWriters,
                p.writer,
                { it ?: "Require one writer" },
                model::writer
            )
        }
    }
    Section("Privacy and storage") {
        Info(
            "No account is connected. Records stay in the encrypted store on this phone. " +
                if (EXAMPLE) {
                    "Exported files are separate copies."
                } else {
                    "You can preview a report here. Saving or sharing a file is not available in this version."
                }
        )
        Info("Choose how long to keep each category. Shortening a period can remove older records.")
        if (PRIVATE_READS) {
            Detail(
                "Stage times and individual readings expire with detail. " +
                    "Daily summaries can keep the last reading or pressure pair for each day. " +
                    "Shorten Daily summaries to remove them."
            )
        }
        Category.entries.forEach { category ->
            val policy = p.retention.getValue(category)
            Option(
                category.title,
                listOf(1, 3, 6, 12, 24, null),
                policy.months,
                {
                    when (it) {
                        null -> "Until removed"
                        1 -> "1 month"
                        else -> "$it months"
                    }
                }
            ) {
                if (it != policy.months) retention = category to it
            }
            policy.applied?.let { Detail("Retain from ${it.pretty()}") }
        }
        Secondary(if (EXAMPLE) "Reset lab examples" else "Erase local history") { erase = true }
    }
    if (erase) {
        Confirm(
            "Erase the local profile?",
            "The records, journal, selections and import progress on this phone " +
                "will be erased. This cannot be undone. " +
                if (EXAMPLE) {
                    "Exported files remain separate."
                } else if (WATCH_ENABLED) {
                    "The watch link ends. Clear waiting marks separately on the watch. Health Connect records and Android permissions stay unchanged."
                } else {
                    "This leaves Health Connect records and Android permissions unchanged."
                },
            "Erase",
            { erase = false },
            danger = true
        ) {
            erase = false
            model.erase()
            go(Destination.Home)
        }
    }

    retention?.let { (category, months) ->
        val rule = Retention(months, p.retention.getValue(category).applied)
        val first = rule.cutoff(s.today)
        val scope =
            if (first == null) {
                "No scheduled deletion."
            } else {
                "Keep records from ${first.pretty()} onward."
            }
        Confirm(
            "Change ${category.title.lowercase()}?",
            "$scope Earlier values may be permanently removed now. Changes clear your saved visit. Extending a period will not bring back removed records.",
            "Apply",
            { retention = null }
        ) {
            retention = null
            model.retention(category, months)
        }
    }
    if (backfill) {
        Confirm(
            "Read up to 90 days?",
            "Refresh enabled Health Connect categories from " +
                "${s.today.minusDays(90).pretty()} through today. " +
                "Existing retention limits still apply.",
            "Read history",
            { backfill = false }
        ) {
            backfill = false
            model.refresh(90)
        }
    }
}
