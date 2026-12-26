package ir.zamansaz.pro.office

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Lightweight, zero-bloat native OOXML (.docx, .xlsx, .pptx), CSV, Text, and PDF engine.
 * Works 100% offline on Android without heavy Apache POI dependencies.
 */
object OfficeDocumentEngine {

    // ═══════════════════════════════════════════════════════════════════════
    // 1. WORD (.docx) READER & WRITER
    // ═══════════════════════════════════════════════════════════════════════

    fun readDocxText(input: InputStream): String {
        val entries = readZipEntries(input)
        val docXml = entries["word/document.xml"] ?: return ""
        val paragraphs = mutableListOf<String>()
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(docXml), "UTF-8")

        var currentPara = StringBuilder()
        var inParagraph = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name)
                    when (tag) {
                        "p" -> {
                            inParagraph = true
                            currentPara = StringBuilder()
                        }
                        "t" -> {
                            if (inParagraph) {
                                currentPara.append(parser.nextText())
                            }
                        }
                        "tab" -> if (inParagraph) currentPara.append("\t")
                        "br" -> if (inParagraph) currentPara.append("\n")
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "p" && inParagraph) {
                        paragraphs.add(currentPara.toString())
                        inParagraph = false
                    }
                }
            }
            event = parser.next()
        }
        return paragraphs.joinToString("\n")
    }

    fun writeDocxText(output: OutputStream, title: String, plainText: String) {
        val bodyXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>""")
            val lines = if (plainText.isEmpty()) listOf("") else plainText.lines()
            for (line in lines) {
                val escaped = xmlEscape(line)
                append("""<w:p><w:r><w:t xml:space="preserve">$escaped</w:t></w:r></w:p>""")
            }
            append("""<w:sectPr/></w:body></w:document>""")
        }
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""
        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        ZipOutputStream(output).use { zos ->
            putZipString(zos, "[Content_Types].xml", contentTypes)
            putZipString(zos, "_rels/.rels", rels)
            putZipString(zos, "word/document.xml", bodyXml)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 2. EXCEL (.xlsx) & CSV READER & WRITER + FORMULA EVALUATOR
    // ═══════════════════════════════════════════════════════════════════════

    fun readXlsxWorkbook(input: InputStream): List<XlsxSheet> {
        val entries = readZipEntries(input)
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetNames = entries["xl/workbook.xml"]?.let { parseWorkbookSheetNames(it) } ?: emptyList()

        val sheetKeys = entries.keys
            .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        if (sheetKeys.isEmpty()) {
            return listOf(XlsxSheet("Sheet1", listOf(listOf("", "", ""))))
        }

        return sheetKeys.mapIndexed { idx, key ->
            val name = sheetNames.getOrNull(idx)?.ifBlank { "Sheet${idx + 1}" } ?: "Sheet${idx + 1}"
            val rows = parseWorksheetXml(entries[key]!!, sharedStrings)
            XlsxSheet(name = name, rows = if (rows.isEmpty()) listOf(listOf("", "", "")) else rows)
        }
    }

    fun writeXlsxWorkbook(output: OutputStream, sheets: List<XlsxSheet>) {
        val safeSheets = if (sheets.isEmpty()) listOf(XlsxSheet("Sheet1", listOf(listOf("")))) else sheets

        val contentTypes = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            safeSheets.indices.forEach { i ->
                append("""<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("""</Types>""")
        }

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val wbXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
            safeSheets.forEachIndexed { i, sh ->
                append("""<sheet name="${xmlEscape(sh.name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""")
            }
            append("""</sheets></workbook>""")
        }

        val wbRels = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            safeSheets.indices.forEach { i ->
                append("""<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>""")
            }
            append("""</Relationships>""")
        }

        ZipOutputStream(output).use { zos ->
            putZipString(zos, "[Content_Types].xml", contentTypes)
            putZipString(zos, "_rels/.rels", rootRels)
            putZipString(zos, "xl/workbook.xml", wbXml)
            putZipString(zos, "xl/_rels/workbook.xml.rels", wbRels)
            safeSheets.forEachIndexed { idx, sh ->
                val sheetXml = buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                    append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                    sh.rows.forEachIndexed { rIdx, row ->
                        append("""<row r="${rIdx + 1}">""")
                        row.forEachIndexed { cIdx, cellVal ->
                            val ref = "${colIndexToLetter(cIdx)}${rIdx + 1}"
                            val num = cellVal.trim().toDoubleOrNull()
                            if (num != null && !cellVal.trim().startsWith("0")) {
                                append("""<c r="$ref"><v>${cellVal.trim()}</v></c>""")
                            } else {
                                append("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(cellVal)}</t></is></c>""")
                            }
                        }
                        append("""</row>""")
                    }
                    append("""</sheetData></worksheet>""")
                }
                putZipString(zos, "xl/worksheets/sheet${idx + 1}.xml", sheetXml)
            }
        }
    }

    fun readCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        for (line in text.lines()) {
            if (line.isBlank() && rows.isNotEmpty()) continue
            val cols = mutableListOf<String>()
            val cur = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '"' -> {
                        if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                            cur.append('"')
                            i++
                        } else {
                            inQuotes = !inQuotes
                        }
                    }
                    ch == ',' && !inQuotes -> {
                        cols.add(cur.toString())
                        cur.clear()
                    }
                    else -> cur.append(ch)
                }
                i++
            }
            cols.add(cur.toString())
            rows.add(cols)
        }
        return if (rows.isEmpty()) listOf(listOf("", "", "")) else rows
    }

    fun writeCsv(rows: List<List<String>>): String {
        return rows.joinToString("\n") { row ->
            row.joinToString(",") { cell ->
                if (cell.contains(',') || cell.contains('"') || cell.contains('\n')) {
                    val escaped = cell.replace("\"", "\"\"")
                    "\"$escaped\""
                } else cell
            }
        }
    }

    fun evaluateCellDisplay(raw: String, rows: List<List<String>>): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("=")) return raw
        val expr = trimmed.drop(1).trim().uppercase()
        val match = Regex("""^(SUM|AVG|AVERAGE|MIN|MAX)\(([A-Z]+)(\d+):([A-Z]+)(\d+)\)$""").matchEntire(expr)
            ?: return raw
        val fn = match.groupValues[1]
        val c1 = letterToColIndex(match.groupValues[2])
        val r1 = (match.groupValues[3].toIntOrNull() ?: 1) - 1
        val c2 = letterToColIndex(match.groupValues[4])
        val r2 = (match.groupValues[5].toIntOrNull() ?: 1) - 1

        val nums = mutableListOf<Double>()
        for (r in minOf(r1, r2)..maxOf(r1, r2)) {
            val row = rows.getOrNull(r) ?: continue
            for (c in minOf(c1, c2)..maxOf(c1, c2)) {
                val v = row.getOrNull(c)?.trim()?.toDoubleOrNull()
                if (v != null) nums.add(v)
            }
        }
        if (nums.isEmpty()) return "0"
        val res = when (fn) {
            "SUM" -> nums.sum()
            "AVG", "AVERAGE" -> nums.average()
            "MIN" -> nums.min()
            "MAX" -> nums.max()
            else -> 0.0
        }
        return if (res % 1.0 == 0.0) res.toLong().toString() else String.format("%.2f", res)
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 3. POWERPOINT (.pptx) READER
    // ═══════════════════════════════════════════════════════════════════════

    fun readPptxSlides(input: InputStream): List<PptxSlide> {
        val entries = readZipEntries(input)
        val slideKeys = entries.keys
            .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        return slideKeys.mapIndexed { idx, key ->
            val texts = extractPptxSlideTexts(entries[key]!!)
            val title = texts.firstOrNull().orEmpty().ifBlank { "اسلاید ${idx + 1}" }
            val body = if (texts.size > 1) texts.drop(1) else emptyList()
            PptxSlide(index = idx + 1, title = title, bodyLines = body)
        }
    }

    private fun extractPptxSlideTexts(xmlBytes: ByteArray): List<String> {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        val lines = mutableListOf<String>()
        var para = StringBuilder()
        var inP = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "p" -> {
                            inP = true
                            para = StringBuilder()
                        }
                        "t" -> if (inP) para.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "p" && inP) {
                        val s = para.toString().trim()
                        if (s.isNotEmpty()) lines.add(s)
                        inP = false
                    }
                }
            }
            event = parser.next()
        }
        return lines
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 4. NATIVE ANDROID PDF EXPORTER (Text/Document -> Multi-Page A4 PDF)
    // ═══════════════════════════════════════════════════════════════════════

    fun exportTextToPdf(output: OutputStream, title: String, content: String) {
        val pdf = PdfDocument()
        val pageWidth = 595 // A4 @ 72dpi
        val pageHeight = 842
        val margin = 44f
        val maxTextWidth = pageWidth - margin * 2

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 12f
        }

        val wrappedLines = mutableListOf<String>()
        for (rawLine in content.lines()) {
            if (rawLine.isEmpty()) {
                wrappedLines.add("")
                continue
            }
            var start = 0
            while (start < rawLine.length) {
                val count = bodyPaint.breakText(rawLine, start, rawLine.length, true, maxTextWidth, null)
                val step = count.coerceAtLeast(1)
                wrappedLines.add(rawLine.substring(start, (start + step).coerceAtMost(rawLine.length)))
                start += step
            }
        }

        var pageNum = 1
        var lineIdx = 0
        while (lineIdx < wrappedLines.size || pageNum == 1) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
            val page = pdf.startPage(pageInfo)
            val canvas: Canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            var y = margin + 16f
            if (pageNum == 1 && title.isNotBlank()) {
                canvas.drawText(title.take(64), margin, y, titlePaint)
                y += 28f
            }

            while (lineIdx < wrappedLines.size && y < pageHeight - margin) {
                canvas.drawText(wrappedLines[lineIdx], margin, y, bodyPaint)
                y += 18f
                lineIdx++
            }
            pdf.finishPage(page)
            pageNum++
            if (lineIdx >= wrappedLines.size) break
        }

        pdf.writeTo(output)
        pdf.close()
    }

    // ═══════════════════════════════════════════════════════════════════════
    // INTERNAL XML / ZIP HELPERS
    // ═══════════════════════════════════════════════════════════════════════

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        val list = mutableListOf<String>()
        var cur = StringBuilder()
        var inSi = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "si" -> { inSi = true; cur = StringBuilder() }
                        "t" -> if (inSi) cur.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "si" && inSi) {
                        list.add(cur.toString())
                        inSi = false
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseWorkbookSheetNames(xmlBytes: ByteArray): List<String> {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        val names = mutableListOf<String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && localName(parser.name) == "sheet") {
                val n = parser.getAttributeValue(null, "name")
                if (!n.isNullOrBlank()) names.add(n)
            }
            event = parser.next()
        }
        return names
    }

    private fun parseWorksheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        val rowsMap = mutableListOf<MutableMap<Int, String>>()
        var currentRow: MutableMap<Int, String>? = null
        var currentColIdx = 0
        var cellType = ""
        var maxCol = 0

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "row" -> {
                            currentRow = mutableMapOf()
                            currentColIdx = 0
                        }
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r").orEmpty()
                            val letters = ref.takeWhile { it.isLetter() }
                            currentColIdx = if (letters.isNotEmpty()) letterToColIndex(letters) else currentColIdx
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            if (currentColIdx > maxCol) maxCol = currentColIdx
                        }
                        "v" -> {
                            val rawVal = parser.nextText()
                            val resolved = if (cellType == "s") {
                                sharedStrings.getOrNull(rawVal.toIntOrNull() ?: -1) ?: rawVal
                            } else rawVal
                            currentRow?.put(currentColIdx, resolved)
                        }
                        "t" -> {
                            if (cellType == "inlineStr") {
                                currentRow?.put(currentColIdx, parser.nextText())
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "c" -> currentColIdx++
                        "row" -> {
                            currentRow?.let { rowsMap.add(it) }
                            currentRow = null
                        }
                    }
                }
            }
            event = parser.next()
        }

        val colCount = (maxCol + 1).coerceAtLeast(3)
        return rowsMap.map { row ->
            (0 until colCount).map { c -> row[c] ?: "" }
        }
    }

    private fun readZipEntries(input: InputStream): Map<String, ByteArray> {
        val map = mutableMapOf<String, ByteArray>()
        ZipInputStream(input).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    map[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun putZipString(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(StandardCharsets.UTF_8))
        zos.closeEntry()
    }

    private fun localName(raw: String?): String = raw?.substringAfterLast(':') ?: ""

    private fun extractTrailingNumber(path: String): Int {
        val m = Regex("""(\d+)\.xml$""").find(path)
        return m?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 999
    }

    fun colIndexToLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A'.code + (n % 26)).toChar())
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    fun letterToColIndex(letters: String): Int {
        var idx = 0
        for (ch in letters.uppercase()) {
            idx = idx * 26 + (ch.code - 'A'.code + 1)
        }
        return (idx - 1).coerceAtLeast(0)
    }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
