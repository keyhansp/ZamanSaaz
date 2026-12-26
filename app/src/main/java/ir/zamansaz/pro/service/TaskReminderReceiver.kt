package ir.zamansaz.pro.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import ir.zamansaz.pro.MainActivity
import ir.zamansaz.pro.data.local.AppDatabase
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.widget.ZamanSazWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

class TaskReminderReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TRIGGER = "ir.zamansaz.pro.ACTION_TRIGGER_REMINDER"
        const val ACTION_SNOOZE = "ir.zamansaz.pro.ACTION_SNOOZE_REMINDER"
        const val ACTION_COMPLETE = "ir.zamansaz.pro.ACTION_COMPLETE_REMINDER"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TASK_TITLE = "task_title"
        const val EXTRA_TASK_IFTHEN = "task_ifthen"
        const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
        val title = intent.getStringExtra(EXTRA_TASK_TITLE) ?: "زمان شروع کار فرا رسید!"
        val ifThen = intent.getStringExtra(EXTRA_TASK_IFTHEN) ?: "با یک گام ۲ دقیقه‌ای شروع کن."
        val notifId = if (taskId != 0L) taskId.toInt() else title.hashCode()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (intent.action) {
            ACTION_COMPLETE -> {
                manager.cancel(notifId)
                if (taskId > 0L) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            AppDatabase.getInstance(context).plannerDao().markTaskCompletedById(taskId)
                            ZamanSazWidget.refreshAll(context)
                        } catch (_: Exception) {
                        } finally {
                            pending.finish()
                        }
                    }
                }
                return
            }
            ACTION_SNOOZE -> {
                val mins = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 10)
                manager.cancel(notifId)
                ReminderScheduler.scheduleAfterMinutes(context, taskId, title, ifThen, mins)
                return
            }
        }

        val channelId = "zurvan_exact_alarm_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "یادآور دقیق Zurvan", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                description = "آلارم دقیق کارها با قابلیت انجام مستقیم و Snooze"
            }
            manager.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            context, notifId, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val completePi = PendingIntent.getBroadcast(
            context,
            notifId * 10 + 4,
            Intent(context, TaskReminderReceiver::class.java).apply {
                action = ACTION_COMPLETE
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_TASK_TITLE, title)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun snoozePi(minutes: Int, reqOffset: Int): PendingIntent {
            val snoozeIntent = Intent(context, TaskReminderReceiver::class.java).apply {
                action = ACTION_SNOOZE
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_TASK_TITLE, title)
                putExtra(EXTRA_TASK_IFTHEN, ifThen)
                putExtra(EXTRA_SNOOZE_MINUTES, minutes)
            }
            return PendingIntent.getBroadcast(
                context,
                notifId * 10 + reqOffset,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("🔔 $title")
            .setContentText(ifThen)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .addAction(0, "✓ انجام شد", completePi)
            .addAction(0, "۱۰ دقیقه بعد", snoozePi(10, 1))
            .addAction(0, "۱ ساعت بعد", snoozePi(60, 2))
            .build()

        manager.notify(notifId, notification)
    }
}

/**
 * Automatically reschedules all active Zurvan exact reminders after device reboot or app update.
 */
class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val active = AppDatabase.getInstance(context).plannerDao().getActiveReminderTasks()
                active.forEach { t ->
                    ReminderScheduler.scheduleExactJalali(
                        context = context,
                        taskId = t.id,
                        title = t.title,
                        ifThen = t.ifThen,
                        jalaliDateKey = t.scheduledDateJalali,
                        hhmm = t.scheduledStart,
                        leadMinutes = t.reminderLeadMinutes
                    )
                }
                // Auto-reconnect Zurvan VPN on boot if enabled and permission already granted
                val vpnRepo = ir.zamansaz.pro.vpn.VpnRepository(context)
                if (vpnRepo.loadSettings().autoConnectOnBoot) {
                    ir.zamansaz.pro.vpn.ZurvanVpnService.startLastSavedConfig(context)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}

object ReminderScheduler {
    fun scheduleExactJalali(
        context: Context,
        taskId: Long,
        title: String,
        ifThen: String,
        jalaliDateKey: String,
        hhmm: String,
        leadMinutes: Int = 0
    ): Boolean {
        val parts = hhmm.split(":")
        if (parts.size != 2) return false
        val h = parts[0].toIntOrNull() ?: return false
        val m = parts[1].toIntOrNull() ?: return false

        val cal = Calendar.getInstance()
        if (jalaliDateKey.isNotBlank()) {
            val jDay = JalaliDate.parseKey(jalaliDateKey)
            val (gy, gm, gd) = JalaliDate.jalaliToGregorian(jDay.year, jDay.month, jDay.day)
            cal.set(gy, gm - 1, gd, h, m, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (leadMinutes > 0) cal.add(Calendar.MINUTE, -leadMinutes)
            if (cal.timeInMillis <= System.currentTimeMillis()) return false
        } else {
            cal.set(Calendar.HOUR_OF_DAY, h)
            cal.set(Calendar.MINUTE, m)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (leadMinutes > 0) cal.add(Calendar.MINUTE, -leadMinutes)
            if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return scheduleAtMillis(context, taskId, title, ifThen, cal.timeInMillis)
    }

    fun scheduleDailyTime(context: Context, taskId: Long, title: String, ifThen: String, hhmm: String): Boolean =
        scheduleExactJalali(context, taskId, title, ifThen, "", hhmm, 0)

    fun scheduleAfterMinutes(context: Context, taskId: Long, title: String, ifThen: String, minutes: Int): Boolean {
        val triggerAt = System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L
        return scheduleAtMillis(context, taskId, title, ifThen, triggerAt)
    }

    fun cancelReminder(context: Context, taskId: Long) {
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TRIGGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            taskId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pi)
    }

    private fun scheduleAtMillis(
        context: Context,
        taskId: Long,
        title: String,
        ifThen: String,
        triggerAtMs: Long
    ): Boolean {
        val intent = Intent(context, TaskReminderReceiver::class.java).apply {
            action = TaskReminderReceiver.ACTION_TRIGGER
            putExtra(TaskReminderReceiver.EXTRA_TASK_ID, taskId)
            putExtra(TaskReminderReceiver.EXTRA_TASK_TITLE, title)
            putExtra(TaskReminderReceiver.EXTRA_TASK_IFTHEN, ifThen.ifBlank { "با یک گام ۲ دقیقه‌ای شروع کن!" })
        }
        val pi = PendingIntent.getBroadcast(
            context,
            taskId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
            true
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            true
        }
    }
}
