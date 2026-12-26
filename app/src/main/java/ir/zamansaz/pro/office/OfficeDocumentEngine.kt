package ir.zamansaz.pro.office

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.text.DecimalFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.roundToLong

object OfficeDocumentEngine {

    // ═══════════════════════════════════════════════════════════════════════
    // 1. WORD (.docx) — Structured Reader (Headings, Bold, Lists, Tables) & Rich OOXML Writer
    // ═══════════════════════════════════════════════════════════════════════

    fun readDocxText(input: InputStream): String {
        val entries = readZipEntries(input)
        val docXml = entries["word/document.xml"] ?: return ""
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(docXml), "UTF-8")

        val outLines = mutableListOf<String>()
        val paraBuf = StringBuilder()
        var inTable = false
        val tableRows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cellBuf = StringBuilder()
        var inCell = false
        var pStyle = ""
        var runBold = false
        var runItalic = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "tbl" -> {
                            inTable = true
                            tableRows.clear()
                        }
                        "tr" -> if (inTable) currentRow.clear()
                        "tc" -> if (inTable) {
                            inCell = true
                            cellBuf.clear()
                        }
                        "p" -> {
                            pStyle = ""
                            if (!inCell) paraBuf.clear()
                        }
                        "pStyle" -> {
                            for (i in 0 until parser.attributeCount) {
                                if (localName(parser.getAttributeName(i)) == "val") {
                                    pStyle = parser.getAttributeValue(i).orEmpty()
                                }
                            }
                        }
                        "r" -> {
                            runBold = false
                            runItalic = false
                        }
                        "b" -> runBold = true
                        "i" -> runItalic = true
                        "t" -> {
                            val txt = parser.nextText()
                            if (inCell) {
                                cellBuf.append(txt)
                            } else {
                                val styled = when {
                                    runBold && txt.isNotBlank() && !pStyle.contains("Heading", true) -> "**$txt**"
                                    runItalic && txt.isNotBlank() -> "*$txt*"
                                    else -> txt
                                }
                                paraBuf.append(styled)
                            }
                        }
                        "tab" -> if (inCell) cellBuf.append(" ") else paraBuf.append("\t")
                        "br" -> if (inCell) cellBuf.append(" ") else paraBuf.append("\n")
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "p" -> {
                            if (inCell) {
                                if (cellBuf.isNotEmpty() && !cellBuf.endsWith(" ")) cellBuf.append(" ")
                            } else {
                                val rawLine = paraBuf.toString().trimEnd()
                                val prefix = when {
                                    pStyle.equals("Heading1", true) || pStyle.equals("Title", true) -> "# "
                                    pStyle.equals("Heading2", true) || pStyle.equals("Subtitle", true) -> "## "
                                    pStyle.contains("List", true) -> "- "
                                    else -> ""
                                }
                                outLines.add(prefix + rawLine)
                            }
                        }
                        "tc" -> if (inTable) {
                            currentRow.add(cellBuf.toString().trim().replace("|", "/"))
                            inCell = false
                        }
                        "tr" -> if (inTable && currentRow.isNotEmpty()) {
                            tableRows.add(currentRow.toList())
                        }
                        "tbl" -> {
                            if (tableRows.isNotEmpty()) {
                                tableRows.forEachIndexed { idx, row ->
                                    outLines.add("| " + row.joinToString(" | ") + " |")
                                    if (idx == 0) {
                                        outLines.add("| " + row.joinToString(" | ") { "---" } + " |")
                                    }
                                }
                                outLines.add("")
                            }
                            inTable = false
                        }
                    }
                }
            }
            event = parser.next()
        }
        return outLines.joinToString("\n").trimEnd()
    }

    fun writeDocxText(text: String, output: OutputStream, isRtl: Boolean = true) {
        val bodyXml = StringBuilder()
        val lines = text.replace("\r\n", "\n").split("\n")
        val bidiTag = if (isRtl) "<w:bidi/><w:jc w:val=\"right\"/>" else ""

        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            if (line.trim().startsWith("|") && line.trim().endsWith("|")) {
                val tblRows = mutableListOf<List<String>>()
                while (idx < lines.size && lines[idx].trim().startsWith("|") && lines[idx].trim().endsWith("|")) {
                    val cells = lines[idx].trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
                    val isSeparator = cells.all { it.isNotEmpty() && it.all { ch -> ch == '-' || ch == ':' } }
                    if (!isSeparator) tblRows.add(cells)
                    idx++
                }
                if (tblRows.isNotEmpty()) {
                    bodyXml.append("<w:tbl><w:tblPr><w:tblBorders>")
                    bodyXml.append("<w:top w:val=\"single\" w:sz=\"6\" w:color=\"999999\"/>")
                    bodyXml.append("<w:bottom w:val=\"single\" w:sz=\"6\" w:color=\"999999\"/>")
                    bodyXml.append("<w:left w:val=\"single\" w:sz=\"6\" w:color=\"999999\"/>")
                    bodyXml.append("<w:right w:val=\"single\" w:sz=\"6\" w:color=\"999999\"/>")
                    bodyXml.append("<w:insideH w:val=\"single\" w:sz=\"4\" w:color=\"CCCCCC\"/>")
                    bodyXml.append("<w:insideV w:val=\"single\" w:sz=\"4\" w:color=\"CCCCCC\"/>")
                    bodyXml.append("</w:tblBorders></w:tblPr>")
                    tblRows.forEachIndexed { rIdx, row ->
                        bodyXml.append("<w:tr>")
                        row.forEach { cell ->
                            val shade = if (rIdx == 0) "<w:shd w:val=\"clear\" w:fill=\"E2F3F0\"/>" else ""
                            val boldTag = if (rIdx == 0) "<w:b/>" else ""
                            bodyXml.append("<w:tc><w:tcPr>$shade</w:tcPr><w:p><w:pPr>$bidiTag</w:pPr><w:r><w:rPr>$boldTag</w:rPr><w:t xml:space=\"preserve\">${xmlEscape(cell)}</w:t></w:r></w:p></w:tc>")
                        }
                        bodyXml.append("</w:tr>")
                    }
                    bodyXml.append("</w:tbl>")
                }
                continue
            }

            when {
                line.startsWith("# ") -> {
                    val clean = xmlEscape(line.removePrefix("# "))
                    bodyXml.append("<w:p><w:pPr>$bidiTag</w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"34\"/><w:szCs w:val=\"34\"/></w:rPr><w:t xml:space=\"preserve\">$clean</w:t></w:r></w:p>")
                }
                line.startsWith("## ") -> {
                    val clean = xmlEscape(line.removePrefix("## "))
                    bodyXml.append("<w:p><w:pPr>$bidiTag</w:pPr><w:r><w:rPr><w:b/><w:sz w:val=\"28\"/><w:szCs w:val=\"28\"/></w:rPr><w:t xml:space=\"preserve\">$clean</w:t></w:r></w:p>")
                }
                line.startsWith("- ") || line.startsWith("• ") -> {
                    val clean = line.removePrefix("- ").removePrefix("• ")
                    bodyXml.append("<w:p><w:pPr>$bidiTag</w:pPr>${buildInlineRunsXml("• $clean")}</w:p>")
                }
                else -> {
                    bodyXml.append("<w:p><w:pPr>$bidiTag</w:pPr>${buildInlineRunsXml(line)}</w:p>")
                }
            }
            idx++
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

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $bodyXml
    <w:sectPr/>
  </w:body>
</w:document>"""

        ZipOutputStream(output).use { zos ->
            putZipString(zos, "[Content_Types].xml", contentTypes)
            putZipString(zos, "_rels/.rels", rels)
            putZipString(zos, "word/document.xml", documentXml)
        }
    }

    private fun buildInlineRunsXml(line: String): String {
        if (line.isEmpty()) return "<w:r><w:t></w:t></w:r>"
        val regex = Regex("""(\*\*[^*]+\*\*|\*[^*]+\*)""")
        val sb = StringBuilder()
        var last = 0
        for (m in regex.findAll(line)) {
            if (m.range.first > last) {
                val plain = xmlEscape(line.substring(last, m.range.first))
                sb.append("<w:r><w:t xml:space=\"preserve\">$plain</w:t></w:r>")
            }
            val token = m.value
            if (token.startsWith("**") && token.endsWith("**")) {
                val inner = xmlEscape(token.substring(2, token.length - 2))
                sb.append("<w:r><w:rPr><w:b/></w:rPr><w:t xml:space=\"preserve\">$inner</w:t></w:r>")
            } else {
                val inner = xmlEscape(token.substring(1, token.length - 1))
                sb.append("<w:r><w:rPr><w:i/></w:rPr><w:t xml:space=\"preserve\">$inner</w:t></w:r>")
            }
            last = m.range.last + 1
        }
        if (last < line.length) {
            sb.append("<w:r><w:t xml:space=\"preserve\">${xmlEscape(line.substring(last))}</w:t></w:r>")
        }
        return sb.toString()
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 2. EXCEL (.xlsx) & CSV — Reader, Writer & Full Recursive Formula Engine
    // ═══════════════════════════════════════════════════════════════════════

    fun readXlsxWorkbook(input: InputStream): List<OfficeSheet> {
        val entries = readZipEntries(input)
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetNames = entries["xl/workbook.xml"]?.let { parseWorkbookSheetNames(it) } ?: emptyList()

        val worksheetKeys = entries.keys
            .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        if (worksheetKeys.isEmpty()) {
            return listOf(OfficeSheet("شیت ۱", List(12) { List(6) { "" } }))
        }

        return worksheetKeys.mapIndexed { idx, key ->
            val name = sheetNames.getOrNull(idx) ?: "Sheet ${idx + 1}"
            val rows = parseWorksheetXml(entries[key]!!, sharedStrings)
            OfficeSheet(name = name, rows = rows)
        }
    }

    fun writeXlsxWorkbook(sheets: List<OfficeSheet>, output: OutputStream) {
        val safeSheets = sheets.ifEmpty { listOf(OfficeSheet("Sheet1", listOf(listOf("")))) }

        val overrideBuilder = StringBuilder()
        val wbSheetsBuilder = StringBuilder()
        val wbRelsBuilder = StringBuilder()

        safeSheets.forEachIndexed { idx, sheet ->
            val num = idx + 1
            overrideBuilder.append("  <Override PartName=\"/xl/worksheets/sheet$num.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>\n")
            val escapedName = xmlEscape(sheet.name.take(31).ifBlank { "Sheet$num" })
            wbSheetsBuilder.append("    <sheet name=\"$escapedName\" sheetId=\"$num\" r:id=\"rId$num\"/>\n")
            wbRelsBuilder.append("  <Relationship Id=\"rId$num\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet$num.xml\"/>\n")
        }

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
$overrideBuilder</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
$wbSheetsBuilder  </sheets>
</workbook>"""

        val wbRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$wbRelsBuilder</Relationships>"""

        ZipOutputStream(output).use { zos ->
            putZipString(zos, "[Content_Types].xml", contentTypes)
            putZipString(zos, "_rels/.rels", rootRels)
            putZipString(zos, "xl/workbook.xml", workbookXml)
            putZipString(zos, "xl/_rels/workbook.xml.rels", wbRelsXml)

            safeSheets.forEachIndexed { idx, sheet ->
                val num = idx + 1
                val sb = StringBuilder()
                sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n")
                sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>\n")
                sheet.rows.forEachIndexed { rIdx, row ->
                    val rNum = rIdx + 1
                    sb.append("<row r=\"$rNum\">")
                    row.forEachIndexed { cIdx, rawVal ->
                        if (rawVal.isNotEmpty()) {
                            val cellRef = "${colIndexToLetter(cIdx)}$rNum"
                            val trimmed = rawVal.trim()
                            val asNum = trimmed.toDoubleOrNull()
                            when {
                                trimmed.startsWith("=") -> {
                                    val formula = xmlEscape(trimmed.drop(1))
                                    sb.append("<c r=\"$cellRef\"><f>$formula</f></c>")
                                }
                                asNum != null -> {
                                    sb.append("<c r=\"$cellRef\"><v>$trimmed</v></c>")
                                }
                                else -> {
                                    sb.append("<c r=\"$cellRef\" t=\"inlineStr\"><is><t>${xmlEscape(rawVal)}</t></is></c>")
                                }
                            }
                        }
                    }
                    sb.append("</row>\n")
                }
                sb.append("</sheetData></worksheet>")
                putZipString(zos, "xl/worksheets/sheet$num.xml", sb.toString())
            }
        }
    }

    fun readCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        text.replace("\r\n", "\n").split("\n").forEach { line ->
            if (line.isEmpty() && rows.isNotEmpty()) return@forEach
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

    fun evaluateCellDisplay(
        raw: String,
        rows: List<List<String>>,
        format: CellNumberFormat = CellNumberFormat.GENERAL,
        depth: Int = 0
    ): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("=")) {
            return formatIfNumber(trimmed, format)
        }
        if (depth > 8) return "#LOOP"
        val expr = trimmed.drop(1).trim()
        return runCatching {
            if (expr.uppercase().startsWith("IF(") && expr.endsWith(")")) {
                val inner = expr.substring(3, expr.length - 1)
                val args = splitTopLevelArgs(inner)
                if (args.size >= 3) {
                    val condRes = evaluateCondition(args[0], rows, depth + 1)
                    val chosen = if (condRes) args[1].trim() else args[2].trim()
                    return if (chosen.startsWith("\"") && chosen.endsWith("\"")) {
                        chosen.substring(1, chosen.length - 1)
                    } else {
                        evaluateCellDisplay("=$chosen", rows, format, depth + 1)
                    }
                }
            }
            val value = evalNumericExpr(expr, rows, depth + 1)
            formatNumberValue(value, format)
        }.getOrDefault(raw)
    }

    private fun formatIfNumber(raw: String, format: CellNumberFormat): String {
        if (format == CellNumberFormat.GENERAL) return raw
        val n = raw.replace(",", "").toDoubleOrNull() ?: return raw
        return formatNumberValue(n, format)
    }

    private fun formatNumberValue(value: Double, format: CellNumberFormat): String {
        val cleanNum = if (value % 1.0 == 0.0) {
            value.roundToLong().toString()
        } else {
            String.format("%.2f", value).trimEnd('0').trimEnd('.')
        }
        return when (format) {
            CellNumberFormat.GENERAL -> cleanNum
            CellNumberFormat.THOUSANDS -> DecimalFormat("#,###.##").format(value)
            CellNumberFormat.PERCENT -> DecimalFormat("#,##0.##").format(value) + "%"
            CellNumberFormat.TOMAN -> DecimalFormat("#,###").format(value.roundToLong()) + " ت"
        }
    }

    private fun evaluateCondition(cond: String, rows: List<List<String>>, depth: Int): Boolean {
        val ops = listOf(">=", "<=", "!=", "<>", "=", ">", "<")
        for (op in ops) {
            val idx = cond.indexOf(op)
            if (idx > 0) {
                val left = evalNumericExpr(cond.substring(0, idx), rows, depth)
                val right = evalNumericExpr(cond.substring(idx + op.length), rows, depth)
                return when (op) {
                    ">=" -> left >= right
                    "<=" -> left <= right
                    "!=", "<>" -> left != right
                    "=" -> left == right
                    ">" -> left > right
                    "<" -> left < right
                    else -> false
                }
            }
        }
        return evalNumericExpr(cond, rows, depth) != 0.0
    }

    private fun evalNumericExpr(exprInput: String, rows: List<List<String>>, depth: Int): Double {
        var expr = exprInput.trim()
        val fnRegex = Regex("""(SUM|AVERAGE|AVG|MIN|MAX|COUNT|COUNTA|ROUND|ABS)\(([^()]*)\)""", RegexOption.IGNORE_CASE)
        while (fnRegex.containsMatchIn(expr)) {
            expr = fnRegex.replace(expr) { m ->
                val fn = m.groupValues[1].uppercase()
                val argStr = m.groupValues[2]
                val res = evalFunction(fn, argStr, rows, depth)
                res.toString()
            }
        }
        val cellRegex = Regex("""\b([A-Za-z]+)(\d+)\b""")
        expr = cellRegex.replace(expr) { m ->
            val c = letterToColIndex(m.groupValues[1])
            val r = (m.groupValues[2].toIntOrNull() ?: 1) - 1
            val rawCell = rows.getOrNull(r)?.getOrNull(c).orEmpty()
            val v = if (rawCell.trim().startsWith("=")) {
                evaluateCellDisplay(rawCell, rows, CellNumberFormat.GENERAL, depth + 1).replace(",", "").toDoubleOrNull() ?: 0.0
            } else {
                rawCell.replace(",", "").toDoubleOrNull() ?: 0.0
            }
            v.toString()
        }
        return parseArithmetic(expr)
    }

    private fun evalFunction(fn: String, argStr: String, rows: List<List<String>>, depth: Int): Double {
        val args = splitTopLevelArgs(argStr)
        if (fn == "ROUND" && args.size >= 2) {
            val v = evalNumericExpr(args[0], rows, depth)
            val digits = evalNumericExpr(args[1], rows, depth).toInt().coerceIn(0, 6)
            var factor = 1.0
            repeat(digits) { factor *= 10.0 }
            return (v * factor).roundToLong() / factor
        }
        if (fn == "ABS" && args.isNotEmpty()) {
            return abs(evalNumericExpr(args[0], rows, depth))
        }
        val nums = mutableListOf<Double>()
        var nonEmptyCount = 0
        for (arg in args) {
            val a = arg.trim()
            val rangeMatch = Regex("""^([A-Za-z]+)(\d+):([A-Za-z]+)(\d+)$""").matchEntire(a)
            if (rangeMatch != null) {
                val c1 = letterToColIndex(rangeMatch.groupValues[1])
                val r1 = (rangeMatch.groupValues[2].toIntOrNull() ?: 1) - 1
                val c2 = letterToColIndex(rangeMatch.groupValues[3])
                val r2 = (rangeMatch.groupValues[4].toIntOrNull() ?: 1) - 1
                for (r in minOf(r1, r2)..maxOf(r1, r2)) {
                    for (c in minOf(c1, c2)..maxOf(c1, c2)) {
                        val cell = rows.getOrNull(r)?.getOrNull(c).orEmpty().trim()
                        if (cell.isNotEmpty()) nonEmptyCount++
                        val resolved = if (cell.startsWith("=")) {
                            evaluateCellDisplay(cell, rows, CellNumberFormat.GENERAL, depth + 1)
                        } else cell
                        resolved.replace(",", "").toDoubleOrNull()?.let { nums.add(it) }
                    }
                }
            } else if (a.isNotEmpty()) {
                nonEmptyCount++
                runCatching { evalNumericExpr(a, rows, depth) }.getOrNull()?.let { nums.add(it) }
            }
        }
        return when (fn) {
            "SUM" -> nums.sum()
            "AVG", "AVERAGE" -> if (nums.isEmpty()) 0.0 else nums.sum() / nums.size
            "MIN" -> nums.minOrNull() ?: 0.0
            "MAX" -> nums.maxOrNull() ?: 0.0
            "COUNT" -> nums.size.toDouble()
            "COUNTA" -> nonEmptyCount.toDouble()
            else -> 0.0
        }
    }

    private fun splitTopLevelArgs(input: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var paren = 0
        var inQuotes = false
        for (ch in input) {
            when {
                ch == '"' -> { inQuotes = !inQuotes; cur.append(ch) }
                !inQuotes && ch == '(' -> { paren++; cur.append(ch) }
                !inQuotes && ch == ')' -> { paren--; cur.append(ch) }
                !inQuotes && ch == ',' && paren == 0 -> { out.add(cur.toString()); cur.clear() }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    private class ArithParser(private val s: String) {
        private var pos = 0
        private fun peek(): Char = if (pos < s.length) s[pos] else '\u0000'

        fun parseExpr(): Double {
            var x = parseTerm()
            while (true) {
                x = when (peek()) {
                    '+' -> { pos++; x + parseTerm() }
                    '-' -> { pos++; x - parseTerm() }
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                x = when (peek()) {
                    '*' -> { pos++; x * parseFactor() }
                    '/' -> {
                        pos++
                        val d = parseFactor()
                        if (d == 0.0) 0.0 else x / d
                    }
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (peek() == '+') { pos++; return parseFactor() }
            if (peek() == '-') { pos++; return -parseFactor() }
            if (peek() == '(') {
                pos++
                val v = parseExpr()
                if (peek() == ')') pos++
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            return s.substring(start, pos).toDoubleOrNull() ?: 0.0
        }
    }

    private fun parseArithmetic(expr: String): Double = ArithParser(expr.replace(" ", "")).parseExpr()

    // ═══════════════════════════════════════════════════════════════════════
    // 3. POWERPOINT (.pptx) — Reader & Full Standard OOXML Writer
    // ═══════════════════════════════════════════════════════════════════════

    fun readPptxSlides(input: InputStream): List<OfficeSlide> {
        val entries = readZipEntries(input)
        val slideKeys = entries.keys
            .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        return slideKeys.mapIndexed { idx, key ->
            val texts = extractPptxSlideTexts(entries[key]!!)
            val title = texts.firstOrNull().orEmpty().ifBlank { "اسلاید ${idx + 1}" }
            val body = if (texts.size > 1) texts.drop(1) else emptyList()
            OfficeSlide(index = idx + 1, title = title, bodyLines = body)
        }
    }

    fun writePptxSlides(slides: List<OfficeSlide>, output: OutputStream) {
        val safeSlides = slides.ifEmpty { listOf(OfficeSlide(1, "ارائه جدید زوروان", listOf("نکته اول"))) }
        val ctOverrides = StringBuilder()
        val presSlideIds = StringBuilder()
        val presRels = StringBuilder()

        safeSlides.forEachIndexed { idx, _ ->
            val n = idx + 1
            ctOverrides.append("  <Override PartName=\"/ppt/slides/slide$n.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>\n")
            presSlideIds.append("    <p:sldId id=\"${256 + idx}\" r:id=\"rId$n\"/>\n")
            presRels.append("  <Relationship Id=\"rId$n\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"slides/slide$n.xml\"/>\n")
        }

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
$ctOverrides</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

        val presXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:sldIdLst>
$presSlideIds  </p:sldIdLst>
  <p:sldSz cx="12192000" cy="6858000"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>"""

        val presRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$presRels</Relationships>"""

        ZipOutputStream(output).use { zos ->
            putZipString(zos, "[Content_Types].xml", contentTypes)
            putZipString(zos, "_rels/.rels", rootRels)
            putZipString(zos, "ppt/presentation.xml", presXml)
            putZipString(zos, "ppt/_rels/presentation.xml.rels", presRelsXml)

            safeSlides.forEachIndexed { idx, slide ->
                val n = idx + 1
                val bodyParas = slide.bodyLines.joinToString("") { line ->
                    "<a:p><a:pPr algn=\"r\" rtl=\"1\"/><a:r><a:rPr lang=\"fa-IR\" sz=\"2000\"/><a:t>• ${xmlEscape(line)}</a:t></a:r></a:p>"
                }.ifEmpty { "<a:p><a:endParaRPr lang=\"fa-IR\"/></a:p>" }

                val slideXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="600000" y="450000"/><a:ext cx="10992000" cy="1100000"/></a:xfrm></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:pPr algn="r" rtl="1"/><a:r><a:rPr lang="fa-IR" sz="3400" b="1"/><a:t>${xmlEscape(slide.title)}</a:t></a:r></a:p></p:txBody>
      </p:sp>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="3" name="Body"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="600000" y="1750000"/><a:ext cx="10992000" cy="4500000"/></a:xfrm></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/>$bodyParas</p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
</p:sld>"""
                putZipString(zos, "ppt/slides/slide$n.xml", slideXml)
            }
        }
    }

    private fun extractPptxSlideTexts(xmlBytes: ByteArray): List<String> {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        val lines = mutableListOf<String>()
        val para = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "p" -> para.clear()
                        "t" -> para.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "p") {
                        val txt = para.toString().trim()
                        if (txt.isNotEmpty()) lines.add(txt)
                    }
                }
            }
            event = parser.next()
        }
        return lines
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 4. PERSIAN RTL PDF EXPORTERS (Word, Excel Table, PowerPoint 16:9) & PDF MERGE / SPLIT / ANNOTATE
    // ═══════════════════════════════════════════════════════════════════════

    fun exportTextToPdf(title: String, body: String, output: OutputStream) {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val marginX = 44
        val contentWidth = pageWidth - marginX * 2

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 35, 55)
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val h1Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 76, 92)
            textSize = 15.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val h2Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 60, 85)
            textSize = 13.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(32, 36, 42)
            textSize = 11.5f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
        }
        val linePaint = Paint().apply {
            color = Color.rgb(210, 220, 230)
            strokeWidth = 1f
        }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 46f

        fun drawHeaderAndDivider() {
            val tl = buildRtlLayout(title, titlePaint, contentWidth)
            canvas.save()
            canvas.translate(marginX.toFloat(), y)
            tl.draw(canvas)
            canvas.restore()
            y += tl.height + 8f
            canvas.drawLine(marginX.toFloat(), y, (pageWidth - marginX).toFloat(), y, linePaint)
            y += 14f
        }

        fun finishPageAndStartNext() {
            canvas.drawText("صفحه $pageNum • Zurvan Office", pageWidth / 2f, pageHeight - 24f, footerPaint)
            pdf.finishPage(page)
            pageNum++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
            canvas = page.canvas
            y = 46f
        }

        drawHeaderAndDivider()

        val rawLines = body.replace("\r\n", "\n").split("\n")
        for (line in rawLines) {
            val (paint, clean) = when {
                line.startsWith("# ") -> h1Paint to line.removePrefix("# ")
                line.startsWith("## ") -> h2Paint to line.removePrefix("## ")
                line.startsWith("- ") -> bodyPaint to ("• " + line.removePrefix("- "))
                else -> bodyPaint to line.replace("**", "").replace("*", "")
            }
            val layout = buildRtlLayout(clean.ifEmpty { " " }, paint, contentWidth)
            if (y + layout.height > pageHeight - 48f) {
                finishPageAndStartNext()
            }
            canvas.save()
            canvas.translate(marginX.toFloat(), y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + 5f
        }

        canvas.drawText("صفحه $pageNum • Zurvan Office", pageWidth / 2f, pageHeight - 24f, footerPaint)
        pdf.finishPage(page)
        pdf.writeTo(output)
        pdf.close()
    }

    fun exportSheetToPdf(title: String, sheet: OfficeSheet, format: CellNumberFormat, output: OutputStream) {
        val pdf = PdfDocument()
        val pageWidth = 842
        val pageHeight = 595
        val margin = 32f
        val maxCols = (sheet.rows.maxOfOrNull { it.size } ?: 1).coerceIn(1, 10)
        val colWidth = (pageWidth - margin * 2) / maxCols
        val rowHeight = 24f

        val headerBg = Paint().apply { color = Color.rgb(19, 78, 74) }
        val zebraBg = Paint().apply { color = Color.rgb(245, 249, 250) }
        val borderPaint = Paint().apply {
            color = Color.rgb(200, 210, 218)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val headerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 30, 38)
            textSize = 9.5f
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 35, 55)
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 42f
        canvas.drawText("$title — ${sheet.name}", margin, y, titlePaint)
        y += 18f

        sheet.rows.forEachIndexed { rIdx, row ->
            if (y + rowHeight > pageHeight - 36f) {
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = 36f
            }
            for (cIdx in 0 until maxCols) {
                val x = margin + cIdx * colWidth
                if (rIdx == 0) {
                    canvas.drawRect(x, y, x + colWidth, y + rowHeight, headerBg)
                } else if (rIdx % 2 == 0) {
                    canvas.drawRect(x, y, x + colWidth, y + rowHeight, zebraBg)
                }
                canvas.drawRect(x, y, x + colWidth, y + rowHeight, borderPaint)
                val raw = row.getOrNull(cIdx).orEmpty()
                val shown = evaluateCellDisplay(raw, sheet.rows, format).take(22)
                canvas.drawText(shown, x + 5f, y + 16f, if (rIdx == 0) headerText else cellText)
            }
            y += rowHeight
        }
        pdf.finishPage(page)
        pdf.writeTo(output)
        pdf.close()
    }

    fun exportSlidesToPdf(title: String, slides: List<OfficeSlide>, output: OutputStream) {
        val pdf = PdfDocument()
        val pageWidth = 842
        val pageHeight = 474
        val bgPaint = Paint().apply { color = Color.rgb(14, 23, 38) }
        val accentPaint = Paint().apply { color = Color.rgb(20, 184, 166) }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 230, 242)
            textSize = 15.5f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(140, 165, 190)
            textSize = 10f
        }

        slides.forEachIndexed { idx, slide ->
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, idx + 1).create())
            val c = page.canvas
            c.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), bgPaint)
            c.drawRect(0f, 0f, pageWidth.toFloat(), 10f, accentPaint)

            val tl = buildRtlLayout(slide.title, titlePaint, pageWidth - 100)
            c.save()
            c.translate(50f, 46f)
            tl.draw(c)
            c.restore()

            var y = 46f + tl.height + 26f
            slide.bodyLines.forEach { bullet ->
                val bl = buildRtlLayout("• $bullet", bodyPaint, pageWidth - 110)
                if (y + bl.height < pageHeight - 40f) {
                    c.save()
                    c.translate(55f, y)
                    bl.draw(c)
                    c.restore()
                    y += bl.height + 10f
                }
            }
            c.drawText("$title • اسلاید ${idx + 1} از ${slides.size}", 44f, pageHeight - 18f, footerPaint)
            pdf.finishPage(page)
        }
        pdf.writeTo(output)
        pdf.close()
    }

    fun mergePdfs(context: Context, inputUris: List<Uri>, output: OutputStream): Int {
        val outPdf = PdfDocument()
        var totalPages = 0
        for (uri in inputUris) {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: continue
            pfd.use { fd ->
                val renderer = PdfRenderer(fd)
                renderer.use { r ->
                    for (i in 0 until r.pageCount) {
                        val srcPage = r.openPage(i)
                        val w = srcPage.width
                        val h = srcPage.height
                        val bmp = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        srcPage.close()

                        totalPages++
                        val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(w, h, totalPages).create())
                        dstPage.canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)
                        outPdf.finishPage(dstPage)
                        bmp.recycle()
                    }
                }
            }
        }
        outPdf.writeTo(output)
        outPdf.close()
        return totalPages
    }

    fun exportPdfWithAnnotationsAndRange(
        context: Context,
        sourceUri: Uri,
        selectedZeroBasedPages: List<Int>?,
        strokes: List<PdfAnnotationStroke>,
        output: OutputStream
    ): Int {
        val pfd = context.contentResolver.openFileDescriptor(sourceUri, "r") ?: return 0
        val outPdf = PdfDocument()
        var written = 0
        pfd.use { fd ->
            val renderer = PdfRenderer(fd)
            renderer.use { r ->
                val pagesToExport = selectedZeroBasedPages
                    ?.filter { it in 0 until r.pageCount }
                    ?.distinct()
                    ?: (0 until r.pageCount).toList()

                for (pageIdx in pagesToExport) {
                    val srcPage = r.openPage(pageIdx)
                    val w = srcPage.width
                    val h = srcPage.height
                    val bmp = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    srcPage.close()

                    written++
                    val dstPage = outPdf.startPage(PdfDocument.PageInfo.Builder(w, h, written).create())
                    val canvas = dstPage.canvas
                    canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), null)

                    val pageStrokes = strokes.filter { it.pageIndex == pageIdx }
                    for (stroke in pageStrokes) {
                        if (stroke.points.size >= 2) {
                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = stroke.colorArgb
                                strokeWidth = stroke.strokeWidth
                                style = Paint.Style.STROKE
                                strokeCap = Paint.Cap.ROUND
                                strokeJoin = Paint.Join.ROUND
                            }
                            val path = Path()
                            stroke.points.forEachIndexed { idx, pt ->
                                val px = pt.nx * w
                                val py = pt.ny * h
                                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            canvas.drawPath(path, paint)
                        }
                    }

                    outPdf.finishPage(dstPage)
                    bmp.recycle()
                }
            }
        }
        outPdf.writeTo(output)
        outPdf.close()
        return written
    }

    fun parsePageRange(rangeSpec: String, totalPages: Int): List<Int> {
        val result = mutableListOf<Int>()
        rangeSpec.split(",", "،").forEach { part ->
            val p = part.trim()
            if (p.contains("-")) {
                val start = p.substringBefore("-").trim().toIntOrNull()
                val end = p.substringAfter("-").trim().toIntOrNull()
                if (start != null && end != null) {
                    for (n in minOf(start, end)..maxOf(start, end)) {
                        if (n in 1..totalPages) result.add(n - 1)
                    }
                }
            } else {
                val n = p.toIntOrNull()
                if (n != null && n in 1..totalPages) result.add(n - 1)
            }
        }
        return result.distinct()
    }

    private fun buildRtlLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(100))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .setLineSpacing(2f, 1.15f)
            .setIncludePad(false)
            .build()
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 5. XML & ZIP HELPERS
    // ═══════════════════════════════════════════════════════════════════════

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        val list = mutableListOf<String>()
        val cur = StringBuilder()
        var inSi = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "si" -> { inSi = true; cur.clear() }
                        "t" -> if (inSi) cur.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localName(parser.name) == "si") {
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
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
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
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        val grid = mutableMapOf<Int, MutableMap<Int, String>>()
        var maxRow = 0
        var maxCol = 0

        var currentRow = 0
        var currentCol = 0
        var cellType = ""
        var cellValue = ""
        var cellFormula = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "row" -> {
                            val rAttr = parser.getAttributeValue(null, "r")?.toIntOrNull()
                            currentRow = if (rAttr != null) rAttr - 1 else currentRow
                            currentCol = 0
                        }
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r")
                            if (!ref.isNullOrBlank()) {
                                val letters = ref.takeWhile { it.isLetter() }
                                val digits = ref.dropWhile { it.isLetter() }.toIntOrNull()
                                if (letters.isNotEmpty()) currentCol = letterToColIndex(letters)
                                if (digits != null) currentRow = (digits - 1).coerceAtLeast(0)
                            }
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            cellValue = ""
                            cellFormula = ""
                        }
                        "f" -> cellFormula = parser.nextText()
                        "v" -> cellValue = parser.nextText()
                        "t" -> if (cellType == "inlineStr") cellValue += parser.nextText()
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "c" -> {
                            val resolved = when {
                                cellFormula.isNotBlank() -> "=$cellFormula"
                                cellType == "s" -> cellValue.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                                else -> cellValue
                            }
                            if (resolved.isNotEmpty()) {
                                grid.getOrPut(currentRow) { mutableMapOf() }[currentCol] = resolved
                                if (currentRow > maxRow) maxRow = currentRow
                                if (currentCol > maxCol) maxCol = currentCol
                            }
                            currentCol++
                        }
                        "row" -> currentRow++
                    }
                }
            }
            event = parser.next()
        }

        val totalRows = (maxRow + 1).coerceAtLeast(10)
        val totalCols = (maxCol + 1).coerceAtLeast(5)
        return List(totalRows) { r ->
            List(totalCols) { c -> grid[r]?.get(c).orEmpty() }
        }
    }

    private fun readZipEntries(input: InputStream): Map<String, ByteArray> {
        val map = linkedMapOf<String, ByteArray>()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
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

    private fun localName(name: String): String = name.substringAfter(':')

    private fun extractTrailingNumber(path: String): Int {
        val digits = path.substringBeforeLast('.').takeLastWhile { it.isDigit() }
        return digits.toIntOrNull() ?: Int.MAX_VALUE
    }

    fun colIndexToLetter(colIndex: Int): String {
        var n = colIndex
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
