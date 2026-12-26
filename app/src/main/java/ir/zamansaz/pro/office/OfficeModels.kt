package ir.zamansaz.pro.office

import org.json.JSONObject

enum class OfficeFileType(val label: String, val ext: String) {
    PDF("PDF", "pdf"),
    WORD("Word", "docx"),
    EXCEL("Excel", "xlsx"),
    POWERPOINT("PowerPoint", "pptx"),
    CSV("CSV", "csv"),
    TEXT("Text / MD", "txt");

    companion object {
        fun fromNameOrMime(name: String, mime: String?): OfficeFileType {
            val lower = name.lowercase()
            val m = mime?.lowercase().orEmpty()
            return when {
                lower.endsWith(".pdf") || m.contains("pdf") -> PDF
                lower.endsWith(".docx") || m.contains("wordprocessingml") -> WORD
                lower.endsWith(".xlsx") || m.contains("spreadsheetml") -> EXCEL
                lower.endsWith(".pptx") || m.contains("presentationml") -> POWERPOINT
                lower.endsWith(".csv") || m.contains("csv") -> CSV
                else -> TEXT
            }
        }
    }
}

data class RecentOfficeDoc(
    val uriString: String,
    val displayName: String,
    val type: OfficeFileType,
    val lastOpenedMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("uriString", uriString)
        put("displayName", displayName)
        put("type", type.name)
        put("lastOpenedMs", lastOpenedMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): RecentOfficeDoc = RecentOfficeDoc(
            uriString = obj.optString("uriString"),
            displayName = obj.optString("displayName", "Document"),
            type = runCatching { OfficeFileType.valueOf(obj.optString("type")) }.getOrDefault(OfficeFileType.TEXT),
            lastOpenedMs = obj.optLong("lastOpenedMs", 0L)
        )
    }
}

data class XlsxSheet(
    val name: String,
    val rows: List<List<String>>
)

data class PptxSlide(
    val index: Int,
    val title: String,
    val bodyLines: List<String>
)

sealed class ActiveOfficeDocument {
    data class PdfDoc(val uriString: String, val title: String) : ActiveOfficeDocument()
    data class WordOrTextDoc(
        val uriString: String?,
        val title: String,
        val type: OfficeFileType,
        val content: String,
        val isDirty: Boolean = false
    ) : ActiveOfficeDocument()
    data class SpreadsheetDoc(
        val uriString: String?,
        val title: String,
        val sheets: List<XlsxSheet>,
        val activeSheetIndex: Int = 0,
        val isDirty: Boolean = false
    ) : ActiveOfficeDocument()
    data class PresentationDoc(
        val uriString: String,
        val title: String,
        val slides: List<PptxSlide>
    ) : ActiveOfficeDocument()
}
