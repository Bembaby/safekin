package dev.safekin.phone

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.graphics.createBitmap
import dev.safekin.database.StaleSelection
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Code
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.OptionSwitch
import dev.safekin.designsystem.Panel
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Section
import dev.safekin.designsystem.Title
import dev.safekin.domain.Visit
import dev.safekin.reports.Dataset
import dev.safekin.reports.NeedsAppendix
import dev.safekin.reports.Paper
import dev.safekin.reports.PreparedFile
import dev.safekin.reports.TooLarge
import dev.safekin.reports.UnsupportedText
import dev.safekin.reports.csv
import dev.safekin.reports.pdf
import dev.safekin.security.Copies
import dev.safekin.security.CopyMayRemain
import dev.safekin.security.createDocument
import dev.safekin.security.readOnlyCopy
import dev.safekin.security.saveDocument
import java.io.ByteArrayOutputStream
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Choice {
    PDF,
    CSV
}

private enum class Release {
    SAVE,
    SHARE
}

/** A result is good for one reviewed object, in this process, for at most two minutes. */
internal class PendingSave<T : Any>(private val reviewed: T, private val started: Long) {
    private var used = false

    fun valid(now: Long) = now >= started && now - started < 120_000L

    @Synchronized
    fun take(file: T?, now: Long): T? {
        val accepted = !used && file === reviewed && valid(now)
        used = true
        return if (accepted) reviewed else null
    }
}

/** No report file content is put in a Bundle, navigation argument or saved state. */
private class Review : Closeable {
    var file: PreparedFile? = null
        private set

    var pending: PendingSave<PreparedFile>? = null

    fun replace(result: PreparedFile?) {
        file?.close()
        pending = null
        file = result
    }

    override fun close() = replace(null)
}

