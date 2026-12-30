package dev.safekin.phone

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.domain.Category
import dev.safekin.domain.Note
import dev.safekin.reports.Dataset
import dev.safekin.security.Copies
import dev.safekin.security.createDocument
import dev.safekin.security.saveDocument
import java.io.FileNotFoundException
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VisitFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun find(text: String): SemanticsNodeInteraction {
        ui.waitUntil(20_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().size == 1 }
        return ui.onNodeWithText(text)
    }

    private fun tap(label: String) {
        val target = find(label)
        ui.waitUntil(10_000) { runCatching { target.assertIsEnabled() }.isSuccess }
        if (hasAnyAncestor(hasScrollAction()).matches(target.fetchSemanticsNode())) {
            target.performScrollTo()
            ui.waitForIdle()
        }
        target.assertIsDisplayed().performClick()
    }

    @Test
    fun reviewStageTotalsAndOneExtraMeasurementWithoutRawRecords() {
        tap("Prepare visit report")
        find("Include estimated sleep stages").assertIsOff()
        tap("Template\nGeneral doctor visit")
        tap("Sleep")
        find("Include estimated sleep stages").assertIsOn()
        tap("Choose sections and context")
        find("Include retained detail").assertIsOff()
        find("Blood oxygen").assertIsOff()
        tap("Blood oxygen")
        tap("Review selection")
        find("Enter Visit Mode")
        ui.onNodeWithText("Stage estimates on ", substring = true).assertExists()
        ui.onNodeWithText("Blood oxygen").assertExists()
        ui.onNodeWithText("Respiratory rate").assertDoesNotExist()
        ui.onNodeWithText("Retained observations").assertDoesNotExist()
        tap("Edit selection")
        tap("Include estimated sleep stages")
        tap("Review selection")
        find("Enter Visit Mode")
        ui.onNodeWithText("Stage estimates on ", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Unclassified", substring = true).assertDoesNotExist()
    }

    @Test
    fun reviewKeepsOnlyChosenNotesFromDifferentPages() {
        find("Your overview").assertExists()
        val repo = (ui.activity.application as SafeKin).history
        val start = Instant.parse("2026-12-07T12:00:00Z")
        val samples =
            (0..11).map {
                val instant = start.plusSeconds(it * 60L)
                Note(instant, ZoneOffset.ofHours(-5), instant, "Test entry [$it]")
            }
        fun visibleNote(label: String): SemanticsNodeInteraction {
            ui.waitUntil(10_000) {
                ui.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().size == 1
            }
            return ui.onNodeWithText(label, substring = true)
        }
        fun choose(label: String) {
            visibleNote(label).performScrollTo().assertIsOff().performClick()
        }
        try {
            runBlocking { samples.forEach { repo.note(it) } }
            tap("Prepare visit report")
            tap("Choose sections and context")
            choose("Test entry [11]")
            tap("Older notes")
            choose("Test entry [0]")
            tap("Newer notes")
            visibleNote("Test entry [11]").assertIsOn()
            tap("Review selection")
            find("Selected journal entries").assertExists()
            ui.onNodeWithText("Test entry [11]", substring = true).assertExists()
            ui.onNodeWithText("Test entry [0]", substring = true).assertExists()
            ui.onNodeWithText("Test entry [5]", substring = true).assertDoesNotExist()
            tap("Edit selection")
            tap("Clear selected notes")
            tap("Review selection")
            find("Enter Visit Mode").assertExists()
            ui.onNodeWithText("Selected journal entries").assertDoesNotExist()
        } finally {
            runBlocking { samples.forEach { repo.remove(Category.JOURNAL, it.id) } }
        }
    }

    @Test
    fun aRevisionWhileShowingAVisitHidesTheReportAndKeepsPrivateNavigationClosed() {
        find("Your overview").assertExists()
        val repo = (ui.activity.application as SafeKin).history
        val at = Instant.parse("2026-12-07T12:00:00Z")
        val entry = Note(at, ZoneOffset.ofHours(-5), at, "Fictional private note")
        tap("Prepare visit report")
        tap("Save preview on phone")
        tap("Enter Visit Mode")
        find("Visit Mode").assertExists()
        try {
            runBlocking { repo.note(entry) }
            find("Visit paused").assertExists()
            for (privateText in listOf("Home", "Journal", "Settings", "Visit report", entry.text)) {
                ui.onNodeWithText(privateText).assertDoesNotExist()
            }
            ui.onNodeWithText("Preview PDF or CSV").assertDoesNotExist()
            tap("Exit Visit Mode")
            find("Visit report").assertExists()
        } finally {
            runBlocking { repo.remove(Category.JOURNAL, entry.id) }
        }
    }

    @Test
    fun exerciseVisitReviewAndScopedCopy() {
        find("Your overview").assertExists()
        tap("Prepare visit report")
        tap("Save preview on phone")
        tap("Preview PDF or CSV")
        tap("Build exact preview")
        find("Read page as text").assertExists()
        tap("Read page as text")
        ui.onNodeWithText("Visit summary", substring = true).assertExists()
        tap("Share a copy")
        find("Share visit.pdf?").assertExists()
        tap("Cancel")
        tap("Change file")
        tap("Back to visit")
        tap("Home")
        tap("Reopen saved preview")
        find("Visit Mode").assertExists()
        ui.onNodeWithText("Preview PDF or CSV").assertDoesNotExist()
        tap("Exit Visit Mode")
    }

    @Suppress("DEPRECATION")
    @Test
    fun grantIsExactReadOnlyAndRevocable() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val data = "synthetic".toByteArray()
        val chooser = Copies.issue(app, data, "daily.csv", "text/csv")
        val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
        val uri = requireNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        val resolver = app.contentResolver
        assertArrayEquals(data, resolver.openInputStream(uri)!!.use { it.readBytes() })
        assertThrows(FileNotFoundException::class.java) { resolver.openFileDescriptor(uri, "rw") }
        assertThrows(FileNotFoundException::class.java) {
            resolver.openFileDescriptor(uri.buildUpon().appendPath("other").build(), "r")
        }
        val read = resolver.openInputStream(uri)!!
        Copies.revoke(app)
        assertEquals("synthetic", read.bufferedReader().use { it.readText() })
        assertTrue(data.all { it.toInt() == 0 })
        assertThrows(FileNotFoundException::class.java) { resolver.openFileDescriptor(uri, "r") }
    }

    @Test
    fun saveAndShareAcceptOnlyTheReportFormatsAndNames() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val names =
            Dataset.entries.map { it.filename to "text/csv" } + ("visit.pdf" to "application/pdf")
        for ((name, mime) in names) {
            val picker = createDocument(app, name, mime)
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.action)
            assertNotNull(picker.component)
            assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE))
            assertEquals(name, picker.getStringExtra(Intent.EXTRA_TITLE))
            assertTrue(picker.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false))
            assertEquals(mime, picker.type)
            Copies.issue(app, byteArrayOf(1), name, mime)
            Copies.revoke(app)
        }
        for (
        (name, mime) in
        listOf(
            "../visit.pdf" to "application/pdf",
            "unreviewed.csv" to "text/csv",
            "daily.csv" to "application/pdf",
            "visit.pdf" to "*/*"
        )
        ) {
            assertThrows(IllegalArgumentException::class.java) { createDocument(app, name, mime) }
            assertThrows(IllegalArgumentException::class.java) {
                Copies.issue(app, byteArrayOf(1), name, mime)
            }
        }
    }

    @Test
    fun invalidPickerResultsCannotStartWriting() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        fun writeTo(text: String) = Intent().apply {
            data = Uri.parse(text)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val destination = "content://dev.example/document/report"
        for (
        result in
        listOf(
            Intent(),
            Intent().setData(Uri.parse(destination)),
            writeTo("file:///example.pdf"),
            writeTo("content://dev.safekin.trial.visit/document/report"),
            writeTo("content://dev.example/tree/report"),
            writeTo(destination + "#fragment"),
            writeTo(destination).addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION),
            writeTo(destination).apply {
                clipData = ClipData.newPlainText("unexpected", "extra")
            },
            writeTo(destination).apply { selector = Intent(Intent.ACTION_VIEW) }
        )
        ) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    saveDocument(app, result, "visit.pdf", "application/pdf", 1, {}) {
                        fail("Unexpected document write")
                    }
                }
            }
        }
    }
}
