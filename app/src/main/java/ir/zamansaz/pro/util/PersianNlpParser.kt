package ir.zamansaz.pro.util

data class ParsedTaskInput(
    val title: String,
    val startHour: Int?,
    val startMinute: Int?,
    val durationMinutes: Int,
    val quadrant: String,
    val category: String,
    val isMIT: Boolean
)

/**
 * موتور پردازش زبان طبیعی فارسی برای ثبت سریع کارها (الهام از Todoist Quick Add)
 * مثال: "نگارش گزارش ساعت 9 60 دقیقه #عمیق !1"
 */
object PersianNlpParser {
    private fun normalizeDigits(s: String): String {
        val fa = "۰۱۲۳۴۵۶۷۸۹"
        val ar = "٠١٢٣٤٥٦٧٨٩"
        return s.map { c ->
            when {
                fa.indexOf(c) >= 0 -> ('0' + fa.indexOf(c))
                ar.indexOf(c) >= 0 -> ('0' + ar.indexOf(c))
                else -> c
            }
        }.joinToString("")
    }

    fun parse(rawInput: String): ParsedTaskInput {
        var text = normalizeDigits(rawInput).trim()

        var startHour: Int? = null
        var startMinute: Int? = null
        val timeRegex = Regex("""ساعت\s*(\d{1,2})(?::(\d{2}))?""")
        timeRegex.find(text)?.let { m ->
            startHour = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23)
            startMinute = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            text = text.replace(m.value, "")
        }

        var duration = 45
        val durRegex = Regex("""(\d{1,3})\s*(?:دقیقه|د)""")
        durRegex.find(text)?.let { m ->
            duration = m.groupValues[1].toIntOrNull()?.coerceIn(5, 180) ?: 45
            text = text.replace(m.value, "")
        }

        var quadrant = "q2"
        var isMIT = false
        when {
            text.contains("!1") || text.contains("!فوری") -> {
                quadrant = "q1"; isMIT = true
                text = text.replace("!1", "").replace("!فوری", "")
            }
            text.contains("!2") -> { quadrant = "q2"; text = text.replace("!2", "") }
            text.contains("!3") -> { quadrant = "q3"; text = text.replace("!3", "") }
            text.contains("!4") -> { quadrant = "q4"; text = text.replace("!4", "") }
        }

        var category = "deep"
        when {
            text.contains("#یادگیری") -> { category = "learn"; text = text.replace("#یادگیری", "") }
            text.contains("#اداری") || text.contains("#روتین") -> {
                category = "shallow"
                text = text.replace("#اداری", "").replace("#روتین", "")
            }
            text.contains("#شخصی") || text.contains("#ورزش") -> {
                category = "personal"
                text = text.replace("#شخصی", "").replace("#ورزش", "")
            }
            text.contains("#عمیق") -> { category = "deep"; text = text.replace("#عمیق", "") }
        }

        val cleanTitle = text.replace(Regex("""\s+"""), " ").trim().ifBlank { rawInput.trim() }
        return ParsedTaskInput(cleanTitle, startHour, startMinute, duration, quadrant, category, isMIT)
    }
}
