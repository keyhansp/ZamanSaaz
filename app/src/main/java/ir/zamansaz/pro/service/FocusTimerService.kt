package ir.zamansaz.pro.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import ir.zamansaz.pro.MainActivity
import ir.zamansaz.pro.data.local.AppDatabase
import ir.zamansaz.pro.util.JalaliDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FocusServiceState(
    val modeName: String = "POMODORO",
    val workMinutes: Int = 25,
    val restMinutes: Int = 5,
    val remainingSec: Int = 25 * 60,
    val flowElapsedSec: Int = 0,
    val isRunning: Boolean = false,
    val isWorkPhase: Boolean = true,
    val activeTaskId: Long? = null,
    val activeTaskTitle: String = "",
    val minutesToday: Int = 0,
    val lastCompletionEvent: String? = null
)

/**
 * سرویس پس‌زمینه واقعی تایمر تمرکز زروان (Foreground Service)
 * مقاوم در برابر قفل شدن صفحه و جابه‌جایی بین اپ‌ها + ثبت خودکار زمان واقعی روی تسک در دیتابیس Room
 */
class FocusTimerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tickJob: Job? = null
    private var lastTickElapsedMs: Long = 0L

    companion object {
        private const val CHANNEL_ID = "zurvan_focus_live_channel"
        private const val ALERT_CHANNEL_ID = "zurvan_focus_alert_channel"
        private const val NOTIF_ID = 101
        private const val ALERT_NOTIF_ID = 102

        const val ACTION_START = "ir.zamansaz.pro.FOCUS_START"
        const val ACTION_TOGGLE_PAUSE = "ir.zamansaz.pro.FOCUS_TOGGLE_PAUSE"
        const val ACTION_STOP = "ir.zamansaz.pro.FOCUS_STOP"
        const val ACTION_FINISH_FLOW = "ir.zamansaz.pro.FOCUS_FINISH_FLOW"

        const val EXTRA_MODE_NAME = "mode_name"
        const val EXTRA_WORK_MIN = "work_min"
        const val EXTRA_REST_MIN = "rest_min"
        const val EXTRA_REMAINING_SEC = "remaining_sec"
        const val EXTRA_FLOW_ELAPSED_SEC = "flow_elapsed_sec"
        const val EXTRA_IS_WORK = "is_work"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TASK_TITLE = "task_title"

        private val _state = MutableStateFlow(FocusServiceState())
        val state: StateFlow<FocusServiceState> = _state.asStateFlow()

        fun updateSelection(
            modeName: String,
            workMin: Int,
            restMin: Int,
            taskId: Long?,
            taskTitle: String
        ) {
            val prev = _state.value
            _state.value = prev.copy(
                modeName = modeName,
                workMinutes = workMin,
                restMinutes = restMin,
                isWorkPhase = true,
                remainingSec = if (modeName == "FLOWTIME") 0 else workMin * 60,
                flowElapsedSec = 0,
                isRunning = false,
                activeTaskId = taskId,
                activeTaskTitle = taskTitle,
                lastCompletionEvent = null
            )
        }

        fun clearCompletionEvent() {
            _state.value = _state.value.copy(lastCompletionEvent = null)
        }

        fun loadTodayMinutes(context: Context) {
            val prefs = context.getSharedPreferences("zamansaz_prefs", Context.MODE_PRIVATE)
            val saved = prefs.getInt("focus_min_${JalaliDate.today().key()}", 0)
            _state.value = _state.value.copy(minutesToday = saved)
        }

        fun startOrResume(context: Context) {
            val s = _state.value
            val intent = Intent(context, FocusTimerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MODE_NAME, s.modeName)
                putExtra(EXTRA_WORK_MIN, s.workMinutes)
                putExtra(EXTRA_REST_MIN, s.restMinutes)
                putExtra(EXTRA_REMAINING_SEC, s.remainingSec)
                putExtra(EXTRA_FLOW_ELAPSED_SEC, s.flowElapsedSec)
                putExtra(EXTRA_IS_WORK, s.isWorkPhase)
                putExtra(EXTRA_TASK_ID, s.activeTaskId ?: -1L)
                putExtra(EXTRA_TASK_TITLE, s.activeTaskTitle)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, FocusTimerService::class.java).apply { this.action = action }
            runCatching { context.startService(intent) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        loadTodayMinutes(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val modeName = intent.getStringExtra(EXTRA_MODE_NAME) ?: _state.value.modeName
                val workMin = intent.getIntExtra(EXTRA_WORK_MIN, _state.value.workMinutes)
                val restMin = intent.getIntExtra(EXTRA_REST_MIN, _state.value.restMinutes)
                val remSec = intent.getIntExtra(EXTRA_REMAINING_SEC, _state.value.remainingSec)
                val flowSec = intent.getIntExtra(EXTRA_FLOW_ELAPSED_SEC, _state.value.flowElapsedSec)
                val isWork = intent.getBooleanExtra(EXTRA_IS_WORK, _state.value.isWorkPhase)
                val rawTaskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                val taskId = if (rawTaskId > 0L) rawTaskId else null
                val taskTitle = intent.getStringExtra(EXTRA_TASK_TITLE) ?: _state.value.activeTaskTitle

                _state.value = _state.value.copy(
                    modeName = modeName,
                    workMinutes = workMin,
                    restMinutes = restMin,
                    remainingSec = remSec,
                    flowElapsedSec = flowSec,
                    isWorkPhase = isWork,
                    activeTaskId = taskId,
                    activeTaskTitle = taskTitle,
                    isRunning = true,
                    lastCompletionEvent = null
                )
                startForeground(NOTIF_ID, buildLiveNotification(_state.value))
                startTicker()
            }

            ACTION_TOGGLE_PAUSE -> {
                val cur = _state.value
                if (cur.isRunning) {
                    tickJob?.cancel()
                    _state.value = cur.copy(isRunning = false)
                    updateLiveNotification(_state.value)
                } else {
                    _state.value = cur.copy(isRunning = true)
                    startForeground(NOTIF_ID, buildLiveNotification(_state.value))
                    startTicker()
                }
            }

            ACTION_FINISH_FLOW -> {
                tickJob?.cancel()
                val cur = _state.value
                val earnedMin = (cur.flowElapsedSec / 60).coerceAtLeast(1)
                val restMin = (earnedMin / 5).coerceIn(3, 25)
                recordEarnedFocus(cur.activeTaskId, earnedMin)
                _state.value = cur.copy(
                    isRunning = false,
                    isWorkPhase = false,
                    remainingSec = restMin * 60,
                    flowElapsedSec = 0,
                    minutesToday = cur.minutesToday + earnedMin,
                    lastCompletionEvent = "🌊 ${JalaliDate.toPersianDigits(earnedMin)} دقیقه جریان آزاد روی کار ثبت شد — ${JalaliDate.toPersianDigits(restMin)} دقیقه استراحت آماده است!"
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }

            ACTION_STOP -> {
                tickJob?.cancel()
                val cur = _state.value
                _state.value = cur.copy(
                    isRunning = false,
                    flowElapsedSec = 0,
                    remainingSec = if (cur.modeName == "FLOWTIME" && cur.isWorkPhase) 0 else (if (cur.isWorkPhase) cur.workMinutes else cur.restMinutes) * 60
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun startTicker() {
        tickJob?.cancel()
        lastTickElapsedMs = SystemClock.elapsedRealtime()
        tickJob = scope.launch {
            while (isActive && _state.value.isRunning) {
                delay(1000L)
                val nowMs = SystemClock.elapsedRealtime()
                val deltaSec = ((nowMs - lastTickElapsedMs) / 1000L).toInt().coerceAtLeast(1)
                lastTickElapsedMs = nowMs

                val cur = _state.value
                if (!cur.isRunning) break

                if (cur.modeName == "FLOWTIME" && cur.isWorkPhase) {
                    val next = cur.copy(flowElapsedSec = cur.flowElapsedSec + deltaSec)
                    _state.value = next
                    updateLiveNotification(next)
                } else {
                    val nextRem = (cur.remainingSec - deltaSec).coerceAtLeast(0)
                    if (nextRem > 0) {
                        val next = cur.copy(remainingSec = nextRem)
                        _state.value = next
                        updateLiveNotification(next)
                    } else {
                        handlePhaseFinished(cur)
                        break
                    }
                }
            }
        }
    }

    private fun handlePhaseFinished(st: FocusServiceState) {
        if (st.isWorkPhase) {
            val earned = st.workMinutes.coerceAtLeast(1)
            recordEarnedFocus(st.activeTaskId, earned)
            val msg = "🌿 ${JalaliDate.toPersianDigits(earned)} دقیقه تمرکز ثبت شد! وقت استراحت کوتاه است."
            _state.value = st.copy(
                isRunning = false,
                isWorkPhase = false,
                remainingSec = st.restMinutes * 60,
                minutesToday = st.minutesToday + earned,
                lastCompletionEvent = msg
            )
            postCompletionAlert("پایان جلسه تمرکز Zurvan", msg)
        } else {
            val msg = "⚡ استراحت تمام شد؛ آماده دور بعدی تمرکز هستی!"
            _state.value = st.copy(
                isRunning = false,
                isWorkPhase = true,
                remainingSec = if (st.modeName == "FLOWTIME") 0 else st.workMinutes * 60,
                lastCompletionEvent = msg
            )
            postCompletionAlert("پایان استراحت Zurvan", msg)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun recordEarnedFocus(taskId: Long?, earnedMinutes: Int) {
        val prefs = applicationContext.getSharedPreferences("zamansaz_prefs", Context.MODE_PRIVATE)
        val key = "focus_min_${JalaliDate.today().key()}"
        val updated = prefs.getInt(key, 0) + earnedMinutes
        prefs.edit().putInt(key, updated).apply()

        if (taskId != null && taskId > 0L) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    AppDatabase.getInstance(applicationContext)
                        .plannerDao()
                        .addActualMinutes(taskId, earnedMinutes)
                }
            }
        }
    }

    private fun formatClock(totalSec: Int): String {
        val m = totalSec / 60
        val s = totalSec % 60
        return "%02d:%02d".format(m, s)
    }

    private fun buildLiveNotification(st: FocusServiceState) = run {
        val clock = if (st.modeName == "FLOWTIME" && st.isWorkPhase) formatClock(st.flowElapsedSec) else formatClock(st.remainingSec)
        val phaseLabel = if (st.isWorkPhase) "تمرکز" else "استراحت"
        val titleText = if (st.activeTaskTitle.isNotBlank()) "$phaseLabel: ${st.activeTaskTitle}" else "اتاق تمرکز Zurvan ($phaseLabel)"
        val statusText = "${JalaliDate.toPersianDigits(clock)} • ${if (st.isRunning) "در حال اجرا" else "متوقف شده"}"

        val openIntent = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, 3)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pausePi = PendingIntent.getService(
            this, 11,
            Intent(this, FocusTimerService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopPi = PendingIntent.getService(
            this, 12,
            Intent(this, FocusTimerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(titleText)
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentIntent(openIntent)
            .setOngoing(st.isRunning)
            .setOnlyAlertOnce(true)
            .addAction(0, if (st.isRunning) "⏸ توقف" else "▶ ادامه", pausePi)
            .addAction(0, "⏹ پایان", stopPi)
            .build()
    }

    private fun updateLiveNotification(st: FocusServiceState) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildLiveNotification(st))
    }

    private fun postCompletionAlert(title: String, body: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val openIntent = PendingIntent.getActivity(
            this, 15,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_TAB, 3)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(ALERT_NOTIF_ID, n)
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "تایمر زنده تمرکز Zurvan", NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL_ID, "اعلان پایان تمرکز Zurvan", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    override fun onDestroy() {
        tickJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
