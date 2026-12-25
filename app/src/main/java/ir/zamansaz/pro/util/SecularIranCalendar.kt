package ir.zamansaz.pro.util

import java.util.Calendar

data class CalendarDayInfo(
    val isOfficialHoliday: Boolean,
    val isFriday: Boolean,
    val holidayReason: String? = null,
    val occasions: List<String> = emptyList()
)

/**
 * Offline Secular & Ancient-Iranian Jalali Calendar with Official Iran Public Holidays (1405 + Fixed Solar).
 * Clearly separates official holidays (for real-world planning in Iran) from workdays,
 * using secular, ancient Iranian, and critical labels.
 */
object SecularIranCalendar {

    private data class EventEntry(val title: String, val isHoliday: Boolean = false)

    // Fixed Solar Jalali occasions (MM-DD)
    private val fixedSolarEvents: Map<String, List<EventEntry>> = mapOf(
        "01-01" to listOf(EventEntry("جشن نوروز — آغاز سال نو خورشیدی", true)),
        "01-02" to listOf(EventEntry("عید نوروز", true)),
        "01-03" to listOf(EventEntry("عید نوروز", true)),
        "01-04" to listOf(EventEntry("عید نوروز", true)),
        "01-06" to listOf(EventEntry("نوروز بزرگ و زادروز زرتشت")),
        "01-12" to listOf(EventEntry("سالروز همه‌پرسی ۱۳۵۸", true)),
        "01-13" to listOf(EventEntry("جشن سیزده‌بدر و روز طبیعت", true)),
        "01-19" to listOf(EventEntry("جشن فروردینگان")),
        "02-01" to listOf(EventEntry("بزرگداشت سعدی شیرازی")),
        "02-03" to listOf(EventEntry("جشن اردیبهشتگان و بزرگداشت شیخ بهایی")),
        "02-10" to listOf(EventEntry("روز ملی خلیج فارس")),
        "02-11" to listOf(EventEntry("روز جهانی کارگر")),
        "02-12" to listOf(EventEntry("روز معلم")),
        "02-22" to listOf(EventEntry("زادروز مریم میرزاخانی (روز جهانی زن در ریاضیات)")),
        "02-25" to listOf(EventEntry("بزرگداشت فردوسی و پاسداشت زبان فارسی")),
        "02-28" to listOf(EventEntry("بزرگداشت حکیم عمر خیام")),
        "03-06" to listOf(EventEntry("جشن خردادگان")),
        "03-14" to listOf(EventEntry("سالمَرگ خمینی", true)),
        "03-15" to listOf(EventEntry("رویداد ۱۵ خرداد ۱۳۴۲", true)),
        "04-01" to listOf(EventEntry("آغاز تابستان و جشن آب‌پاشونک")),
        "04-13" to listOf(EventEntry("جشن تیرگان و یاد آرش کمانگیر")),
        "04-14" to listOf(EventEntry("روز قلم")),
        "04-22" to listOf(EventEntry("زادروز خوارزمی و روز فناوری اطلاعات")),
        "05-07" to listOf(EventEntry("جشن امردادگان")),
        "05-14" to listOf(EventEntry("سالروز انقلاب مشروطه ایران")),
        "05-28" to listOf(EventEntry("سالروز کودتای ۲۸ مرداد ۱۳۳۲")),
        "06-01" to listOf(EventEntry("بزرگداشت ابن‌سینا و روز پزشک")),
        "06-04" to listOf(EventEntry("جشن شهریورگان")),
        "06-05" to listOf(EventEntry("بزرگداشت محمدبن زکریای رازی")),
        "06-13" to listOf(EventEntry("بزرگداشت ابوریحان بیرونی")),
        "06-21" to listOf(EventEntry("روز سینما")),
        "06-25" to listOf(EventEntry("یادبود مهسا (ژینا) امینی")),
        "06-27" to listOf(EventEntry("روز شعر و ادب پارسی")),
        "07-08" to listOf(EventEntry("بزرگداشت مولانا")),
        "07-10" to listOf(EventEntry("جشن مهرگان (جشن مهر و دوستی ایران باستان)")),
        "07-20" to listOf(EventEntry("بزرگداشت حافظ شیرازی")),
        "08-07" to listOf(EventEntry("روز کوروش بزرگ")),
        "08-10" to listOf(EventEntry("جشن آبانگان")),
        "08-24" to listOf(EventEntry("روز کتاب و کتابخوانی")),
        "09-04" to listOf(EventEntry("روز جهانی منع خشونت علیه زنان")),
        "09-09" to listOf(EventEntry("جشن آذرگان")),
        "09-30" to listOf(EventEntry("جشن شب یلدا (بلندترین شب سال)")),
        "10-01" to listOf(EventEntry("جشن خرم‌روز و آغاز زمستان")),
        "10-04" to listOf(EventEntry("کریسمس و بزرگداشت رودکی")),
        "10-11" to listOf(EventEntry("آغاز سال نو میلادی")),
        "10-18" to listOf(EventEntry("یادبود جان‌باختگان پرواز PS752")),
        "10-20" to listOf(EventEntry("یادبود میرزا تقی‌خان امیرکبیر")),
        "11-10" to listOf(EventEntry("جشن سده (جشن آتش ایران باستان)")),
        "11-12" to listOf(EventEntry("آغاز دهه زجر")),
        "11-13" to listOf(EventEntry("دهه زجر")),
        "11-14" to listOf(EventEntry("دهه زجر")),
        "11-15" to listOf(EventEntry("دهه زجر")),
        "11-16" to listOf(EventEntry("دهه زجر")),
        "11-17" to listOf(EventEntry("دهه زجر")),
        "11-18" to listOf(EventEntry("دهه زجر")),
        "11-19" to listOf(EventEntry("دهه زجر")),
        "11-20" to listOf(EventEntry("دهه زجر")),
        "11-21" to listOf(EventEntry("دهه زجر")),
        "11-22" to listOf(EventEntry("آغاز سیاهی ایران (۲۲ بهمن)", true)),
        "12-05" to listOf(EventEntry("جشن سپندارمذگان (روز عشق و زن ایرانی) و روز مهندس")),
        "12-17" to listOf(EventEntry("روز جهانی زن (۸ مارس)")),
        "12-29" to listOf(EventEntry("روز ملی شدن صنعت نفت ایران", true))
    )

