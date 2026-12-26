package ir.zamansaz.pro.office

import org.json.JSONObject

enum class OfficeFileType(val persianLabel: String, val ext: String, val mimeType: String) {
    PDF("PDF", "pdf", "application/pdf"),
    WORD("Word (.docx)", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    EXCEL("Excel (.xlsx)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("جدول CSV", "csv", "text/csv"),
    POWERPOINT("PowerPoint (.pptx)", "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    TEXT("متن / Markdown", "txt", "text/plain");

    companion object {
        fun fromNameOrMime(fileName: String, mime: String?): OfficeFileType {
            val lower = fileName.lowercase()
            val m = mime.orEmpty().lowercase()
            return when {
                lower.endsWith(".pdf") || m == "application/pdf" -> PDF
                lower.endsWith(".docx") || m.contains("wordprocessingml") -> WORD
                lower.endsWith(".xlsx") || m.contains("spreadsheetml") -> EXCEL
                lower.endsWith(".csv") || m == "text/csv" -> CSV
                lower.endsWith(".pptx") || m.contains("presentationml") -> POWERPOINT
                else -> TEXT
            }
        }
    }
}

enum class CellNumberFormat(val persianLabel: String) {
    GENERAL("عادی"),
    THOUSANDS("هزارگان"),
    PERCENT("درصد %"),
    TOMAN("تومان")
}

data class RecentOfficeDoc(
    val uriString: String,
    val name: String,
    val type: OfficeFileType,
    val lastOpenedMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("uriString", uriString)
        put("name", name)
        put("type", type.name)
        put("lastOpenedMs", lastOpenedMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): RecentOfficeDoc = RecentOfficeDoc(
            uriString = obj.optString("uriString"),
            name = obj.optString("name", "سند"),
            type = runCatching { OfficeFileType.valueOf(obj.optString("type")) }.getOrDefault(OfficeFileType.TEXT),
            lastOpenedMs = obj.optLong("lastOpenedMs", 0L)
        )
    }
}

data class OfficeSheet(
    val name: String,
    val rows: List<List<String>>
)

data class OfficeSlide(
    val index: Int,
    val title: String,
    val bodyLines: List<String>,
    val accentHex: Long = 0xFF14B8A6L
)

data class PdfStrokePoint(val nx: Float, val ny: Float)

data class PdfAnnotationStroke(
    val pageIndex: Int,
    val colorArgb: Int,
    val strokeWidth: Float,
    val points: List<PdfStrokePoint>
)

sealed class ActiveOfficeDocument {
    abstract val uriString: String?
    abstract val title: String
    abstract val type: OfficeFileType

    data class PdfDoc(
        override val uriString: String,
        override val title: String
    ) : ActiveOfficeDocument() {
        override val type: OfficeFileType = OfficeFileType.PDF
    }

    data class TextOrWordDoc(
        override val uriString: String?,
        override val title: String,
        override val type: OfficeFileType,
        val content: String,
        val isRtl: Boolean = true
    ) : ActiveOfficeDocument()

    data class SpreadsheetDoc(
        override val uriString: String?,
        override val title: String,
        override val type: OfficeFileType,
        val sheets: List<OfficeSheet>,
        val activeSheetIndex: Int = 0,
        val freezeHeaderRow: Boolean = true,
        val numberFormat: CellNumberFormat = CellNumberFormat.GENERAL
    ) : ActiveOfficeDocument()

    data class PresentationDoc(
        override val uriString: String?,
        override val title: String,
        val slides: List<OfficeSlide>
    ) : ActiveOfficeDocument() {
        override val type: OfficeFileType = OfficeFileType.POWERPOINT
    }
}