@Composable
fun ReviewCopies(visit: Visit, model: VisitModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val review = remember(visit) { Review() }
    DisposableEffect(review) { onDispose { review.close() } }
    val datasets = remember(visit) { Dataset.entries.filter { it.available(visit) } }
    var choice by remember { mutableStateOf(Choice.PDF) }
    var dataset by remember { mutableStateOf(datasets.firstOrNull() ?: Dataset.DAILY) }
    var paper by remember { mutableStateOf(Paper.LETTER) }
    var appendix by remember { mutableStateOf(visit.selection.detail) }
    var ready by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var consent by remember { mutableStateOf<Release?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val mayRelease = EXAMPLE && visit.synthetic

    fun previous() {
        if (busy) return
        if (ready) {
            ready = false
            visible = false
            feedback = null
            review.close()
        } else {
            model.exporting(false)
        }
    }
    BackHandler { previous() }

    fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        feedback = null
        scope.launch {
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: NeedsAppendix) {
                feedback =
                    "This selection needs more than one page. Choose the appendix or reduce the selection."
            } catch (_: TooLarge) {
                feedback = "Too much detail for one file. Choose fewer dates or sections."
            } catch (_: UnsupportedText) {
                feedback =
                    "The embedded typeface cannot show every character. Review the text or use Visit Mode."
            } catch (_: StaleSelection) {
                review.close()
                model.clearPreview()
                model.notice("The records changed. Review a new selection before making a copy.")
            } catch (_: CopyMayRemain) {
                feedback = "Save failed. A partial copy may remain at the chosen destination."
            } catch (_: Exception) {
                feedback =
                    "Unable to finish. Check the selection and destination. No other location was tried."
            } finally {
                busy = false
            }
        }
    }

    val picker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            val request = review.pending
            review.pending = null
            val pending = request?.take(review.file, SystemClock.elapsedRealtime())
            val data = result.data
            when {
                result.resultCode != Activity.RESULT_OK -> feedback = "Save cancelled."

                !mayRelease || request == null || pending == null || data == null ->
                    feedback = "The preview expired. No records were written."

                else ->
                    work {
                        withContext(Dispatchers.IO) {
                            model.verify(visit)
                            saveDocument(
                                context,
                                data,
                                pending.name,
                                pending.mime,
                                pending.size,
                                verify = {
                                    currentCoroutineContext().ensureActive()
                                    check(request.valid(SystemClock.elapsedRealtime()))
                                    model.verify(visit)
                                },
                                write = pending::copyTo
                            )
                        }
                        feedback =
                            "Saved in Downloads. SafeKin cannot recall this copy."
                    }
            }
        }
    Title(if (ready) "Review exact file" else "Prepare a file", true)
    Secondary(if (ready) "Change file" else "Back to visit", !busy) { previous() }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    feedback?.let { message ->
        val status = remember { BringIntoViewRequester() }
        Panel(
            modifier = Modifier.bringIntoViewRequester(status).semantics {
                liveRegion = LiveRegionMode.Polite
            },
            highlight = true
        ) { Info(message) }
        LaunchedEffect(message) { status.bringIntoView() }
    }
    if (!ready) {
        val selection = visit.selection
        Info("${selection.period.first.pretty()} to ${selection.period.last.pretty()}")
        Detail("Dates use ${visit.zone.id}.")
        if (datasets.isNotEmpty()) {
            Option("Format", Choice.entries, choice, { it.name }) { choice = it }
        }
        if (choice == Choice.PDF) {
            Panel {
                Title("Printable visit")
                Option("Paper", Paper.entries, paper, Paper::label) { paper = it }
                OptionSwitch("Include detailed appendix", appendix) { appendix = it }
                Info(
                    if (appendix) {
                        "Daily tables and the retained detail you chose. Longer selections take more pages."
                    } else {
                        "One summary page. Daily tables and individual imported intervals stay out."
                    }
                )
                val identifiers = selection.name.isNotBlank() || selection.age != null
                val notes = visit.notes.size.countLabel("journal entry", "journal entries")
                Info(
                    "$notes selected. " +
                        (
                            if (identifiers) {
                                "Identifying details included. "
                            } else {
                                "No name or age. "
                            }
                            ) +
                        if (selection.question.isNotBlank()) {
                            "Visit question included."
                        } else {
                            "No visit question."
                        }
                )
            }
        } else {
            Panel {
                Title("One dataset at a time")
                Option("Dataset", datasets, dataset, Dataset::title) { dataset = it }
                Info(dataset.description)
                Info(
                    "Includes dates and times. Names, age, questions, notes and internal record IDs stay out."
                )
                if (!selection.detail) {
                    Info(
                        "To include intervals or samples, edit the visit and enable retained detail."
                    )
                }
                if (visit.days.any { it.detailExpired }) {
                    Info("Some detail expired and cannot be exported.")
                }
            }
        }
        Action("Build exact preview", !busy) {
            val format = choice
            val sheet = paper
            val extras = appendix
            val selected = dataset
            work {
                model.verify(visit)
                var prepared: PreparedFile? = null
                try {
                    withContext(Dispatchers.Default) {
                        prepared =
                            if (format == Choice.PDF) {
                                pdf(visit, sheet, extras)
                            } else {
                                csv(visit, selected)
                            }
                    }
                    model.verify(visit)
                    review.replace(requireNotNull(prepared))
                    ready = true
                    prepared = null
                } finally {
                    prepared?.close()
                }
            }
        }
        Info(
            if (mayRelease) {
                "Save one copy to this phone's Downloads or share an example. Each action needs confirmation."
            } else {
                "Preview only. This version cannot save or share report files."
            }
        )
        return
    }

    val file = review.file ?: return
    Info("${file.name}, ${file.size} bytes")
    if (choice == Choice.PDF) {
        Pages(context, file) { visible = it }
    } else {
        CsvRows(file, dataset) { visible = true }
    }

    if (mayRelease) {
        Panel {
            Title("Give someone a copy")
            Info("A file can be retained or forwarded. It is separate from any family access.")
            Action("Save a copy", visible && !busy) { consent = Release.SAVE }
            Secondary("Share a copy", visible && !busy) { consent = Release.SHARE }
            Secondary("End temporary file access", !busy) {
                Copies.revoke(context)
                feedback = "Temporary access ended. Copies already opened can still be kept."
            }
        }
    } else {
        Info("This version allows preview only. Show Visit Mode on your phone.")
    }
    consent?.let { kind ->
        val saving = kind == Release.SAVE
        Confirm(
            if (saving) "Save ${file.name}?" else "Share ${file.name}?",
            (
                if (saving) {
                    "Choose Downloads on this phone and keep the suggested name. Other apps or backups could keep this file."
                } else {
                    "The selected app can read a copy for up to two minutes and keep or forward it."
                }
                ) +
                " This file is unencrypted. Erasing SafeKin cannot recall it.",
            if (saving) "Choose location" else "Choose app",
            { consent = null }
        ) {
            consent = null
            work {
                check(mayRelease && file === review.file)
                model.verify(visit)
                if (saving) {
                    val request = createDocument(context, file.name, file.mime)
                    review.pending = PendingSave(file, SystemClock.elapsedRealtime())
                    try {
                        picker.launch(request)
                    } catch (error: Exception) {
                        review.pending = null
                        throw error
                    }
                } else {
                    val bytes = ByteArrayOutputStream(file.size).also(file::copyTo).toByteArray()
                    try {
                        model.verify(visit)
                        context.startActivity(Copies.issue(context, bytes, file.name, file.mime))
                        feedback = "Share sheet opened. This does not confirm delivery."
                    } catch (error: Exception) {
                        bytes.fill(0)
                        Copies.revoke(context)
                        throw error
                    }
                }
            }
        }
    }
}

