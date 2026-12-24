package ir.zamansaz.pro.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.util.Calendar

data class DeviceCalendarEvent(
    val id: Long,
    val title: String,
    val startTimeText: String,
    val durationMin: Int
)

object DeviceCalendarSync {
    fun readTodayEvents(context: Context): List<DeviceCalendarEvent> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val startCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
        }
        val endCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
        }
        val result = mutableListOf<DeviceCalendarEvent>()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END
        )
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
            appendPath(startCal.timeInMillis.toString())
            appendPath(endCal.timeInMillis.toString())
        }.build()

        try {
            context.contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val title = cursor.getString(1) ?: "رویداد تقویم"
                    val begin = cursor.getLong(2)
                    val end = cursor.getLong(3)
                    val c = Calendar.getInstance().apply { timeInMillis = begin }
                    val timeText = "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
                    val dur = ((end - begin) / 60000L).toInt().coerceAtLeast(15)
                    result.add(DeviceCalendarEvent(id, title, timeText, dur))
                }
            }
        } catch (_: Exception) {}
        return result
    }

    fun exportTaskToGoogleCalendar(context: Context, title: String, description: String, durationMin: Int) {
        val startMs = System.currentTimeMillis() + 15 * 60 * 1000L
        val endMs = startMs + durationMin * 60 * 1000L
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, title)
            putExtra(CalendarContract.Events.DESCRIPTION, description)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}
