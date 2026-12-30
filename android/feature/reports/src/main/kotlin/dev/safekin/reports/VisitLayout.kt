package dev.safekin.reports

import java.text.Normalizer
import kotlin.math.ceil

/** Positions in points from the top-left corner of the printable page. */
internal class VisitLayout(
    private val doc: TaggedDocument,
    private val example: Boolean,
    private val appendix: Boolean
) {
    private val width = doc.paper.width - 72
    private val limit = doc.paper.height - 65
    private val textDescent = 4
    private val bold = doc.bold
    private val regular = doc.regular
    private var page = doc.addPage()
    private var y = 0
    private var section = "Selected context"

    init {
        runningHeader()
        page.draw("Visit summary", 36, 83, 24, bold, INK, "H1")
        y = 106
    }

    private fun runningHeader() {
        page.band(36, 28, 4, 20, TEAL)
        page.draw("SafeKin", 48, 44, 15, bold, TEAL, if (page.index == 0) "P" else "Artifact")
        val label = if (example) "SYNTHETIC EXAMPLE" else "PRIVATE COPY"
        page.draw(
            label,
            width + 36 - ceil(bold.measure(label, 10)).toInt(),
            43,
            10,
            bold,
            MUTED,
            if (page.index == 0) "P" else "Artifact"
        )
    }

    fun next(title: String) {
        if (!appendix) throw NeedsAppendix()
        if (page.index == 0) {
            page.draw(
                "See the appendix from page 2 for additional selected information.",
                36,
                doc.paper.height - 56,
                9,
                bold,
                TEAL
            )
        }
        page = doc.addPage()
        runningHeader()
        val label = "Appendix  /  $title"
        val size =
            (18 downTo 13).firstOrNull { bold.measure(label, it) <= width } ?: throw TooLarge()
        page.draw(label, 36, 79, size, bold, INK, "H2")
        y = 102
        section = title
    }

    fun heading(title: String, reserve: Int = 24) {
        if (y + 35 + reserve > limit) {
            next(title)
            return
        }
        section = title
        y += 14
        page.draw(title, 36, y, 13, bold, TEAL, "H2")
        y += 21
    }

    fun appendixSection(title: String, minimumSpace: Int = 175) {
        if (page.index == 0 || limit - y < minimumSpace) next(title) else heading(title, 130)
    }

    private fun wrap(text: String, face: Face, size: Int): List<String> {
        val result = mutableListOf<String>()
        for (p in Normalizer.normalize(text, Normalizer.Form.NFC).split('\n')) {
            if (p.isEmpty()) result += " "
            var start = 0
            while (start < p.length) {
                var end = start
                var line = 0.0
                var space = -1
                while (end < p.length) {
                    val c = p[end]
                    line += face.width(c, size)
                    if (line > width - 2) break
                    if (c == ' ') space = end
                    end++
                }
                if (end < p.length && space > start) end = space + 1
                if (start == end) throw UnsupportedText()
                result += p.substring(start, end)
                start = end
                if (result.size > 2500) throw TooLarge()
            }
        }
        return result
    }

    /**
     * Match the actual wrap and leading so a source, timestamp and first value can travel together.
     */
    fun paragraphHeight(text: String, small: Boolean = false): Int {
        val size = if (small) 10 else 11
        return wrap(text, regular, size).size * (size + 4) + 3
    }

    fun keepTogether(height: Int) {
        if (y > 102 && y + height > limit) next(section)
    }

    fun paragraph(text: String, strong: Boolean = false, small: Boolean = false) {
        val size = if (small) 10 else 11
        val face = if (strong) bold else regular
        for (line in wrap(text, face, size)) {
            if (y + textDescent > limit) next(section)
            page.draw(line, 36, y, size, face, if (small) MUTED else INK)
            y += size + 4
        }
        y += 3
    }

    fun table(
        headers: List<String>,
        fractions: List<Int>,
        rows: List<List<String>>,
        bars: List<Double?>? = null,
        hasSourceKey: Boolean = false
    ) {
        require(headers.size == fractions.size && fractions.sum() == 100)
        if (rows.isEmpty()) return
        val step = 21
        val gap = 13
        val columns = fractions.map { width * it / 100 }
        var index = 0
        while (index < rows.size) {
            val remaining = rows.size - index
            val room = limit - y
            // Keep at least the start of the source key with its table on the final page.
            val lastPage = remaining + 1 <= room / step
            val reserve = if (hasSourceKey && lastPage) gap + textDescent else 0
            val count = minOf((room - reserve) / step - 1, remaining)
            if (count <= 0) {
                next(section)
                continue
            }
            val start = index
            val range = headers.let { listOf(it) } + rows.subList(index, index + count)
            page.group("Table") { table ->
                range.mapIndexed { offset, cells ->
                    require(cells.size == headers.size)
                    val header = offset == 0
                    val face = if (header) bold else regular
                    val color = if (header) "1 1 1" else INK
                    if (header || offset % 2 == 0) {
                        page.band(36, y - 12, width, step, if (header) TEAL else PALE)
                    }
                    if (bars != null && !header) {
                        bars[start + offset - 1]?.let {
                            val span = columns[1] - 85
                            if (it > 0) {
                                page.band(
                                    36 + columns[0] + 75,
                                    y - 6,
                                    maxOf(1, (it.coerceIn(0.0, 1.0) * span).toInt()),
                                    8,
                                    TEAL
                                )
                            }
                        }
                    }
                    val row =
                        page.group("TR", table) { parent ->
                            var x = 42
                            cells.mapIndexed { i, cell ->
                                if (face.measure(cell, 10) > columns[i] - 10) throw TooLarge()
                                val id =
                                    page.draw(
                                        cell,
                                        x,
                                        y + 2,
                                        10,
                                        face,
                                        color,
                                        if (header) "TH" else "TD",
                                        parent
                                    )
                                x += columns[i]
                                id
                            }
                        }
                    y += step
                    row
                }
            }
            index += count
            y += gap
        }
    }
}
