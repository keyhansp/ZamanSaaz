package ir.zamansaz.pro.video

import android.net.Uri
import java.nio.charset.Charset

data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val folderName: String,
    val folderPath: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "video/mp4",
    val dateAddedSec: Long = 0L
) {
    val resolutionBadge: String
        get() = when {
            height >= 2100 || width >= 3800 -> "4K UHD"
            height >= 1000 || width >= 1900 -> "1080p FHD"
            height >= 700 || width >= 1200 -> "720p HD"
            height > 0 -> "${height}p"
            else -> "HD"
        }

    val formatBadge: String
        get() = when {
            mimeType.contains("matroska", true) || title.endsWith(".mkv", true) -> "MKV"
            mimeType.contains("webm", true) -> "WebM"
            mimeType.contains("avi", true) || mimeType.contains("x-msvideo", true) -> "AVI"
            mimeType.contains("mp2t", true) -> "TS"
            mimeType.contains("quicktime", true) -> "MOV"
            mimeType.contains("x-flv", true) -> "FLV"
            else -> "MP4"
        }
}

enum class VideoSortOrder(val label: String) {
    DATE_ADDED("Newest"),
    TITLE("Title"),
    DURATION("Duration"),
    SIZE("File Size"),
    FOLDER("Folder"),
    RESOLUTION("Resolution")
}

enum class VideoAspectMode(val label: String) {
    FIT("Fit"),
    ZOOM("Zoom / Crop"),
    FILL("Stretch"),
    RATIO_16_9("16:9 Cinema"),
    RATIO_4_3("4:3 Classic")
}

data class VideoBookmark(
    val id: Long = System.currentTimeMillis(),
    val positionMs: Long,
    val note: String
)

data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleFileParser {
    private val srtTimeRegex = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})""")
    private val assDialogueRegex = Regex("""Dialogue:\s*\d+,(\d+):(\d{2}):(\d{2})\.(\d{2}),(\d+):(\d{2}):(\d{2})\.(\d{2}),[^,]*,[^,]*,\d+,\d+,\d+,[^,]*,(.*)""")
    private val htmlTagRegex = Regex("""<[^>]+>|\{\\[^}]+\}""")

    /**
     * Auto-detects UTF-8 vs Persian Windows-1256 encoding so Persian SRT subtitles never render mojibake!
     */
    fun decodeBytesSmart(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        val replacementCount = utf8.count { it == '\uFFFD' }
        return if (replacementCount > 2) {
            try {
                String(bytes, Charset.forName("windows-1256"))
            } catch (_: Exception) {
                utf8
            }
        } else {
            utf8.removePrefix("\uFEFF")
        }
    }

    fun parse(rawText: String): List<SubtitleCue> {
        if (rawText.isBlank()) return emptyList()
        val cues = mutableListOf<SubtitleCue>()
        val lines = rawText.replace("\r\n", "\n").replace("\r", "\n").lines()

        // Check ASS/SSA format first
        var foundAss = false
        lines.forEach { line ->
            val m = assDialogueRegex.find(line)
            if (m != null) {
                foundAss = true
                val start = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4] + "0")
                val end = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8] + "0")
                val text = m.groupValues[9].replace("\\N", "\n").replace("\\n", "\n").replace(htmlTagRegex, "").trim()
                if (text.isNotBlank()) cues.add(SubtitleCue(start, end, text))
            }
        }
        if (foundAss) return cues.sortedBy { it.startMs }

        // Parse SRT / WebVTT
        var i = 0
        while (i < lines.size) {
            val m = srtTimeRegex.find(lines[i])
            if (m != null) {
                val start = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4].padEnd(3, '0'))
                val end = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8].padEnd(3, '0'))
                val sb = StringBuilder()
                i++
                while (i < lines.size && lines[i].isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(lines[i].replace(htmlTagRegex, "").trim())
                    i++
                }
                val txt = sb.toString().trim()
                if (txt.isNotBlank()) cues.add(SubtitleCue(start, end, txt))
            }
            i++
        }
        return cues.sortedBy { it.startMs }
    }

    private fun toMs(h: String, m: String, s: String, ms: String): Long {
        val hh = h.toLongOrNull() ?: 0L
        val mm = m.toLongOrNull() ?: 0L
        val ss = s.toLongOrNull() ?: 0L
        val mss = ms.take(3).toLongOrNull() ?: 0L
        return ((hh * 3600L + mm * 60L + ss) * 1000L) + mss
    }
}