@Composable
private fun Pages(context: Context, file: PreparedFile, visible: (Boolean) -> Unit) {
    var index by remember(file) { mutableIntStateOf(0) }
    var text by remember { mutableStateOf(false) }
    var failed by remember(file) { mutableStateOf(false) }
    val bitmap by
        produceState<Bitmap?>(null, file, index) {
            value = null
            failed = false
            visible(false)
            val page = index
            try {
                value =
                    withContext(Dispatchers.IO) {
                        readOnlyCopy(context, file::copyTo).use { fd ->
                            PdfRenderer(fd).use { renderer ->
                                check(renderer.pageCount == file.pages.size)
                                renderer.openPage(page).use { p ->
                                    createBitmap(p.width * 2, p.height * 2).apply {
                                        eraseColor(android.graphics.Color.WHITE)
                                        p.render(
                                            this,
                                            null,
                                            null,
                                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                        )
                                    }
                                }
                            }
                        }
                    }
                visible(true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                failed = true
            }
        }
    Info("Page ${index + 1} of ${file.pages.size}")
    if (failed) {
        Info("Unable to open the rendered page. Change the file or return to Visit Mode.")
    } else if (bitmap == null) {
        LinearProgressIndicator()
    } else {
        OptionSwitch("Read page as text", text) { text = it }
        if (text) {
            Info(file.pages[index].joinToString("\n"))
        } else {
            Image(
                requireNotNull(bitmap).asImageBitmap(),
                "Printed page ${index + 1}. Use Read page as text for the values.",
                Modifier.fillMaxWidth().background(Color.White)
            )
        }
    }
    if (index > 0) Secondary("Previous page") { index-- }
    if (index < file.pages.lastIndex) Secondary("Next page") { index++ }
}

@Composable
private fun CsvRows(file: PreparedFile, dataset: Dataset, seen: () -> Unit) {
    var index by remember(file) { mutableIntStateOf(1) }
    LaunchedEffect(file) { seen() }
    val last = minOf(index + 2, file.rowCount)
    Info("Rows $index to $last of ${file.rowCount}")
    Detail("UTF-8, schema ${file.text(1).substringBefore(',')}. ${dataset.description}")
    Section("Fields in file order") {
        Code(file.text(0))
    }
    for (row in index..last) {
        Section("Row $row") {
            Code(file.text(row))
        }
    }
    if (index > 1) Secondary("Previous rows") { index -= 3 }
    if (last < file.rowCount) Secondary("Next rows") { index += 3 }
}
