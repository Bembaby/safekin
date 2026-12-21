package dev.safekin.reports

enum class Paper(val label: String, val width: Int, val height: Int) {
    LETTER("US Letter", 612, 792),
    A4("A4", 595, 842)
}

internal const val TEAL = "0.035 0.345 0.322"
internal const val INK = "0.075 0.153 0.224"
internal const val MUTED = "0.23 0.31 0.38"
internal const val PALE = "0.915 0.953 0.945"
internal const val LINE = "0.79 0.84 0.85"

internal fun refs(items: List<Int>) = items.joinToString(" ", "[", "]") { "$it 0 R" }

internal class TaggedDocument(val paper: Paper) {
    val regular = Face(false)
    val bold = Face(true)
    val pdf = PdfObjects()
    val pages = mutableListOf<Page>()
    val structure = pdf.reserve()
    val document = pdf.reserve()
    val pageTree = pdf.reserve()
    val fonts = pdf.reserve()
    val top = mutableListOf<Int>()

    inner class Page(val index: Int) {
        val id = pdf.reserve()
        val elements = mutableListOf<Int>()
        val plain = mutableListOf<String>()
        private val ops = StringBuilder()
        private val height = paper.height

        fun band(x: Int, y: Int, w: Int, h: Int, color: String) {
            ops.append("/Artifact BMC q $color rg $x ${height - y - h} $w $h re f Q EMC\n")
        }

        fun group(tag: String, parent: Int = document, populate: (Int) -> List<Int>): Int {
            val node = pdf.reserve()
            val kids = populate(node)
            check(kids.isNotEmpty())
            pdf.objectOf(
                "/Type /StructElem /S /$tag /P $parent 0 R /Pg $id 0 R /K ${refs(kids)}",
                node
            )
            if (parent == document) top += node
            return node
        }

        fun draw(
            value: String,
            x: Int,
            y: Int,
            size: Int,
            face: Face,
            color: String,
            tag: String = "P",
            parent: Int = document
        ): Int {
            val node =
                if (tag == "Artifact") {
                    ops.append("/Artifact BMC ")
                    0
                } else {
                    val mcid = elements.size
                    val scope = if (tag == "TH") "/A << /O /Table /Scope /Column >>" else ""
                    val number =
                        pdf.objectOf(
                            "/Type /StructElem /S /$tag /P $parent 0 R /Pg $id 0 R /K $mcid $scope"
                        )
                    if (parent == document) top += number
                    elements += number
                    ops.append("/$tag << /MCID $mcid >> BDC ")
                    plain.add(value)
                    number
                }
            check(x + face.measure(value, size) <= paper.width - 31 && y < height)
            ops.append(
                "BT /${face.key} $size Tf $color rg $x ${height - y} Td " +
                    "<${face.encode(value)}> Tj ET EMC\n"
            )
            return node
        }

        fun finish() {
            band(36, height - 48, paper.width - 72, 1, LINE)
            draw(
                "For discussion only. No diagnosis or emergency alerts.",
                36,
                height - 29,
                9,
                regular,
                MUTED,
                "Artifact"
            )
            val label = "${index + 1} / ${pages.size}"
            draw(
                label,
                paper.width - 36 - kotlin.math.ceil(bold.measure(label, 10)).toInt(),
                height - 29,
                10,
                bold,
                MUTED,
                "Artifact"
            )
            val content = pdf.stream(ops.toString().toByteArray(Charsets.US_ASCII))
            ops.clear()
            pdf.objectOf(
                "/Type /Page /Parent $pageTree 0 R /MediaBox [0 0 ${paper.width} $height] " +
                    "/Resources << /Font $fonts 0 R >> /Tabs /S /StructParents $index /Contents $content 0 R",
                id
            )
        }
    }

    fun addPage(): Page {
        if (pages.size >= 100) throw TooLarge()
        return Page(pages.size).also { pages.add(it) }
    }

    fun finish(): PreparedFile {
        pages.forEach { it.finish() }
        pdf.objectOf("/F1 ${regular.embed(pdf)} 0 R /F2 ${bold.embed(pdf)} 0 R", fonts)
        pdf.objectOf(
            "/Type /Pages /Kids ${refs(pages.map { it.id })} /Count ${pages.size}",
            pageTree
        )
        val tree =
            pdf.objectOf(
                "/Nums [" + pages.joinToString(" ") { "${it.index} ${refs(it.elements)}" } + "]"
            )
        pdf.objectOf("/Type /StructElem /S /Document /P $structure 0 R /K ${refs(top)}", document)
        pdf.objectOf(
            "/Type /StructTreeRoot /K [$document 0 R] /ParentTree $tree 0 R " +
                "/ParentTreeNextKey ${pages.size}",
            structure
        )
        val catalog =
            pdf.objectOf(
                "/Type /Catalog /Pages $pageTree 0 R /Lang (en-US) " +
                    "/MarkInfo << /Marked true >> /StructTreeRoot $structure 0 R " +
                    "/ViewerPreferences << /DisplayDocTitle true >>"
            )
        return PreparedFile(
            "visit.pdf",
            "application/pdf",
            pdf.finish(catalog),
            pages = pages.map { it.plain.toList() }
        )
    }
}
