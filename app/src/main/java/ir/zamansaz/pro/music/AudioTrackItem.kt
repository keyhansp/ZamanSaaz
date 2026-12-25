package ir.zamansaz.pro.music

import android.net.Uri

data class AudioTrackItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val folderName: String,
    val folderPath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String,
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val dateAddedSec: Long = 0L
) {
    val formatBadge: String
        get() = when {
            mimeType.contains("flac", true) -> "FLAC • Hi-Res"
            mimeType.contains("wav", true) || mimeType.contains("aiff", true) -> "WAV • Lossless"
            mimeType.contains("opus", true) -> "OPUS"
            mimeType.contains("ogg", true) -> "OGG"
            mimeType.contains("mp4", true) || mimeType.contains("m4a", true) || mimeType.contains("aac", true) -> "M4A / AAC"
            else -> "MP3"
        }
}

enum class MusicSortOrder(val label: String) {
    DATE_ADDED("جدیدترین"),
    TITLE("نام آهنگ"),
    ARTIST("نام هنرمند"),
    ALBUM("نام آلبوم"),
    DURATION("مدت زمان"),
    SIZE("حجم فایل"),
    FOLDER("نام پوشه"),
    MOST_PLAYED("پربازدیدترین")
}

data class AudioBookmark(
    val id: Long = System.currentTimeMillis(),
    val positionMs: Long,
    val note: String
)

enum class MusicRepeatMode(val label: String) {
    OFF("تکرار خاموش"),
    ALL("تکرار کل صف"),
    ONE("تکرار همین آهنگ")
}

enum class ReverbRoom(val code: Short, val label: String) {
    NONE(0, "خاموش"),
    SMALL_ROOM(1, "اتاق کوچک"),
    MEDIUM_ROOM(2, "اتاق متوسط"),
    LARGE_ROOM(3, "اتاق بزرگ"),
    MEDIUM_HALL(4, "تالار متوسط"),
    LARGE_HALL(5, "تالار کنسرت"),
    PLATE(6, "استودیو Plate")
}

data class LrcLine(val timeMs: Long, val text: String)

object LrcParser {
    private val lineRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")

    fun parse(raw: String): List<LrcLine> {
        if (raw.isBlank()) return emptyList()
        val parsed = mutableListOf<LrcLine>()
        var hasTimestamps = false
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val matches = lineRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                hasTimestamps = true
                val lyricText = matches.last().groupValues[4].trim()
                matches.forEach { m ->
                    val min = m.groupValues[1].toLongOrNull() ?: 0L
                    val sec = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = m.groupValues[3]
                    val ms = when (fracStr.length) {
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        3 -> fracStr.toLongOrNull() ?: 0L
                        else -> 0L
                    }
                    parsed.add(LrcLine(min * 60_000L + sec * 1_000L + ms, lyricText))
                }
            }
        }
        return if (hasTimestamps) {
            parsed.sortedBy { it.timeMs }
        } else {
            raw.lines().filter { it.isNotBlank() }.map { LrcLine(-1L, it.trim()) }
        }
    }
}

data class EqPreset20(val name: String, val gainsDb: List<Float>)

object JetAudioPresets {
    val frequenciesHz = intArrayOf(
        31, 45, 62, 90, 125, 180, 250, 355, 500, 710,
        1000, 1400, 2000, 2800, 4000, 5600, 8000, 11200, 14000, 16000
    )

    val frequencyLabels = listOf(
        "31", "45", "62", "90", "125", "180", "250", "355", "500", "710",
        "1K", "1.4K", "2K", "2.8K", "4K", "5.6K", "8K", "11K", "14K", "16K"
    )

    private fun curve(vararg vals: Float): List<Float> {
        if (vals.size == 20) return vals.toList()
        return List(20) { i ->
            val pos = i.toFloat() * (vals.size - 1) / 19f
            val lo = pos.toInt().coerceIn(0, vals.lastIndex)
            val hi = (lo + 1).coerceIn(0, vals.lastIndex)
            val t = pos - lo
            ((vals[lo] * (1f - t) + vals[hi] * t) * 10f).toInt() / 10f
        }
    }

