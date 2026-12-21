package dev.safekin.reports

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.util.zip.DeflaterOutputStream

/** Fixed PDF 1.7 grammar. Variable text enters only through glyph IDs and Unicode maps. */
internal class PdfObjects {
    private val buffer = ByteArrayOutputStream()
    private val offsets = mutableListOf(0)

    init {
        write("%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n")
    }

    fun reserve(): Int {
        offsets.add(-1)
        return offsets.lastIndex
    }

    private fun write(value: String) {
        buffer.write(value.toByteArray(Charsets.ISO_8859_1))
    }

    private fun begin(number: Int) {
        require(offsets[number] == -1)
        offsets[number] = buffer.size()
        write("$number 0 obj\n")
    }

    fun objectOf(value: String, number: Int = reserve()): Int {
        begin(number)
        write("<< $value >>\nendobj\n")
        if (buffer.size() > MAX_BYTES) throw TooLarge()
        return number
    }

    fun stream(bytes: ByteArray, extra: String = ""): Int {
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { it.write(bytes) }
        val number = reserve()
        begin(number)
        write("<< /Length ${compressed.size()} /Filter /FlateDecode $extra >>\nstream\n")
        compressed.writeTo(buffer)
        write("\nendstream\nendobj\n")
        if (buffer.size() > MAX_BYTES) throw TooLarge()
        return number
    }

    fun finish(catalog: Int): ByteArray {
        val info = objectOf("/Title (SafeKin visit summary) /Creator (SafeKin)")
        val xref = buffer.size()
        write("xref\n0 ${offsets.size}\n0000000000 65535 f \n")
        for (offset in offsets.drop(1)) {
            check(offset > 0)
            write(offset.toString().padStart(10, '0') + " 00000 n \n")
        }
        write(
            "trailer\n<< /Size ${offsets.size} /Root $catalog 0 R /Info $info 0 R >>\nstartxref\n$xref\n%%EOF\n"
        )
        if (buffer.size() > MAX_BYTES) throw TooLarge()
        return buffer.toByteArray()
    }
}

internal fun hex(value: Int) = value.toString(16).padStart(4, '0')

/** Only the two verified, bundled Noto faces. No user font parser or external lookup. */
internal class Face(val bold: Boolean) {
    private val base = "NotoSans-" + if (bold) "Bold" else "Regular"
    val key = if (bold) "F2" else "F1"

    private fun resource(suffix: String) = checkNotNull(
        Face::class.java.getResourceAsStream("/dev/safekin/reports/fonts/$base.$suffix")
    )

    private val used = linkedMapOf<Char, Int>()
    private val glyphs = IntArray(65536)
    private val widths = IntArray(65536)
    private val box =
        resource("metrics").use {
            val input = DataInputStream(it.buffered())
            val header = List(7) { input.readShort().toInt() }
            while (true) {
                val hi = input.read()
                if (hi < 0) break
                val code = (hi shl 8) or input.readUnsignedByte()
                glyphs[code] = input.readUnsignedShort()
                widths[code] = input.readUnsignedShort()
            }
            header
        }

    fun width(c: Char, size: Int): Double {
        if (glyphs[c.code] == 0 || c in '\u0300'..'\u036f') throw UnsupportedText()
        return widths[c.code] * size / 1000.0
    }

    fun measure(text: String, size: Int) = text.sumOf { width(it, size) }

    fun encode(text: String): String = buildString {
        for (c in text) {
            width(c, 1)
            append(hex(used.getOrPut(c) { used.size + 1 }))
        }
    }

    fun embed(pdf: PdfObjects): Int {
        val bytes = resource("ttf").use { it.readBytes() }
        val fontFile = pdf.stream(bytes, "/Length1 ${bytes.size}")
        val descriptor =
            pdf.objectOf(
                "/Type /FontDescriptor /FontName /$base /Flags 32 " +
                    "/FontBBox [${box.take(4).joinToString(" ")}] " +
                    "/ItalicAngle 0 /Ascent ${box[4]} " +
                    "/Descent ${box[5]} /CapHeight ${box[6]} /StemV ${if (bold) 130 else 80} /FontFile2 $fontFile 0 R"
            )
        val mapping = ByteArray((used.size + 1) * 2)
        for ((c, cid) in used) {
            mapping[cid * 2] = (glyphs[c.code] shr 8).toByte()
            mapping[cid * 2 + 1] = glyphs[c.code].toByte()
        }
        val cidToGlyph = pdf.stream(mapping)
        val widthTable = used.keys.joinToString(" ") { widths[it.code].toString() }
        val descendant =
            pdf.objectOf(
                "/Type /Font /Subtype /CIDFontType2 /BaseFont /$base " +
                    "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> " +
                    "/FontDescriptor $descriptor 0 R /W [1 [$widthTable]] /CIDToGIDMap $cidToGlyph 0 R"
            )
        val map = buildString {
            append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
            append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
            append("/CMapName /SafeKinUnicode$key def\n/CMapType 2 def\n")
            append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
            for (chunk in used.entries.chunked(100)) {
                append("${chunk.size} beginbfchar\n")
                for ((c, cid) in chunk) append("<${hex(cid)}> <${hex(c.code)}>\n")
                append("endbfchar\n")
            }
            append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
        }
        val unicode = pdf.stream(map.toByteArray(Charsets.US_ASCII))
        return pdf.objectOf(
            "/Type /Font /Subtype /Type0 /BaseFont /$base /Encoding /Identity-H " +
                "/DescendantFonts [$descendant 0 R] /ToUnicode $unicode 0 R"
        )
    }
}
