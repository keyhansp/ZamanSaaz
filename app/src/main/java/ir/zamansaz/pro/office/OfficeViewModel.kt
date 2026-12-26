package ir.zamansaz.pro.office

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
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

    fun clearToast() {
        _toastMsg.value = null
    }

    fun closeDocument() {
        _activeDoc.value = null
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
                        _activeDoc.value = ActiveOfficeDocument.PdfDoc(uri.toString(), name)
                    }
                    OfficeFileType.WORD -> {
                        val text = ctx.contentResolver.openInputStream(uri)?.use {
                            OfficeDocumentEngine.readDocxText(it)
                        } ?: ""
                        _activeDoc.value = ActiveOfficeDocument.WordOrTextDoc(uri.toString(), name, OfficeFileType.WORD, text)
                    }
                    OfficeFileType.EXCEL -> {
                        val sheets = ctx.contentResolver.openInputStream(uri)?.use {
                            OfficeDocumentEngine.readXlsxWorkbook(it)
                        } ?: listOf(XlsxSheet("Sheet1", listOf(listOf("", "", ""))))
                        _activeDoc.value = ActiveOfficeDocument.SpreadsheetDoc(uri.toString(), name, sheets)
                    }
                    OfficeFileType.CSV -> {
                        val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                        val rows = OfficeDocumentEngine.readCsv(raw)
                        _activeDoc.value = ActiveOfficeDocument.SpreadsheetDoc(
                            uri.toString(),
                            name,
                            listOf(XlsxSheet("CSV", rows))
                        )
                    }
                    OfficeFileType.POWERPOINT -> {
                        val slides = ctx.contentResolver.openInputStream(uri)?.use {
                            OfficeDocumentEngine.readPptxSlides(it)
                        } ?: emptyList()
                        _activeDoc.value = ActiveOfficeDocument.PresentationDoc(uri.toString(), name, slides)
                    }
                    OfficeFileType.TEXT -> {
                        val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                        _activeDoc.value = ActiveOfficeDocument.WordOrTextDoc(uri.toString(), name, OfficeFileType.TEXT, text)
                    }
                }
                addRecentDoc(RecentOfficeDoc(uri.toString(), name, type, System.currentTimeMillis()))
            } catch (e: Exception) {
                _toastMsg.value = "خطا در باز کردن فایل: ${e.message ?: "فرمت پشتیبانی نشد"}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun createNewWordDocument() {
        _activeDoc.value = ActiveOfficeDocument.WordOrTextDoc(
            uriString = null,
            title = "سند جدید.docx",
            type = OfficeFileType.WORD,
            content = "",
            isDirty = true
        )
    }

    fun createNewSpreadsheet() {
        val defaultRows = List(8) { r ->
            if (r == 0) listOf("ردیف", "عنوان", "مقدار", "توضیحات")
            else listOf("$r", "", "", "")
        }
        _activeDoc.value = ActiveOfficeDocument.SpreadsheetDoc(
            uriString = null,
            title = "جدول جدید.xlsx",
            sheets = listOf(XlsxSheet("Sheet1", defaultRows)),
            activeSheetIndex = 0,
            isDirty = true
        )
    }

    fun updateWordTitle(newTitle: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.WordOrTextDoc ?: return
        _activeDoc.value = cur.copy(title = newTitle, isDirty = true)
    }

    fun updateWordContent(newContent: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.WordOrTextDoc ?: return
        _activeDoc.value = cur.copy(content = newContent, isDirty = true)
    }

    fun selectSpreadsheetSheet(index: Int) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        if (index in cur.sheets.indices) {
            _activeDoc.value = cur.copy(activeSheetIndex = index)
        }
    }

    fun updateSpreadsheetCell(rowIdx: Int, colIdx: Int, value: String) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        val nextRows = sheet.rows.mapIndexed { r, row ->
            if (r != rowIdx) row
            else row.mapIndexed { c, oldVal -> if (c == colIdx) value else oldVal }
        }
        val nextSheets = cur.sheets.mapIndexed { i, sh ->
            if (i == cur.activeSheetIndex) sh.copy(rows = nextRows) else sh
        }
        _activeDoc.value = cur.copy(sheets = nextSheets, isDirty = true)
    }

    fun addSpreadsheetRow() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        val cols = sheet.rows.firstOrNull()?.size?.coerceAtLeast(3) ?: 4
        val nextRows = sheet.rows + listOf(List(cols) { "" })
        val nextSheets = cur.sheets.mapIndexed { i, sh ->
            if (i == cur.activeSheetIndex) sh.copy(rows = nextRows) else sh
        }
        _activeDoc.value = cur.copy(sheets = nextSheets, isDirty = true)
    }

    fun addSpreadsheetColumn() {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        val nextRows = sheet.rows.map { it + "" }
        val nextSheets = cur.sheets.mapIndexed { i, sh ->
            if (i == cur.activeSheetIndex) sh.copy(rows = nextRows) else sh
        }
        _activeDoc.value = cur.copy(sheets = nextSheets, isDirty = true)
    }

    fun exportWordToDocx(uri: Uri) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.WordOrTextDoc ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    OfficeDocumentEngine.writeDocxText(out, cur.title, cur.content)
                }
            }.onSuccess {
                _activeDoc.value = cur.copy(uriString = uri.toString(), isDirty = false)
                addRecentDoc(RecentOfficeDoc(uri.toString(), resolveDisplayName(ctx, uri), OfficeFileType.WORD))
                _toastMsg.value = "فایل Word (.docx) با موفقیت ذخیره شد."
            }.onFailure {
                _toastMsg.value = "خطا در ذخیره فایل Word: ${it.message}"
            }
        }
    }

    fun exportWordToPdf(uri: Uri) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.WordOrTextDoc ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    OfficeDocumentEngine.exportTextToPdf(out, cur.title.removeSuffix(".docx"), cur.content)
                }
            }.onSuccess {
                addRecentDoc(RecentOfficeDoc(uri.toString(), resolveDisplayName(ctx, uri), OfficeFileType.PDF))
                _toastMsg.value = "خروجی PDF با موفقیت ساخته شد."
            }.onFailure {
                _toastMsg.value = "خطا در ساخت PDF: ${it.message}"
            }
        }
    }

    fun exportSpreadsheetToXlsx(uri: Uri) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    OfficeDocumentEngine.writeXlsxWorkbook(out, cur.sheets)
                }
            }.onSuccess {
                _activeDoc.value = cur.copy(uriString = uri.toString(), isDirty = false)
                addRecentDoc(RecentOfficeDoc(uri.toString(), resolveDisplayName(ctx, uri), OfficeFileType.EXCEL))
                _toastMsg.value = "فایل Excel (.xlsx) با موفقیت ذخیره شد."
            }.onFailure {
                _toastMsg.value = "خطا در ذخیره Excel: ${it.message}"
            }
        }
    }

    fun exportSpreadsheetToCsv(uri: Uri) {
        val cur = _activeDoc.value as? ActiveOfficeDocument.SpreadsheetDoc ?: return
        val sheet = cur.sheets.getOrNull(cur.activeSheetIndex) ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val csv = OfficeDocumentEngine.writeCsv(sheet.rows)
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(csv.toByteArray(StandardCharsets.UTF_8))
                }
            }.onSuccess {
                _toastMsg.value = "فایل CSV با موفقیت ذخیره شد."
            }.onFailure {
                _toastMsg.value = "خطا در ذخیره CSV: ${it.message}"
            }
        }
    }

    fun removeRecent(uriString: String) {
        val next = _recentDocs.value.filterNot { it.uriString == uriString }
        _recentDocs.value = next
        saveRecentDocs(next)
    }

    private fun addRecentDoc(doc: RecentOfficeDoc) {
        val next = (listOf(doc) + _recentDocs.value.filterNot { it.uriString == doc.uriString }).take(30)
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

    private fun resolveDisplayName(ctx: Context, uri: Uri): String {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val n = c.getString(idx)
                        if (!n.isNullOrBlank()) return n
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
    }
}
