package dev.safekin.reports

import dev.safekin.domain.Metric
import dev.safekin.domain.Recording
import dev.safekin.domain.Selection
import dev.safekin.domain.Template
import dev.safekin.domain.Visit
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTests {
    private val request = exampleSummary()

    private fun readExample(file: PreparedFile, paper: Paper): String {
        assertEquals("visit.pdf", file.name)
        assertEquals("application/pdf", file.mime)
        val bytes = file.bytes()
        assertEquals(file.size, bytes.size)
        return Loader.loadPDF(bytes).use { doc ->
            assertEquals(file.pages.size, doc.numberOfPages)
            val catalog = doc.documentCatalog
            assertEquals("en-US", catalog.language)
            assertNull(catalog.metadata)
            val info = doc.documentInformation
            assertEquals(setOf("Title", "Creator"), info.metadataKeys)
            assertEquals("SafeKin visit summary", info.title)
            assertEquals("SafeKin", info.creator)
            assertTrue(catalog.markInfo.isMarked)
            val tree = catalog.structureTreeRoot
            assertEquals(doc.numberOfPages, tree.parentTree.numbers.size)
            for ((i, page) in doc.pages.withIndex()) {
                assertEquals(paper.height, page.mediaBox.height.toInt())
                assertEquals(paper.width, page.mediaBox.width.toInt())
                assertEquals(i, page.structParents)
                for (font in page.resources.fontNames) {
                    assertTrue(page.resources.getFont(font).isEmbedded)
                    assertTrue(
                        page.resources.getFont(font).cosObject.containsKey(COSName.TO_UNICODE)
                    )
                }
                assertTrue(page.annotations.isEmpty())
            }
            assertNull(catalog.openAction)
            assertNull(catalog.names)
            val content = PDFTextStripper().getText(doc)
            assertFalse(content.contains(hidden.text))
            assertFalse(content.contains("not-a-file-id"))
            assertTrue(content.contains("Visit summary"))
            assertTrue(content.contains("SYNTHETIC EXAMPLE"))
            content
        }
    }

    private fun inspect(file: PreparedFile, paper: Paper): String {
        val content = readExample(file, paper)
        assertTrue(content.contains("3,900"))
        assertTrue(content.contains("5,200"))
        assertTrue(content.contains("26 of 28"))
        assertTrue(content.contains("6 of 7"))
        return content
    }

    @Test
    fun allReportTemplatesRespectTheSelectedSectionsAndNotes() {
        for (template in Template.entries) {
            val plan = when (template) {
                Template.SYMPTOMS -> Selection(period, template, noteIds = setOf(entry.id))
                Template.CUSTOM -> Selection(period, template, metrics = setOf(Metric.SLEEP))
                else -> Selection(period, template)
            }
            val visit = example(plan)
            for (paper in Paper.entries) {
                pdf(visit, paper, true).use { file ->
                    val text = readExample(file, paper)
                    assertTrue(text.contains(template.title))
                    for (metric in Metric.entries) {
                        val heading =
                            Regex("(?m)^${metric.title}\\s+/\\s+\\d+ of \\d+ dates recorded")
                        assertEquals(metric in plan.metrics, heading.containsMatchIn(text))
                        assertEquals(
                            metric in plan.metrics,
                            text.contains("${metric.title} by day")
                        )
                    }
                    assertEquals(
                        plan.metrics.size,
                        Regex("Latest source end").findAll(text).count()
                    )
                    assertEquals(plan.includeCuff, text.contains("UPPER ARM"))
                    assertEquals(entry.id in plan.noteIds, text.contains(entry.text))
                    assertFalse(text.contains(request.name))
                    assertFalse(text.contains(request.question))
                    assertFalse(text.contains("Retained observations"))
                    assertFalse(text.contains("600 interval steps"))
                }
            }
        }
    }

    @Test
    fun visitExamplesReportTheLastRecordEndForEachSelectedMetric() {
        val complete = example(exampleComplete())
        val brief = example(exampleSummary())
        val endByMetric = complete.observations.groupBy { it.metric }.mapValues { (_, records) ->
            records.maxOf { it.end }
        }
        assertEquals(endByMetric, complete.imports.mapValues { it.value.latestInRange })
        for (paper in Paper.entries) {
            fun sourceTimes(visit: Visit, withAppendix: Boolean): List<String> =
                pdf(visit, paper, withAppendix).use { output ->
                    inspect(output, paper).lineSequence()
                        .filter { "Latest source end" in it }
                        .map { it.substringAfter("Latest source end ").trim() }
                        .toList()
                }

            val activity = "Dec 7, 2026 06:05."
            val sleep = "Dec 7, 2026 06:00."
            assertEquals(listOf(activity), sourceTimes(brief, false))
            assertEquals(listOf(activity, sleep, activity), sourceTimes(complete, true))
        }
    }

    @Test
    fun everyPaperSizeWithholdsOutsideTimesButKeepsTheImportTime() {
        val report = example(overrideLatest = java.time.Instant.parse("2026-12-08T08:42:00Z"))
        Paper.entries.forEach { paper ->
            pdf(report, paper, false).use { file ->
                val content = inspect(file, paper)
                assertTrue(content.contains("not shown for these dates"))
                assertTrue(content.contains("09:10"))
                assertFalse(content.contains("03:42"))
            }
        }
    }

    @Test
    fun sourceKeyStaysWithTheLastHeartRateRowOnBothPaperSizes() {
        val visit = example(exampleComplete())
        for (paper in Paper.entries) {
            pdf(visit, paper, true).use { file ->
                val keyPage = file.pages.single { lines ->
                    lines.any { "Example tracker, AUTOMATIC, UNKNOWN" in it }
                }
                val text = keyPage.joinToString(" ")
                assertTrue(text.contains("Bpm range"))
                assertTrue(text.contains("2026-12-07"))
                assertTrue(text.contains("74 to 80"))
            }
        }
    }

    @Test
    fun anActivityValueKeepsItsSourceAndOriginalTimesAcrossPageBreaks() {
        for (paper in Paper.entries) {
            for (length in listOf(0, 12, 22, 39, 53, 77)) {
                val source = "Fictional source " + "label ".repeat(length)
                val synthetic =
                    example(
                        exampleComplete(),
                        source = source,
                        method = if (length % 2 == 0) Recording.AUTOMATIC else Recording.UNKNOWN
                    )
                pdf(synthetic, paper, true).use { file ->
                    val page =
                        file.pages.single { lines ->
                            lines.any { it.contains("600 interval steps") }
                        }
                    val content = page.joinToString(" ")
                    assertTrue(content.contains("Fictional source"))
                    assertTrue(content.contains("2026-12-07T11:05:00Z"))
                    assertTrue(content.contains("Original offsets"))
                }
            }
        }
    }

    @Test
    fun singlePageAndTaggedAppendix() {
        for (paper in Paper.entries) {
            pdf(example(request), paper, false).use { output ->
                assertEquals(1, output.pages.size)
                val content = inspect(output, paper)
                assertTrue(content.contains(request.name))
                assertTrue(content.contains(entry.text))
                assertFalse(content.contains("118"))
                assertFalse(content.contains("Appendix"))
            }
            pdf(example(exampleComplete()), paper, true).use { output ->
                val content = inspect(output, paper)
                assertTrue(content.contains("118"))
                assertTrue(content.contains("Appendix"))
                assertTrue(content.contains("2026-12-04"))
                assertTrue(content.contains("No record"))
                assertTrue(content.contains("Unclassified seconds"))
                assertTrue(content.contains("600 interval steps"))
            }
        }
    }

    @Test
    fun excludesUnselectedContextAndHonorsLimits() {
        pdf(example(), Paper.LETTER, false).use {
            val text = inspect(it, Paper.LETTER)
            assertFalse(text.contains(request.name))
            assertFalse(text.contains(entry.text))
        }
        val overflowing = example(request.copy(question = "Line\n".repeat(55)))
        assertThrows(NeedsAppendix::class.java) { pdf(overflowing, Paper.LETTER, false) }
        pdf(overflowing, Paper.A4, true).use {
            val text = inspect(it, Paper.A4)
            assertEquals(55, Regex("Line").findAll(text).count())
        }
        val unexpected = example(request.copy(name = "Name \uD83D\uDE00"))
        assertThrows(UnsupportedText::class.java) { pdf(unexpected, Paper.A4, false) }
    }

    @Test
    fun plainTextOnlyAndDenseDays() {
        val request =
            request.copy(name = "Example ) /OpenAction (", question = "Walk /URI (example)")
        val visit =
            example(request)
                .copy(
                    days =
                        example(request).days.map {
                            if (it.date == period.last) it.copy(detailExpired = true) else it
                        }
                )
        pdf(visit, Paper.LETTER, true).use { output ->
            val content = inspect(output, Paper.LETTER)
            assertTrue(content.contains(request.name))
            assertTrue(content.contains("Recorded*"))
        }
    }
}
