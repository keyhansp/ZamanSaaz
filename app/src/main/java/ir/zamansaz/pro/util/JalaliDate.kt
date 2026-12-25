package ir.zamansaz.pro.util

import java.util.Calendar

data class JalaliDay(val year: Int, val month: Int, val day: Int) {
    fun key(): String = "%04d-%02d-%02d".format(year, month, day)
}

object JalaliDate {
    val monthNames = arrayOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )
    val shortWeekDays = arrayOf("ش", "ی", "د", "س", "چ", "پ", "ج")
    private val weekDays = arrayOf(
        "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه"
    )

    fun toPersianDigits(input: Any): String {
        val fa = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
        return input.toString().map { ch ->
            if (ch in '0'..'9') fa[ch - '0'] else ch
        }.joinToString("")
    }

    fun today(): JalaliDay {
        val cal = Calendar.getInstance()
        val (jy, jm, jd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        return JalaliDay(jy, jm, jd)
    }

    fun addDays(base: JalaliDay, offsetDays: Int): JalaliDay {
        val (gy, gm, gd) = jalaliToGregorian(base.year, base.month, base.day)
        val cal = Calendar.getInstance().apply {
            set(gy, gm - 1, gd)
            add(Calendar.DAY_OF_MONTH, offsetDays)
        }
        val (ny, nm, nd) = gregorianToJalali(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        return JalaliDay(ny, nm, nd)
    }

    fun parseKey(key: String): JalaliDay {
        val parts = key.split("-")
        return if (parts.size == 3) {
            JalaliDay(
                parts[0].toIntOrNull() ?: today().year,
                parts[1].toIntOrNull() ?: today().month,
                parts[2].toIntOrNull() ?: today().day
            )
        } else today()
    }

    /**
     * Fresh Start Effect (Dai, Milkman & Riis, 2014):
     * Detects temporal landmarks on the Jalali calendar (New Year, Season Start,
     * 1st of Persian Month, or Saturday / start of Persian work week).
     */
    fun freshStartLandmark(day: JalaliDay): String? {
        val (gy, gm, gd) = jalaliToGregorian(day.year, day.month, day.day)
        val cal = Calendar.getInstance().apply { set(gy, gm - 1, gd) }
        val isSaturday = cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY
        return when {
            day.month == 1 && day.day == 1 -> "✨ آغاز سال نو شمسی — طلایی‌ترین نقطه «اثر شروع تازه» برای هدف‌گذاری!"
            day.day == 1 && day.month in listOf(4, 7, 10) -> "🌱 آغاز فصل جدید — بهترین زمان شروع اسپرینت ۱۲ هفته‌ای!"
            day.day == 1 -> "🗓️ اول ماه ${monthNames[day.month - 1]} — نقطه عطف ماهانه (Fresh Start) برای ساخت عادت جدید!"
            isSaturday -> "🚀 شنبه (آغاز هفته کاری) — مغز آماده «شروع تازه» است؛ ۳ قورباغه هفته را قفل کن!"
            else -> null
        }
    }

    fun todayFormatted(): String {
        val cal = Calendar.getInstance()
        val t = today()
        val dow = weekDays[(cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]
        return "$dow، ${toPersianDigits(t.day)} ${monthNames[t.month - 1]} ${toPersianDigits(t.year)}"
    }

    fun formatDay(d: JalaliDay): String =
        "${toPersianDigits(d.day)} ${monthNames[(d.month - 1).coerceIn(0, 11)]} ${toPersianDigits(d.year)}"

    fun isLeapJalali(jy: Int): Boolean {
        val breaks = intArrayOf(1, 5, 9, 13, 17, 22, 26, 30)
        val mod = ((jy - 474) % 2820 + 2820) % 2820
        val cycle = (mod + 474) % 33
        return breaks.contains(cycle)
    }

    fun daysInMonth(jy: Int, jm: Int): Int = when {
        jm in 1..6 -> 31
        jm in 7..11 -> 30
        else -> if (isLeapJalali(jy)) 30 else 29
    }

    /** Returns 0 for Saturday (شنبه) ... 6 for Friday (جمعه) for any JalaliDay */
    fun dayOfWeekIndex(day: JalaliDay): Int {
        val (gy, gm, gd) = jalaliToGregorian(day.year, day.month, day.day)
        val cal = Calendar.getInstance().apply { set(gy, gm - 1, gd) }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SATURDAY -> 0
            Calendar.SUNDAY -> 1
            Calendar.MONDAY -> 2
            Calendar.TUESDAY -> 3
            Calendar.WEDNESDAY -> 4
            Calendar.THURSDAY -> 5
            else -> 6
        }
    }

    /** Returns the 7 JalaliDays of the Persian week (Saturday..Friday) containing [day] */
    fun persianWeekOf(day: JalaliDay): List<JalaliDay> {
        val dow = dayOfWeekIndex(day)
        val saturday = addDays(day, -dow)
        return List(7) { offset -> addDays(saturday, offset) }
    }

    /** Returns 0 for Saturday (شنبه) ... 6 for Friday (جمعه) */
    fun firstDayOfMonthOffset(jy: Int, jm: Int): Int {
        val (gy, gm, gd) = jalaliToGregorian(jy, jm, 1)
        val cal = Calendar.getInstance().apply { set(gy, gm - 1, gd) }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SATURDAY -> 0
            Calendar.SUNDAY -> 1
            Calendar.MONDAY -> 2
            Calendar.TUESDAY -> 3
            Calendar.WEDNESDAY -> 4
            Calendar.THURSDAY -> 5
            else -> 6
        }
    }

    fun gregorianToJalali(gy: Int, gm: Int, gd: Int): Triple<Int, Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) + ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm = if (days < 186) 1 + (days / 31) else 7 + ((days - 186) / 30)
        val jd = 1 + if (days < 186) (days % 31) else ((days - 186) % 30)
        return Triple(jy, jm, jd)
    }

    fun jalaliToGregorian(jyIn: Int, jm: Int, jd: Int): Triple<Int, Int, Int> {
        val jy = jyIn + 1595
        var days = -355668 + (365 * jy) + ((jy / 33) * 8) + (((jy % 33) + 3) / 4) + jd +
            if (jm < 7) (jm - 1) * 31 else ((jm - 7) * 30) + 186
        var gy = 400 * (days / 146097)
        days %= 146097
        if (days > 36524) {
            gy += 100 * (--days / 36524)
            days %= 36524
            if (days >= 365) days++
        }
        gy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            gy += (days - 1) / 365
            days = (days - 1) % 365
        }
        var gd = days + 1
        val isLeapG = (gy % 4 == 0 && gy % 100 != 0) || (gy % 400 == 0)
        val salA = intArrayOf(0, 31, if (isLeapG) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        var gm = 1
        while (gm <= 12 && gd > salA[gm]) {
            gd -= salA[gm]
            gm++
        }
        return Triple(gy, gm, gd)
    }
}