    val all32: List<EqPreset20> = listOf(
        EqPreset20("تخت (Flat)", curve(0f, 0f, 0f, 0f, 0f)),
        EqPreset20("راک (Rock)", curve(5f, 3.5f, -1f, 3f, 5.5f)),
        EqPreset20("پاپ (Pop)", curve(-1.5f, 2f, 4.5f, 3f, -1f)),
        EqPreset20("جاز (Jazz)", curve(3.5f, 2f, -1.5f, 2.5f, 4f)),
        EqPreset20("کلاسیک (Classic)", curve(4f, 3f, -1f, 2f, 4.5f)),
        EqPreset20("وکال شفاف (Vocal)", curve(-3f, -1f, 4.5f, 5f, 1.5f)),
        EqPreset20("بیس عمیق (X-Bass)", curve(8f, 6.5f, 1f, 0f, 1.5f)),
        EqPreset20("تریبل شفاف (Treble)", curve(-1f, 0f, 1.5f, 5f, 7.5f)),
        EqPreset20("الکترونیک (EDM)", curve(6.5f, 4.5f, -1f, 3.5f, 6f)),
        EqPreset20("هیپ‌هاپ (Hip-Hop)", curve(7.5f, 5.5f, 0f, 2f, 3.5f)),
        EqPreset20("آکوستیک (Acoustic)", curve(3f, 1.5f, 2f, 3.5f, 3f)),
        EqPreset20("دنس (Dance)", curve(6f, 4f, 0f, 4f, 5f)),
        EqPreset20("متال (Metal)", curve(5.5f, 4f, -3f, 4.5f, 6.5f)),
        EqPreset20("لانژ (Lounge)", curve(-2f, 2.5f, 3.5f, 1.5f, 2.5f)),
        EqPreset20("پیانو (Piano)", curve(2.5f, 1.5f, 2f, 3.5f, 4f)),
        EqPreset20("ساب‌بیس (Sub-Bass)", curve(9f, 5.5f, -1f, 0f, 0.5f)),
        EqPreset20("سافت راک (Soft Rock)", curve(2.5f, 1.5f, 0.5f, 2f, 3.5f)),
        EqPreset20("آر اند بی (R&B)", curve(6f, 4f, -1f, 2.5f, 3.5f)),
        EqPreset20("لاتین (Latin)", curve(4f, 1.5f, -1f, 2.5f, 4.5f)),
        EqPreset20("تکنو (Techno)", curve(6.5f, 5f, -1.5f, 3.5f, 5.5f)),
        EqPreset20("کلاب (Club)", curve(5f, 3.5f, 2f, 3f, 2.5f)),
        EqPreset20("اجرای زنده (Live)", curve(-2f, 1.5f, 3.5f, 4f, 3.5f)),
        EqPreset20("پارتی (Party)", curve(6f, 4f, 0f, 3.5f, 5.5f)),
        EqPreset20("هدفون استودیو", curve(2.5f, 1f, 0f, 2.5f, 4f)),
        EqPreset20("اسپیکر گوشی", curve(-2f, 3f, 4.5f, 4f, 2f)),
        EqPreset20("کتاب صوتی (Audiobook)", curve(-5f, -1f, 5.5f, 4.5f, -2f)),
        EqPreset20("پادکست (Podcast)", curve(-4f, 0f, 5f, 4f, 0f)),
        EqPreset20("حالت شب (Night)", curve(-3f, 1f, 2f, 1f, -3f)),
        EqPreset20("کریستال مستر", curve(2f, 1f, 0.5f, 4.5f, 7f)),
        EqPreset20("استودیو مستر (Hi-Fi)", curve(3f, 1.5f, 0f, 2.5f, 4.5f)),
        EqPreset20("وینیل گرم (Warm)", curve(4f, 3f, 1.5f, -1f, -2.5f)),
        EqPreset20("سنتی و اصیل ایرانی", curve(2f, 1f, 3f, 4f, 3.5f))
    )
}
