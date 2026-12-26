package ir.zamansaz.pro.office

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

class OfficeViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("zurvan_office_prefs", Context.MODE_PRIVATE)

    private val _recentDocs = MutableStateFlow(loadRecentDocs())
    val recentDocs: StateFlow<List<RecentOfficeDoc>> = _recentDocs.asStateFlow()

    private val _activeDoc = MutableStateFlow<ActiveOfficeDocument?>(null)
    val activeDoc: StateFlow<ActiveOfficeDocument?> = _activeDoc.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _toastMsg = MutableStateFlow<String?>(null)
    val toastMsg: StateFlow<String?> = _toastMsg.asStateFlow()

    private val _pdfStrokes = MutableStateFlow<List<PdfAnnotationStroke>>(emptyList())
    val pdfStrokes: StateFlow<List<PdfAnnotationStroke>> = _pdfStrokes.asStateFlow()

    fun clearToast() {
        _toastMsg.value = null
    }

    fun closeDocument() {
        _activeDoc.value = null
        _pdfStrokes.value = emptyList()
    }

    fun addPdfStroke(stroke: PdfAnnotationStroke) {
        _pdfStrokes.value = _pdfStrokes.value + stroke
    }

    fun undoPdfStroke(pageIndex: Int) {
        val list = _pdfStrokes.value
        val lastIdx = list.indexOfLast { it.pageIndex == pageIndex }
        if (lastIdx >= 0) {
            _pdfStrokes.value = list.filterIndexed { i, _ -> i != lastIdx }
        }
    }

    fun clearPdfStrokes(pageIndex: Int) {
        _pdfStrokes.value = _pdfStrokes.value.filterNot { it.pageIndex == pageIndex }
    }

    fun openUri(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                runCatching {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val name = resolveDisplayName(ctx, uri)
                val mime = ctx.contentResolver.getType(uri)
                val type = OfficeFileType.fromNameOrMime(name, mime)

                when (type) {
                    OfficeFileType.PDF -> {
                        _pdfStrokes.value = emptyList()
                        _activeDoc.value = ActiveOfficeDocument.PdfDoc(uri.toString(), name)
                    }
                    OfficeFileType.WORD -> {
                        val text = ctx.contentResolver.openInputStream(uri)?.use {
                            OfficeDocumentEngine.readDocxText(it)
                        }.orEmpty()
                        _activeDoc.value = ActiveOfficeDocument.TextOrWordDoc(uri.toString(), name, OfficeFileType.WORD, text)
                    }
                    OfficeFileType.EXCEL -> {
                        val sheets = ctx.contentResolver.openInputStream(uri)?.use {
                            OfficeDocumentEngine.readXlsxWorkbook(it)
                        } ?: listOf(OfficeSheet("شیت ۱", List(10) { List(5) { "" } }))
                        _activeDoc.value = ActiveOfficeDocument.SpreadsheetDoc(uri.toString(), name, OfficeFileType.EXCEL, sheets)
                    }
                    OfficeFileType.CSV -> {
                        val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                        val rows = OfficeDocumentEngine.readCsv(raw)
                        _activeDoc.value = ActiveOfficeDocument.SpreadsheetDoc(uri.toString(), name, OfficeFileType.CSV, listOf(OfficeSheet("CSV", rows)))
                    }
                    OfficeFileType.POWERPOINT -> {
                        val slides = ctx.contentResolver.openInputStream(uri)?.use {
                            OfficeDocumentEngine.readPptxSlides(it)
                        } ?: emptyList()
                        _activeDoc.value = ActiveOfficeDocument.PresentationDoc(uri.toString(), name, slides)
                    }
                    OfficeFileType.TEXT -> {
                        val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                        _activeDoc.value = ActiveOfficeDocument.TextOrWordDoc(uri.toString(), name, OfficeFileType.TEXT, raw)
                    }
                }
                recordRecent(RecentOfficeDoc(uri.toString(), name, type, System.currentTimeMillis()))
            } catch (e: Exception) {
                _toastMsg.value = "خطا در باز کردن فایل: ${e.message ?: "فرمت نامعتبر"}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    // ─── NEW DOCUMENT CREATORS ───────────────────────────────────────────────

    fun createNewWordDoc() {
        _activeDoc.value = ActiveOfficeDocument.TextOrWordDoc(
            uriString = null,
            title = "سند جدید.docx",
            type = OfficeFileType.WORD,
            content = "# عنوان سند\n\nاینجا بنویسید...\n\n| ستون ۱ | ستون ۲ |\n| --- | --- |\n| مورد اول | مقدار |"
        )
    }

    fun createNewSpreadsheet() {
        val initial = List(12) { r ->
            List(6) { c ->
                when {
                    r == 0 && c == 0 -> "شرح"
                    r == 0 && c == 1 -> "تعداد"
                    r == 0 && c == 2 -> "قیمت واحد"
                    r == 0 && c == 3 -> "جمع"
                    r == 1 && c == 3 -> "=B2*C2"
                    else -> ""
                }
            }
        }
        _activeDoc.value = ActiveOfficeDocument.SpreadsheetDoc(
            uriString = null,
            title = "جدول جدید.xlsx",
            type = OfficeFileType.EXCEL,
            sheets = listOf(OfficeSheet("شیت ۱", initial))
        )
    }

    fun createNewPresentation() {
        _activeDoc.value = ActiveOfficeDocument.PresentationDoc(
            uriString = null,
            title = "ارائه جدید.pptx",
            slides = listOf(
                OfficeSlide(1, "عنوان ارائه زوروان", listOf("نکته کلیدی اول", "نکته کلیدی دوم")),
                OfficeSlide(2, "خلاصه و جمع‌بندی", listOf("گام بعدی و نتیجه‌گیری"))
            )
        )
    }

    // ─── WORD / TEXT EDITING ─────────────────────────────────────────────────

    fun updateTextContent(newText: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.TextOrWordDoc ?: return
        _activeDoc.value = cur.copy(content = newText)
    }

    fun toggleTextDirection() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.TextOrWordDoc ?: return
        _activeDoc.value = cur.copy(isRtl = !cur.isRtl)
    }

    fun replaceAllInText(find: String, replace: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.TextOrWordDoc ?: return
        if (find.isEmpty()) return
        val count = Regex(Regex.escape(find)).findAll(cur.content).count()
        if (count == 0) {
            _toastMsg.value = "عبارت «$find» پیدا نشد."
            return
        }
        _activeDoc.value = cur.copy(content = cur.content.replace(find, replace))
        _toastMsg.value = "$count مورد جایگزین شد."
    }

    // ─── SPREADSHEET EDITING ─────────────────────────────────────────────────

    fun selectSheet(index: Int) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        if (index in cur.sheets.indices) {
            _activeDoc.value = cur.copy(activeSheetIndex = index)
        }
    }

    fun addSheet(name: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val clean = name.trim().ifBlank { "شیت ${cur.sheets.size + 1}" }
        val newSheet = OfficeSheet(clean, List(10) { List(5) { "" } })
        _activeDoc.value = cur.copy(sheets = cur.sheets + newSheet, activeSheetIndex = cur.sheets.size)
    }

    fun deleteActiveSheet() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        if (cur.sheets.size <= 1) {
            _toastMsg.value = "حداقل یک شیت باید باقی بماند."
            return
        }
        val nextSheets = cur.sheets.filterIndexed { i, _ -> i != cur.activeSheetIndex }
        _activeDoc.value = cur.copy(sheets = nextSheets, activeSheetIndex = cur.activeSheetIndex.coerceAtMost(nextSheets.lastIndex))
    }

    fun toggleFreezeHeader() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        _activeDoc.value = cur.copy(freezeHeaderRow = !cur.freezeHeaderRow)
    }

    fun cycleNumberFormat() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val all = CellNumberFormat.values()
        val next = all[(all.indexOf(cur.numberFormat) + 1) % all.size]
        _activeDoc.value = cur.copy(numberFormat = next)
        _toastMsg.value = "قالب اعداد: ${next.persianLabel}"
    }

    fun updateCell(row: Int, col: Int, value: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        val mutableRows = sheet.rows.map { it.toMutableList() }.toMutableList()
        while (mutableRows.size <= row) mutableRows.add(MutableList(sheet.rows.firstOrNull()?.size ?: 5) { "" })
        val targetRow = mutableRows[row]
        while (targetRow.size <= col) targetRow.add("")
        targetRow[col] = value

        val updatedSheets = cur.sheets.toMutableList()
        updatedSheets[cur.activeSheetIndex] = sheet.copy(rows = mutableRows)
        _activeDoc.value = cur.copy(sheets = updatedSheets)
    }

    fun addRowToActiveSheet() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        val colCount = (sheet.rows.maxOfOrNull { it.size } ?: 5).coerceAtLeast(1)
        val updatedSheets = cur.sheets.toMutableList()
        updatedSheets[cur.activeSheetIndex] = sheet.copy(rows = sheet.rows + listOf(List(colCount) { "" }))
        _activeDoc.value = cur.copy(sheets = updatedSheets)
    }

    fun deleteLastRowFromActiveSheet() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        if (sheet.rows.size <= 1) return
        val updatedSheets = cur.sheets.toMutableList()
        updatedSheets[cur.activeSheetIndex] = sheet.copy(rows = sheet.rows.dropLast(1))
        _activeDoc.value = cur.copy(sheets = updatedSheets)
    }

    fun addColumnToActiveSheet() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        val updatedSheets = cur.sheets.toMutableList()
        updatedSheets[cur.activeSheetIndex] = sheet.copy(rows = sheet.rows.map { it + "" })
        _activeDoc.value = cur.copy(sheets = updatedSheets)
    }

    fun sortActiveSheetByColumn(colIndex: Int, ascending: Boolean) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        if (sheet.rows.size <= 1) return
        val header = if (cur.freezeHeaderRow) listOf(sheet.rows.first()) else emptyList()
        val body = if (cur.freezeHeaderRow) sheet.rows.drop(1) else sheet.rows
        val nonEmpty = body.filter { row -> row.any { it.isNotBlank() } }
        val empty = body.filter { row -> row.all { it.isBlank() } }
        val sorted = nonEmpty.sortedWith { a, b ->
            val va = a.getOrNull(colIndex).orEmpty().trim()
            val vb = b.getOrNull(colIndex).orEmpty().trim()
            val na = va.replace(",", "").toDoubleOrNull()
            val nb = vb.replace(",", "").toDoubleOrNull()
            val cmp = if (na != null && nb != null) na.compareTo(nb) else va.compareTo(vb, ignoreCase = true)
            if (ascending) cmp else -cmp
        }
        val updatedSheets = cur.sheets.toMutableList()
        updatedSheets[cur.activeSheetIndex] = sheet.copy(rows = header + sorted + empty)
        _activeDoc.value = cur.copy(sheets = updatedSheets)
        _toastMsg.value = "ستون ${OfficeDocumentEngine.colIndexToLetter(colIndex)} مرتب شد."
    }

    // ─── POWERPOINT SLIDE EDITING ────────────────────────────────────────────

    fun updateSlide(indexZeroBased: Int, title: String, bodyText: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.PresentationDoc ?: return
        val lines = bodyText.replace("\r\n", "\n").split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        val updated = cur.slides.mapIndexed { idx, s ->
            if (idx == indexZeroBased) s.copy(title = title.ifBlank { "اسلاید ${idx + 1}" }, bodyLines = lines) else s
        }
        _activeDoc.value = cur.copy(slides = updated)
    }

    fun addSlide() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.PresentationDoc ?: return
        val nextNum = cur.slides.size + 1
        val newSlide = OfficeSlide(nextNum, "اسلاید $nextNum", listOf("نکته جدید"))
        _activeDoc.value = cur.copy(slides = cur.slides + newSlide)
    }

    fun deleteSlide(indexZeroBased: Int) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.PresentationDoc ?: return
        if (cur.slides.size <= 1) {
            _toastMsg.value = "حداقل یک اسلاید باید باقی بماند."
            return
        }
        val next = cur.slides.filterIndexed { i, _ -> i != indexZeroBased }
            .mapIndexed { i, s -> s.copy(index = i + 1) }
        _activeDoc.value = cur.copy(slides = next)
    }

    // ─── SAVE / EXPORT / PDF MERGE / PDF SPLIT / SHARE ───────────────────────

    fun saveActiveDocumentToUri(destUri: Uri, exportAsPdf: Boolean = false) {
        val ctx = getApplication<Application>()
        val doc = _activeDoc.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                    when {
                        exportAsPdf && doc is ActiveOfficeDocument.TextOrWordDoc -> {
                            OfficeDocumentEngine.exportTextToPdf(doc.title.substringBeforeLast('.'), doc.content, out)
                        }
                        exportAsPdf && doc is ActiveOfficeDocument.SpreadsheetDoc -> {
                            val activeSheet = doc.sheets.getOrNull(doc.activeSheetIndex) ?: doc.sheets.first()
                            OfficeDocumentEngine.exportSheetToPdf(doc.title.substringBeforeLast('.'), activeSheet, doc.numberFormat, out)
                        }
                        exportAsPdf && doc is ActiveOfficeDocument.PresentationDoc -> {
                            OfficeDocumentEngine.exportSlidesToPdf(doc.title.substringBeforeLast('.'), doc.slides, out)
                        }
                        doc is ActiveOfficeDocument.TextOrWordDoc -> {
                            if (doc.type == OfficeFileType.WORD) {
                                OfficeDocumentEngine.writeDocxText(doc.content, out, doc.isRtl)
                            } else {
                                out.write(doc.content.toByteArray(StandardCharsets.UTF_8))
                            }
                        }
                        doc is ActiveOfficeDocument.SpreadsheetDoc -> {
                            if (doc.type == OfficeFileType.CSV) {
                                val csv = OfficeDocumentEngine.writeCsv(doc.sheets.firstOrNull()?.rows ?: emptyList())
                                out.write(csv.toByteArray(StandardCharsets.UTF_8))
                            } else {
                                OfficeDocumentEngine.writeXlsxWorkbook(doc.sheets, out)
                            }
                        }
                        doc is ActiveOfficeDocument.PresentationDoc -> {
                            OfficeDocumentEngine.writePptxSlides(doc.slides, out)
                        }
                        doc is ActiveOfficeDocument.PdfDoc -> {
                            OfficeDocumentEngine.exportPdfWithAnnotationsAndRange(
                                context = ctx,
                                sourceUri = Uri.parse(doc.uriString),
                                selectedZeroBasedPages = null,
                                strokes = _pdfStrokes.value,
                                output = out
                            )
                        }
                    }
                }
                val savedName = resolveDisplayName(ctx, destUri)
                val savedType = if (exportAsPdf) OfficeFileType.PDF else doc.type
                recordRecent(RecentOfficeDoc(destUri.toString(), savedName, savedType, System.currentTimeMillis()))
                _toastMsg.value = if (exportAsPdf) "خروجی PDF با موفقیت ذخیره شد." else "فایل «$savedName» ذخیره شد."
            } catch (e: Exception) {
                _toastMsg.value = "خطا در ذخیره فایل: ${e.message ?: "نامشخص"}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun exportSplitPdfToUri(rangeSpec: String, totalPages: Int, destUri: Uri) {
        val ctx = getApplication<Application>()
        val doc = _activeDoc.value as? ActiveOfficeDocument.PdfDoc ?: return
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                val pages = OfficeDocumentEngine.parsePageRange(rangeSpec, totalPages)
                if (pages.isEmpty()) {
                    _toastMsg.value = "بازه صفحات نامعتبر است (مثال: 1-3, 5)."
                    return@launch
                }
                var written = 0
                ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                    written = OfficeDocumentEngine.exportPdfWithAnnotationsAndRange(
                        context = ctx,
                        sourceUri = Uri.parse(doc.uriString),
                        selectedZeroBasedPages = pages,
                        strokes = _pdfStrokes.value,
                        output = out
                    )
                }
                _toastMsg.value = "$written صفحه در فایل PDF جدید ذخیره شد."
            } catch (e: Exception) {
                _toastMsg.value = "خطا در جداسازی PDF: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun mergePdfsToUri(inputUris: List<Uri>, destUri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                var pages = 0
                ctx.contentResolver.openOutputStream(destUri)?.use { out ->
                    pages = OfficeDocumentEngine.mergePdfs(ctx, inputUris, out)
                }
                val name = resolveDisplayName(ctx, destUri)
                recordRecent(RecentOfficeDoc(destUri.toString(), name, OfficeFileType.PDF, System.currentTimeMillis()))
                _toastMsg.value = "${inputUris.size} فایل PDF ($pages صفحه) با موفقیت ادغام شدند."
            } catch (e: Exception) {
                _toastMsg.value = "خطا در ادغام PDF: ${e.message}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun buildShareIntent(onReady: (Intent) -> Unit) {
        val ctx = getApplication<Application>()
        val doc = _activeDoc.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val shareDir = File(ctx.cacheDir, "shared_office").apply { mkdirs() }
                val safeName = doc.title.replace(Regex("""[^a-zA-Z0-9._\-\u0600-\u06FF ]"""), "_").ifBlank { "zurvan_doc.${doc.type.ext}" }
                val file = File(shareDir, safeName)
                FileOutputStream(file).use { out ->
                    when (doc) {
                        is ActiveOfficeDocument.TextOrWordDoc -> {
                            if (doc.type == OfficeFileType.WORD) OfficeDocumentEngine.writeDocxText(doc.content, out, doc.isRtl)
                            else out.write(doc.content.toByteArray(StandardCharsets.UTF_8))
                        }
                        is ActiveOfficeDocument.SpreadsheetDoc -> {
                            if (doc.type == OfficeFileType.CSV) out.write(OfficeDocumentEngine.writeCsv(doc.sheets.firstOrNull()?.rows ?: emptyList()).toByteArray(StandardCharsets.UTF_8))
                            else OfficeDocumentEngine.writeXlsxWorkbook(doc.sheets, out)
                        }
                        is ActiveOfficeDocument.PresentationDoc -> {
                            OfficeDocumentEngine.writePptxSlides(doc.slides, out)
                        }
                        is ActiveOfficeDocument.PdfDoc -> {
                            if (_pdfStrokes.value.isNotEmpty()) {
                                OfficeDocumentEngine.exportPdfWithAnnotationsAndRange(ctx, Uri.parse(doc.uriString), null, _pdfStrokes.value, out)
                            } else {
                                ctx.contentResolver.openInputStream(Uri.parse(doc.uriString))?.copyTo(out)
                            }
                        }
                    }
                }
                val contentUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = doc.type.mimeType
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    onReady(Intent.createChooser(shareIntent, "اشتراک‌گذاری ${doc.title}"))
                }
            } catch (e: Exception) {
                _toastMsg.value = "خطا در آماده‌سازی اشتراک‌گذاری: ${e.message}"
            }
        }
    }

    fun removeRecent(uriString: String) {
        val next = _recentDocs.value.filterNot { it.uriString == uriString }
        _recentDocs.value = next
        saveRecentDocs(next)
    }

    private fun recordRecent(item: RecentOfficeDoc) {
        val next = (listOf(item) + _recentDocs.value.filterNot { it.uriString == item.uriString }).take(25)
        _recentDocs.value = next
        saveRecentDocs(next)
    }

    private fun loadRecentDocs(): List<RecentOfficeDoc> {
        val raw = prefs.getString("recent_docs_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                runCatching { RecentOfficeDoc.fromJson(arr.getJSONObject(i)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    private fun saveRecentDocs(list: List<RecentOfficeDoc>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("recent_docs_json", arr.toString()).apply()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "سند"
    }
}
