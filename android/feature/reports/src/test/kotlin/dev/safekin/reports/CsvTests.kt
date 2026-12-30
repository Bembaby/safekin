package dev.safekin.reports

import dev.safekin.domain.Selection
import dev.safekin.domain.SleepPhase
import dev.safekin.domain.Stage
import dev.safekin.domain.Template
import dev.safekin.domain.compare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvTests {
    @Test
    fun exactRowsReproduceMedians() {
        csv(example(), Dataset.DAILY).use { file ->
            assertEquals(35, file.rowCount)
            val rows = (1..35).map { file.text(it).split(',') }
            val columns = file.text(0).split(',')
            fun List<String>.field(name: String) = this[columns.indexOf(name)]
            assertEquals(
                listOf("2026-11-12", "2026-11-22", "2026-12-04"),
                rows.filter { it.field("quantity") == "" }.map { it.field("report_date") }
            )
            assertEquals(3, rows.count { it.field("exclusion") == "MISSING" })
            val values = rows.map { it.field("quantity").toIntOrNull() }
            assertEquals(5200.0, compare(values).earlier.median!!, 0.0)
            assertEquals(3900.0, compare(values).recent.median!!, 0.0)
        }
        val file = csv(example(firstStep = 0), Dataset.DAILY)
        assertTrue(file.text(1).contains("STEPS,0,steps"))
        file.close()
        assertThrows(IllegalStateException::class.java) { file.bytes() }
        assertThrows(IllegalStateException::class.java) { file.text(1) }
    }

    @Test
    fun anAbsentSleepDayHasNoNumericSessionCount() {
        val visit = example(Selection(period, Template.SLEEP))
        csv(visit, Dataset.DAILY).use { file ->
            val fields = file.text(0).split(',')
            fun cell(row: Int, name: String) = file.text(row).split(',')[fields.indexOf(name)]
            assertEquals("MISSING", cell(1, "quality"))
            assertEquals("", cell(1, "sessions"))
            assertEquals("", cell(1, "quantity"))
            assertEquals("1", cell(35, "sessions"))
            assertEquals("25200", cell(35, "quantity"))
        }
    }

    @Test
    fun onlySelectedSchemasAndSafeValues() {
        val request =
            Selection(
                period,
                detail = true,
                name = "=PRIVATE",
                question = "private question",
                noteIds = setOf(entry.id),
                age = 53
            )
        val visit = example(request, source = "=dangerous\twriter,\r\n")
        for (schema in Dataset.entries - Dataset.WEARABLE) {
            assertTrue(schema.available(visit))
            csv(visit, schema).use { file ->
                assertEquals(file.bytes().size, file.size)
                val text = file.bytes().decodeToString()
                for (
                unsafe in
                listOf(
                    "PRIVATE",
                    "question",
                    "Morning",
                    "dangerous",
                    "not-a-file-id",
                    "redacted",
                    entry.id.toString()
                )
                ) {
                    assertFalse(text.contains(unsafe))
                }
                assertTrue(text.endsWith("\r\n"))
                val lines = text.removeSuffix("\r\n").split("\r\n")
                assertEquals(file.rowCount + 1, lines.size)
                assertTrue(lines.all { it.split(',').size == lines[0].split(',').size })
                lines.forEachIndexed { i, line -> assertEquals(line, file.text(i)) }
                when (schema) {
                    Dataset.DAILY -> assertEquals(105, file.rowCount)

                    Dataset.PULSE -> assertEquals(2, file.rowCount)

                    Dataset.CUFF ->
                        assertTrue(file.text(1).contains("-18000,118,72,mmHg,MANUAL,UPPER_ARM"))

                    Dataset.SESSIONS -> assertTrue(file.text(1).contains(",25200,SESSION,"))

                    Dataset.STAGES -> assertTrue(file.text(2).contains("REM,STAGE,REPORTED"))

                    Dataset.ACTIVITY -> assertTrue(file.text(1).endsWith("MAY_OVERLAP"))

                    Dataset.WEARABLE -> error("Optional measurements are off by default")
                }
            }
        }
        val limited = example()
        for (schema in Dataset.entries - Dataset.DAILY) {
            assertFalse(schema.available(limited))
            assertThrows(IllegalArgumentException::class.java) { csv(limited, schema) }
        }
    }

    @Test
    fun rejectInvalidStageAndDoNotFlattenMidnight() {
        val visit = example(Selection(period, Template.SLEEP, detail = true))
        val item = visit.observations.single()
        val invalid =
            item.copy(stages = listOf(Stage(item.start.minusSeconds(1), item.end, SleepPhase.REM)))
        assertThrows(IllegalArgumentException::class.java) {
            csv(visit.copy(observations = listOf(invalid)), Dataset.STAGES)
        }
        csv(visit, Dataset.STAGES).use { file ->
            assertTrue(file.text(1).contains("2026-12-07,1,2026-12-07T04:00:00Z"))
        }
    }
}