    // Year-specific lunar-derived official holidays in Iran for 1405 (secular neutral labels)
    private val lunarHolidays1405: Map<String, List<EventEntry>> = mapOf(
        "1405-01-01" to listOf(EventEntry("تعطیل رسمی پایان ماه رمضان", true)),
        "1405-01-02" to listOf(EventEntry("تعطیل رسمی پایان ماه رمضان", true)),
        "1405-01-25" to listOf(EventEntry("سالمَرگ جعفر صادق", true)),
        "1405-03-06" to listOf(EventEntry("عید قربان", true)),
        "1405-03-14" to listOf(EventEntry("عید غدیر", true)),
        "1405-04-03" to listOf(EventEntry("تاسوعا (پیش از سالمَرگ حسین)", true)),
        "1405-04-04" to listOf(EventEntry("سالمَرگ حسین در کربلا", true)),
        "1405-05-13" to listOf(EventEntry("چهلم سالمَرگ حسین", true)),
        "1405-05-21" to listOf(EventEntry("سالمَرگ محمد و حسن", true)),
        "1405-05-22" to listOf(EventEntry("سالمَرگ علی‌بن‌موسی", true)),
        "1405-05-30" to listOf(EventEntry("سالمَرگ حسن عسکری", true)),
        "1405-06-08" to listOf(EventEntry("زادروز محمد و جعفر صادق", true)),
        "1405-08-22" to listOf(EventEntry("سالمَرگ فاطمه", true)),
        "1405-10-02" to listOf(EventEntry("زادروز علی", true)),
        "1405-10-16" to listOf(EventEntry("مبعث", true)),
        "1405-11-04" to listOf(EventEntry("نیمه شعبان", true)),
        "1405-12-09" to listOf(EventEntry("سالمَرگ علی", true)),
        "1405-12-19" to listOf(EventEntry("تعطیل رسمی پایان ماه رمضان", true)),
        "1405-12-20" to listOf(EventEntry("تعطیل رسمی پایان ماه رمضان", true))
    )

    fun getDayInfo(day: JalaliDay): CalendarDayInfo {
        val (gy, gm, gd) = JalaliDate.jalaliToGregorian(day.year, day.month, day.day)
        val cal = Calendar.getInstance().apply { set(gy, gm - 1, gd) }
        val isFriday = cal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY

        val mdKey = "%02d-%02d".format(day.month, day.day)
        val fullKey = day.key()

        val allEntries = mutableListOf<EventEntry>()
        fixedSolarEvents[mdKey]?.let { allEntries.addAll(it) }
        lunarHolidays1405[fullKey]?.let { allEntries.addAll(it) }

        val holidayEntries = allEntries.filter { it.isHoliday }
        val isHoliday = isFriday || holidayEntries.isNotEmpty()
        val reason = when {
            holidayEntries.isNotEmpty() -> holidayEntries.joinToString(" • ") { it.title }
            isFriday -> "تعطیل پایان هفته (جمعه)"
            else -> null
        }
        val occasionTitles = allEntries.map { it.title }.distinct()
        return CalendarDayInfo(
            isOfficialHoliday = isHoliday,
            isFriday = isFriday,
            holidayReason = reason,
            occasions = occasionTitles
        )
    }
}
