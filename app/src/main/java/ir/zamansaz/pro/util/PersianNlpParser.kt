package ir.zamansaz.pro.util

import ir.zamansaz.pro.data.model.RecurrenceType

data class ParsedTaskInput(
    val title: String,
    val startHour: Int?,
    val startMinute: Int?,
    val durationMinutes: Int,
    val quadrant: String,
    val category: String,
    val isMIT: Boolean,
    val targetDateKey: String? = null,
    val tags: String = "",
    val recurrence: RecurrenceType = RecurrenceType.NONE
)

/**
 * موتور پردازش زبان طبیعی فارسی برای ثبت یک‌خطی کارها (الهام از Todoist / TickTick)
 * مثال: "فردا ۱۷:۳۰ تماس با دکتر ۳۰ دقیقه #شخصی #تلفنی !فوری هر هفته"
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
        val today = JalaliDate.today()

        // 1. Relative Dates & Persian Weekdays
        var resolvedDateKey: String? = null
        when {
            text.contains("پس‌فردا") || text.contains("پس فردا") -> {
                resolvedDateKey = JalaliDate.addDays(today, 2).key()
                text = text.replace("پس‌فردا", "").replace("پس فردا", "")
            }
            text.contains("فردا") -> {
                resolvedDateKey = JalaliDate.addDays(today, 1).key()
                text = text.replace("فردا", "")
            }
            text.contains("امروز") -> {
                resolvedDateKey = today.key()
                text = text.replace("امروز", "")
            }
            else -> {
                val weekdays = listOf(
                    "پنج‌شنبه" to 5, "پنجشنبه" to 5,
                    "چهارشنبه" to 4, "سه‌شنبه" to 3, "سه شنبه" to 3,
                    "دوشنبه" to 2, "یکشنبه" to 1, "یک‌شنبه" to 1,
                    "جمعه" to 6, "شنبه" to 0
                )
                val todayDow = JalaliDate.dayOfWeekIndex(today)
                for ((name, targetDow) in weekdays) {
                    if (text.contains(name)) {
                        val diff = ((targetDow - todayDow) + 7) % 7
                        val offset = if (diff == 0) 7 else diff
                        resolvedDateKey = JalaliDate.addDays(today, offset).key()
                        text = text.replace(name, "")
                        break
                    }
                }
            }
        }

        // 2. Recurrence keywords
        var recurrence = RecurrenceType.NONE
        when {
            text.contains("هر روز") || text.contains("روزانه") -> {
                recurrence = RecurrenceType.DAILY
                text = text.replace("هر روز", "").replace("روزانه", "")
            }
            text.contains("روزهای کاری") -> {
                recurrence = RecurrenceType.WEEKDAYS
                text = text.replace("روزهای کاری", "")
            }
            text.contains("هر هفته") || text.contains("هفتگی") -> {
                recurrence = RecurrenceType.WEEKLY
                text = text.replace("هر هفته", "").replace("هفتگی", "")
            }
            text.contains("هر ماه") || text.contains("ماهانه") -> {
                recurrence = RecurrenceType.MONTHLY
                text = text.replace("هر ماه", "").replace("ماهانه", "")
            }
        }

        // 3. Time: "ساعت 17:30", "ساعت 9", or standalone "17:30"
        var startHour: Int? = null
        var startMinute: Int? = null
        val explicitTimeRegex = Regex("""ساعت\s*(\d{1,2})(?::(\d{2}))?""")
        val bareTimeRegex = Regex("""(?<!\d)(\d{1,2}):(\d{2})(?!\d)""")
        explicitTimeRegex.find(text)?.let { m ->
            startHour = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23)
            startMinute = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            text = text.replace(m.value, "")
        } ?: bareTimeRegex.find(text)?.let { m ->
            startHour = m.groupValues[1].toIntOrNull()?.coerceIn(0, 23)
            startMinute = m.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            text = text.replace(m.value, "")
        }

        // 4. Duration: "45 دقیقه", "2 ساعت"
        var duration = 45
        val durMinRegex = Regex("""(\d{1,3})\s*(?:دقیقه|د)""")
        val durHourRegex = Regex("""(\d{1,2})\s*ساعت""")
        durMinRegex.find(text)?.let { m ->
            duration = m.groupValues[1].toIntOrNull()?.coerceIn(5, 360) ?: 45
            text = text.replace(m.value, "")
        } ?: durHourRegex.find(text)?.let { m ->
            duration = ((m.groupValues[1].toIntOrNull() ?: 1) * 60).coerceIn(30, 360)
            text = text.replace(m.value, "")
        }

        // 5. Priority & MIT
        var quadrant = "q2"
        var isMIT = false
        when {
            text.contains("!1") || text.contains("!فوری") || text.contains("!مهم") -> {
                quadrant = "q1"; isMIT = true
                text = text.replace("!1", "").replace("!فوری", "").replace("!مهم", "")
            }
            text.contains("!2") -> { quadrant = "q2"; text = text.replace("!2", "") }
            text.contains("!3") -> { quadrant = "q3"; text = text.replace("!3", "") }
            text.contains("!4") -> { quadrant = "q4"; text = text.replace("!4", "") }
        }

        // 6. Extract ALL #tags + infer category
        val tagRegex = Regex("""#[\p{L}\p{N}_\u200C]+""")
        val foundTags = tagRegex.findAll(text).map { it.value }.distinct().toList()
        var category = "deep"
        foundTags.forEach { tg ->
            when (tg) {
                "#یادگیری" -> category = "learn"
                "#اداری", "#روتین" -> category = "shallow"
                "#شخصی", "#ورزش" -> category = "personal"
                "#عمیق" -> category = "deep"
            }
            text = text.replace(tg, "")
        }

        val cleanTitle = text.replace(Regex("""\s+"""), " ").trim().ifBlank { rawInput.trim() }
        return ParsedTaskInput(
            title = cleanTitle,
            startHour = startHour,
            startMinute = startMinute,
            durationMinutes = duration,
            quadrant = quadrant,
            category = category,
            isMIT = isMIT,
            targetDateKey = resolvedDateKey,
            tags = foundTags.joinToString(" "),
            recurrence = recurrence
        )
    }
}
