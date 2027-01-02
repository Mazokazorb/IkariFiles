package com.mazokazorb.ikarifiles.util

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.nio.charset.Charset
import java.util.zip.ZipFile

sealed class OfficeBlock {
    data class Heading(val text: String, val level: Int = 1) : OfficeBlock()
    data class Paragraph(val text: String) : OfficeBlock()
    data class Bullet(val text: String) : OfficeBlock()
    data class TableRow(val cells: List<String>) : OfficeBlock()
}

data class OfficeSection(
    val title: String? = null,
    val blocks: List<OfficeBlock>
)

data class OfficeDocumentContent(
    val formatLabel: String,
    val sections: List<OfficeSection>,
    val truncated: Boolean = false
) {
    val plainText: String by lazy {
        buildString {
            sections.forEachIndexed { idx, sec ->
                if (!sec.title.isNullOrBlank()) {
                    if (idx > 0) append("\n\n")
                    append("=== ").append(sec.title).append(" ===\n")
                }
                sec.blocks.forEach { b ->
                    when (b) {
                        is OfficeBlock.Heading -> append("\n").append(b.text).append("\n")
                        is OfficeBlock.Paragraph -> append(b.text).append("\n")
                        is OfficeBlock.Bullet -> append("• ").append(b.text).append("\n")
                        is OfficeBlock.TableRow -> append(b.cells.joinToString("\t")).append("\n")
                    }
                }
            }
        }.trim()
    }
}

object OfficeTextExtractor {
    private val WS_REGEX = Regex("\\s+")
    private val NEWLINES_REGEX = Regex("\\n+")
    private const val MAX_BLOCKS = 2500
    private const val MAX_SHEETS_OR_SLIDES = 80

    val SUPPORTED_EXTENSIONS = setOf(
        "docx", "docm", "dotx", "dotm",
        "xlsx", "xlsm", "xltx", "xltm",
        "pptx", "pptm", "ppsx", "ppsm", "potx", "potm",
        "odt", "ods", "odp", "rtf"
    )

    fun isSupported(ext: String): Boolean = ext.lowercase() in SUPPORTED_EXTENSIONS

    fun extract(file: File): OfficeDocumentContent {
        val ext = file.extension.lowercase()
        return when (ext) {
            "docx", "docm", "dotx", "dotm" -> extractDocx(file, ext.uppercase())
            "odt", "ods", "odp" -> extractOdf(file, ext.uppercase())
            "pptx", "pptm", "ppsx", "ppsm", "potx", "potm" -> extractPptx(file, ext.uppercase())
            "xlsx", "xlsm", "xltx", "xltm" -> extractXlsx(file, ext.uppercase())
            "rtf" -> extractRtf(file)
            else -> throw UnsupportedOperationException("Formato não suportado para visualização integrada: .$ext")
        }
    }

    private fun newParser(stream: InputStream): XmlPullParser {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(stream, "UTF-8")
        return parser
    }

    private fun localName(tag: String?): String {
        if (tag == null) return ""
        val colon = tag.indexOf(':')
        return if (colon >= 0) tag.substring(colon + 1) else tag
    }

    private fun attrValue(parser: XmlPullParser, localAttr: String): String? {
        for (i in 0 until parser.attributeCount) {
            if (localName(parser.getAttributeName(i)) == localAttr) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun extractDocx(file: File, label: String): OfficeDocumentContent {
        val blocks = mutableListOf<OfficeBlock>()
        var truncated = false
        ZipFile(file).use { zf ->
            val entry = zf.getEntry("word/document.xml")
                ?: throw IllegalStateException("Arquivo DOCX inválido (document.xml ausente).")
            zf.getInputStream(entry).use { ins ->
                val p = newParser(ins)
                var event = p.eventType
                var inParagraph = false
                var inText = false
                var inTableCell = false
                var inTableRow = false
                var isBullet = false
                var headingLevel = 0
                val pBuf = StringBuilder()
                val rowCells = mutableListOf<String>()
                val cellBuf = StringBuilder()

                while (event != XmlPullParser.END_DOCUMENT) {
                    if (blocks.size >= MAX_BLOCKS) {
                        truncated = true
                        break
                    }
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (localName(p.name)) {
                                "tr" -> {
                                    inTableRow = true
                                    rowCells.clear()
                                }
                                "tc" -> {
                                    inTableCell = true
                                    cellBuf.setLength(0)
                                }
                                "p" -> {
                                    inParagraph = true
                                    isBullet = false
                                    headingLevel = 0
                                    pBuf.setLength(0)
                                }
                                "pStyle" -> {
                                    val style = attrValue(p, "val")?.lowercase().orEmpty()
                                    headingLevel = when {
                                        style.contains("heading1") || style.contains("titulo1") || style == "title" || style == "ttulo" -> 1
                                        style.contains("heading2") || style.contains("titulo2") || style.contains("subtitle") -> 2
                                        style.contains("heading3") || style.contains("titulo3") || style.contains("heading") -> 3
                                        else -> headingLevel
                                    }
                                }
                                "numPr" -> if (inParagraph) isBullet = true
                                "t" -> inText = true
                                "tab" -> {
                                    if (inTableCell) cellBuf.append(' ')
                                    else if (inParagraph) pBuf.append("    ")
                                }
                                "br" -> {
                                    if (inTableCell) cellBuf.append(' ')
                                    else if (inParagraph) pBuf.append('\n')
                                }
                            }
                        }
                        XmlPullParser.TEXT -> {
                            if (inText) {
                                val t = p.text.orEmpty()
                                if (inTableCell) cellBuf.append(t)
                                else if (inParagraph) pBuf.append(t)
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (localName(p.name)) {
                                "t" -> inText = false
                                "p" -> {
                                    if (inTableCell) {
                                        if (cellBuf.isNotEmpty()) cellBuf.append(' ')
                                    } else {
                                        val txt = pBuf.toString().trim()
                                        if (txt.isNotEmpty()) {
                                            blocks.add(
                                                when {
                                                    headingLevel > 0 -> OfficeBlock.Heading(txt, headingLevel)
                                                    isBullet -> OfficeBlock.Bullet(txt)
                                                    else -> OfficeBlock.Paragraph(txt)
                                                }
                                            )
                                        }
                                    }
                                    inParagraph = false
                                }
                                "tc" -> {
                                    rowCells.add(cellBuf.toString().replace(WS_REGEX, " ").trim())
                                    inTableCell = false
                                }
                                "tr" -> {
                                    if (rowCells.any { it.isNotEmpty() }) {
                                        blocks.add(OfficeBlock.TableRow(rowCells.toList()))
                                    }
                                    inTableRow = false
                                }
                            }
                        }
                    }
                    event = p.next()
                }
            }
        }
        return OfficeDocumentContent(label, listOf(OfficeSection(null, blocks)), truncated)
    }

    private fun extractOdf(file: File, label: String): OfficeDocumentContent {
        val blocks = mutableListOf<OfficeBlock>()
        var truncated = false
        ZipFile(file).use { zf ->
            val entry = zf.getEntry("content.xml")
                ?: throw IllegalStateException("Arquivo $label inválido (content.xml ausente).")
            zf.getInputStream(entry).use { ins ->
                val p = newParser(ins)
                var event = p.eventType
                var inHeading = false
                var headingLevel = 1
                var inParagraph = false
                var inListItem = false
                var inTableRow = false
                var inTableCell = false
                val pBuf = StringBuilder()
                val cellBuf = StringBuilder()
                val rowCells = mutableListOf<String>()

                while (event != XmlPullParser.END_DOCUMENT) {
                    if (blocks.size >= MAX_BLOCKS) {
                        truncated = true
                        break
                    }
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            when (localName(p.name)) {
                                "table-row" -> {
                                    inTableRow = true
                                    rowCells.clear()
                                }
                                "table-cell" -> {
                                    inTableCell = true
                                    cellBuf.setLength(0)
                                }
                                "list-item" -> inListItem = true
                                "h" -> {
                                    inHeading = true
                                    headingLevel = (attrValue(p, "outline-level")?.toIntOrNull() ?: 1).coerceIn(1, 3)
                                    pBuf.setLength(0)
                                }
                                "p" -> {
                                    inParagraph = true
                                    pBuf.setLength(0)
                                }
                                "tab" -> {
                                    if (inTableCell) cellBuf.append(' ')
                                    else pBuf.append("    ")
                                }
                                "line-break" -> {
                                    if (inTableCell) cellBuf.append(' ')
                                    else pBuf.append('\n')
                                }
                                "s" -> {
                                    val count = (attrValue(p, "c")?.toIntOrNull() ?: 1).coerceAtMost(8)
                                    val sp = " ".repeat(count)
                                    if (inTableCell) cellBuf.append(sp)
                                    else pBuf.append(sp)
                                }
                            }
                        }
                        XmlPullParser.TEXT -> {
                            if (inHeading || inParagraph) {
                                val t = p.text.orEmpty()
                                if (inTableCell) cellBuf.append(t)
                                else pBuf.append(t)
                            }
                        }
                        XmlPullParser.END_TAG -> {
                            when (localName(p.name)) {
                                "h" -> {
                                    val txt = pBuf.toString().trim()
                                    if (txt.isNotEmpty() && !inTableCell) {
                                        blocks.add(OfficeBlock.Heading(txt, headingLevel))
                                    }
                                    inHeading = false
                                }
                                "p" -> {
                                    if (inTableCell) {
                                        if (cellBuf.isNotEmpty()) cellBuf.append(' ')
                                    } else {
                                        val txt = pBuf.toString().trim()
                                        if (txt.isNotEmpty()) {
                                            blocks.add(
                                                if (inListItem) OfficeBlock.Bullet(txt)
                                                else OfficeBlock.Paragraph(txt)
                                            )
                                        }
                                    }
                                    inParagraph = false
                                }
                                "list-item" -> inListItem = false
                                "table-cell" -> {
                                    if (inTableRow) {
                                        rowCells.add(cellBuf.toString().replace(WS_REGEX, " ").trim())
                                    }
                                    inTableCell = false
                                }
                                "table-row" -> {
                                    if (rowCells.any { it.isNotEmpty() }) {
                                        blocks.add(OfficeBlock.TableRow(rowCells.toList()))
                                    }
                                    inTableRow = false
                                }
                            }
                        }
                    }
                    event = p.next()
                }
            }
        }
        return OfficeDocumentContent(label, listOf(OfficeSection(null, blocks)), truncated)
    }

    private fun extractPptx(file: File, label: String): OfficeDocumentContent {
        val sections = mutableListOf<OfficeSection>()
        var totalBlocks = 0
        var truncated = false
        val slideRegex = Regex("^ppt/slides/slide(\\d+)\\.xml$")
        ZipFile(file).use { zf ->
            val slideEntries = zf.entries().toList()
                .mapNotNull { e -> slideRegex.matchEntire(e.name)?.let { it.groupValues[1].toInt() to e } }
                .sortedBy { it.first }
                .take(MAX_SHEETS_OR_SLIDES)

            for ((num, entry) in slideEntries) {
                if (totalBlocks >= MAX_BLOCKS) {
                    truncated = true
                    break
                }
                val slideBlocks = mutableListOf<OfficeBlock>()
                zf.getInputStream(entry).use { ins ->
                    val p = newParser(ins)
                    var event = p.eventType
                    var inParagraph = false
                    var inText = false
                    val buf = StringBuilder()
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> when (localName(p.name)) {
                                "p" -> {
                                    inParagraph = true
                                    buf.setLength(0)
                                }
                                "t" -> inText = true
                                "br" -> if (inParagraph) buf.append('\n')
                            }
                            XmlPullParser.TEXT -> if (inText && inParagraph) buf.append(p.text.orEmpty())
                            XmlPullParser.END_TAG -> when (localName(p.name)) {
                                "t" -> inText = false
                                "p" -> {
                                    val txt = buf.toString().trim()
                                    if (txt.isNotEmpty()) {
                                        if (slideBlocks.isEmpty()) slideBlocks.add(OfficeBlock.Heading(txt, 2))
                                        else slideBlocks.add(OfficeBlock.Paragraph(txt))
                                        totalBlocks++
                                    }
                                    inParagraph = false
                                }
                            }
                        }
                        event = p.next()
                    }
                }
                if (slideBlocks.isNotEmpty()) {
                    sections.add(OfficeSection(title = "Slide $num", blocks = slideBlocks))
                }
            }
        }
        return OfficeDocumentContent(label, sections.ifEmpty { listOf(OfficeSection(null, emptyList())) }, truncated)
    }

    private fun extractXlsx(file: File, label: String): OfficeDocumentContent {
        val sections = mutableListOf<OfficeSection>()
        var totalBlocks = 0
        var truncated = false
        val sheetRegex = Regex("^xl/worksheets/sheet(\\d+)\\.xml$")
        ZipFile(file).use { zf ->
            val sharedStrings = mutableListOf<String>()
            zf.getEntry("xl/sharedStrings.xml")?.let { ssEntry ->
                zf.getInputStream(ssEntry).use { ins ->
                    val p = newParser(ins)
                    var event = p.eventType
                    var inSi = false
                    var inT = false
                    val buf = StringBuilder()
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> when (localName(p.name)) {
                                "si" -> { inSi = true; buf.setLength(0) }
                                "t" -> if (inSi) inT = true
                            }
                            XmlPullParser.TEXT -> if (inT) buf.append(p.text.orEmpty())
                            XmlPullParser.END_TAG -> when (localName(p.name)) {
                                "t" -> inT = false
                                "si" -> {
                                    sharedStrings.add(buf.toString())
                                    inSi = false
                                }
                            }
                        }
                        event = p.next()
                    }
                }
            }

            val sheetNames = mutableListOf<String>()
            zf.getEntry("xl/workbook.xml")?.let { wbEntry ->
                zf.getInputStream(wbEntry).use { ins ->
                    val p = newParser(ins)
                    var event = p.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && localName(p.name) == "sheet") {
                            val name = attrValue(p, "name")
                            if (!name.isNullOrBlank()) sheetNames.add(name)
                        }
                        event = p.next()
                    }
                }
            }

            val sheetEntries = zf.entries().toList()
                .mapNotNull { e -> sheetRegex.matchEntire(e.name)?.let { it.groupValues[1].toInt() to e } }
                .sortedBy { it.first }
                .take(MAX_SHEETS_OR_SLIDES)

            sheetEntries.forEachIndexed { idx, (num, entry) ->
                if (totalBlocks >= MAX_BLOCKS) {
                    truncated = true
                    return@forEachIndexed
                }
                val sheetBlocks = mutableListOf<OfficeBlock>()
                zf.getInputStream(entry).use { ins ->
                    val p = newParser(ins)
                    var event = p.eventType
                    var inRow = false
                    var inCell = false
                    var inVal = false
                    var cellType = ""
                    val rowCells = mutableListOf<String>()
                    val valBuf = StringBuilder()

                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (totalBlocks >= MAX_BLOCKS) {
                            truncated = true
                            break
                        }
                        when (event) {
                            XmlPullParser.START_TAG -> when (localName(p.name)) {
                                "row" -> { inRow = true; rowCells.clear() }
                                "c" -> {
                                    inCell = true
                                    cellType = attrValue(p, "t").orEmpty()
                                    valBuf.setLength(0)
                                }
                                "v", "t" -> if (inCell) inVal = true
                            }
                            XmlPullParser.TEXT -> if (inVal && inCell) valBuf.append(p.text.orEmpty())
                            XmlPullParser.END_TAG -> when (localName(p.name)) {
                                "v", "t" -> inVal = false
                                "c" -> {
                                    val raw = valBuf.toString().trim()
                                    val resolved = if (cellType == "s") {
                                        val si = raw.toIntOrNull()
                                        if (si != null && si in sharedStrings.indices) sharedStrings[si] else raw
                                    } else raw
                                    rowCells.add(resolved)
                                    inCell = false
                                }
                                "row" -> {
                                    if (rowCells.any { it.isNotEmpty() }) {
                                        sheetBlocks.add(OfficeBlock.TableRow(rowCells.toList()))
                                        totalBlocks++
                                    }
                                    inRow = false
                                }
                            }
                        }
                        event = p.next()
                    }
                }
                val title = sheetNames.getOrNull(idx) ?: "Planilha $num"
                sections.add(OfficeSection(title = title, blocks = sheetBlocks))
            }
        }
        return OfficeDocumentContent(label, sections.ifEmpty { listOf(OfficeSection(null, emptyList())) }, truncated)
    }

    private fun extractRtf(file: File): OfficeDocumentContent {
        val raw = file.readBytes().toString(Charset.forName("windows-1252"))
        val plain = stripRtf(raw)
        val blocks = plain.split(NEWLINES_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_BLOCKS)
            .map { OfficeBlock.Paragraph(it) }
        return OfficeDocumentContent("RTF", listOf(OfficeSection(null, blocks)))
    }

    private fun stripRtf(rtf: String): String {
        val skipDestinations = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer",
            "headerl", "headerr", "footerl", "footerr", "themedata", "colorschememapping"
        )
        val out = StringBuilder(rtf.length / 2)
        val groupSkip = ArrayDeque<Boolean>()
        var skipping = false
        var i = 0
        val n = rtf.length
        while (i < n) {
            val ch = rtf[i]
            when (ch) {
                '{' -> {
                    groupSkip.addLast(skipping)
                    i++
                }
                '}' -> {
                    skipping = if (groupSkip.isNotEmpty()) groupSkip.removeLast() else false
                    i++
                }
                '\\' -> {
                    if (i + 1 >= n) break
                    val next = rtf[i + 1]
                    when {
                        next == '\\' || next == '{' || next == '}' -> {
                            if (!skipping) out.append(next)
                            i += 2
                        }
                        next == '\'' && i + 3 < n -> {
                            val hex = rtf.substring(i + 2, i + 4)
                            val b = hex.toIntOrNull(16)
                            if (!skipping && b != null) {
                                out.append(String(byteArrayOf(b.toByte()), Charset.forName("windows-1252")))
                            }
                            i += 4
                        }
                        next == '*' -> {
                            skipping = true
                            i += 2
                        }
                        next == '\n' || next == '\r' -> {
                            if (!skipping) out.append('\n')
                            i += 2
                        }
                        next.isLetter() -> {
                            var j = i + 1
                            while (j < n && rtf[j].isLetter()) j++
                            val word = rtf.substring(i + 1, j)
                            var k = j
                            if (k < n && rtf[k] == '-') k++
                            while (k < n && rtf[k].isDigit()) k++
                            val numStr = rtf.substring(j, k)
                            if (k < n && rtf[k] == ' ') k++
                            if (word in skipDestinations) {
                                skipping = true
                            } else if (!skipping) {
                                when (word) {
                                    "par", "line" -> out.append('\n')
                                    "tab" -> out.append('\t')
                                    "u" -> {
                                        val code = numStr.toIntOrNull()
                                        if (code != null) {
                                            val cp = if (code < 0) code + 65536 else code
                                            out.append(cp.toChar())
                                            if (k < n && rtf[k] == '?') k++
                                        }
                                    }
                                }
                            }
                            i = k
                        }
                        else -> i += 2
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (!skipping) out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
