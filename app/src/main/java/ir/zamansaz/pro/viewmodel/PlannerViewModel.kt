package ir.zamansaz.pro.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.zamansaz.pro.data.local.AppDatabase
import ir.zamansaz.pro.data.model.*
import ir.zamansaz.pro.service.DigitalWellbeingSnapshot
import ir.zamansaz.pro.service.DigitalWellbeingTracker
import ir.zamansaz.pro.service.DndFocusController
import ir.zamansaz.pro.service.FocusNoisePlayer
import ir.zamansaz.pro.service.FocusSoundMode
import ir.zamansaz.pro.service.FocusTimerService
import ir.zamansaz.pro.service.ReminderScheduler
import ir.zamansaz.pro.util.BackupManager
import ir.zamansaz.pro.util.BackupPayload
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.util.JalaliDay
import ir.zamansaz.pro.util.LocalAutoBackupInfo
import ir.zamansaz.pro.util.PersianNlpParser
import ir.zamansaz.pro.util.SmartScheduler
import ir.zamansaz.pro.widget.ZamanSazWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Calendar

enum class FocusMode(val label: String, val workMinutes: Int, val restMinutes: Int) {
    MICRO("شروع ۲ دقیقه‌ای", 2, 1),
    POMODORO("پومودورو ۲۵/۵", 25, 5),
    DEEP("کار عمیق ۵۰/۱۰", 50, 10),
    ULTRADIAN("اولترادین ۹۰/۲۰", 90, 20),
    FLOWTIME("جریان آزاد (Flowtime)", 0, 5)
}

data class TimerUiState(
    val mode: FocusMode = FocusMode.POMODORO,
    val remainingSec: Int = 25 * 60,
    val flowElapsedSec: Int = 0,
    val isRunning: Boolean = false,
    val isWorkPhase: Boolean = true,
    val activeTaskId: Long? = null,
    val minutesToday: Int = 0
)

object FranklinVirtues {
    val list = listOf(
        "اعتدال (خوردن به اندازه)",
        "سکوت (پرهیز از حرف بیهوده)",
        "نظم (هر کار در زمان خودش)",
        "قاطعیت (عمل بی‌وقفه به تصمیم)",
        "صرفه‌جویی (پرهیز از اسراف)",
        "سخت‌کوشی (حذف کارهای بیهوده)",
        "صداقت (اندیشه و گفتار درست)",
        "عدالت (ادای وظیفه و بی‌آزاری)",
        "میانه‌روی (دوری از افراط)",
        "پاکیزگی (آراستگی جسم و محیط)",
        "آرامش (بی‌اعتنایی به حواشی)",
        "خویشتن‌داری (تسلط بر نفس)",
        "فروتنی (یادگیری مستمر)"
    )
}

class PlannerViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getInstance(application).plannerDao()
    private val prefs = application.getSharedPreferences("zamansaz_prefs", Context.MODE_PRIVATE)

    val projects: StateFlow<List<ProjectEntity>> = dao.observeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val templates: StateFlow<List<TaskTemplateEntity>> = dao.observeTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasks: StateFlow<List<TaskEntity>> = dao.observeTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val okrGoals: StateFlow<List<OkrGoalEntity>> = dao.observeOkrGoals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val avoidItems: StateFlow<List<AvoidItemEntity>> = dao.observeAvoidItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val habits: StateFlow<List<HabitEntity>> = dao.observeHabits()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val woops: StateFlow<List<WoopGoalEntity>> = dao.observeWoops()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preMortems: StateFlow<List<PreMortemEntity>> = dao.observePreMortems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val kptRetros: StateFlow<List<KptRetroEntity>> = dao.observeKptRetros()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val energyLogs: StateFlow<List<EnergyLogEntity>> = dao.observeEnergyLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val distractions: StateFlow<List<DistractionEntity>> = dao.observeDistractions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val shutdownLogs: StateFlow<List<ShutdownLogEntity>> = dao.observeShutdownLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedDate = MutableStateFlow(JalaliDate.today())
    val selectedDate: StateFlow<JalaliDay> = _selectedDate.asStateFlow()

    private val _wellbeing = MutableStateFlow(DigitalWellbeingSnapshot(hasPermission = false))
    val wellbeing: StateFlow<DigitalWellbeingSnapshot> = _wellbeing.asStateFlow()

    private val _soundMode = MutableStateFlow(FocusSoundMode.OFF)
    val soundMode: StateFlow<FocusSoundMode> = _soundMode.asStateFlow()

    private val _darkTheme = MutableStateFlow(prefs.getBoolean("dark", true))
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean("dynamic", false))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    private val _biometricEnabled = MutableStateFlow(prefs.getBoolean("biometric", false))
    val biometricEnabled: StateFlow<Boolean> = _biometricEnabled.asStateFlow()

    private val _autoDndEnabled = MutableStateFlow(prefs.getBoolean("auto_dnd", false))
    val autoDndEnabled: StateFlow<Boolean> = _autoDndEnabled.asStateFlow()

    private val _calmMode = MutableStateFlow(prefs.getBoolean("calm_mode_v11", true))
    val calmMode: StateFlow<Boolean> = _calmMode.asStateFlow()

    private val _autoBackups = MutableStateFlow<List<LocalAutoBackupInfo>>(emptyList())
    val autoBackups: StateFlow<List<LocalAutoBackupInfo>> = _autoBackups.asStateFlow()

    // Jack Dorsey & Elon Musk Day Theming (Saturday=0 .. Friday=6)
    private val defaultDayThemes = listOf(
        "استراتژی و برنامه‌ریزی هفته",
        "کار عمیق و ساخت محصول/پروژه",
        "یادگیری و ارتقای مهارت",
        "ارتباطات، جلسات و همکاری",
        "تکمیل کارهای نیمه‌تمام و اجرا",
        "بازنگری، نظم و کارهای شخصی",
        "استراحت، مطالعه آزاد و بازیابی"
    )
    private val _dayThemes = MutableStateFlow(
        List(7) { idx -> prefs.getString("day_theme_$idx", defaultDayThemes[idx]) ?: defaultDayThemes[idx] }
    )
    val dayThemes: StateFlow<List<String>> = _dayThemes.asStateFlow()

    // Benjamin Franklin Morning Intention + 13 Virtues Weekly Grid
    private val _morningIntention = MutableStateFlow(
        prefs.getString("franklin_morning_${JalaliDate.today().key()}", "") ?: ""
    )
    val morningIntention: StateFlow<String> = _morningIntention.asStateFlow()

    private val _franklinVirtueIdx = MutableStateFlow(prefs.getInt("franklin_virtue_idx", 2))
    val franklinVirtueIdx: StateFlow<Int> = _franklinVirtueIdx.asStateFlow()

    private val _franklinWeekChecks = MutableStateFlow(
        List(7) { idx -> prefs.getBoolean("franklin_day_$idx", false) }
    )
    val franklinWeekChecks: StateFlow<List<Boolean>> = _franklinWeekChecks.asStateFlow()

    private val _chronotype = MutableStateFlow(Chronotype.THIRDBIRD)
    val chronotype: StateFlow<Chronotype> = _chronotype.asStateFlow()

    private val _workHours = MutableStateFlow(8)
    val workHours: StateFlow<Int> = _workHours.asStateFlow()

    private val _wheelScores = MutableStateFlow(
        linkedMapOf(
            "کار و تحصیل" to 5, "سلامت" to 5, "مالی" to 5, "روابط" to 5,
            "رشد فردی" to 5, "تفریح" to 5, "آرامش ذهن" to 5, "نظم محیط" to 5
        )
    )
    val wheelScores: StateFlow<Map<String, Int>> = _wheelScores.asStateFlow()

    private val _timerState = MutableStateFlow(TimerUiState())
    val timerState: StateFlow<TimerUiState> = _timerState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _undoTask = MutableStateFlow<TaskEntity?>(null)
    val undoTask: StateFlow<TaskEntity?> = _undoTask.asStateFlow()

    private fun refreshWidget() {
        viewModelScope.launch { ZamanSazWidget.refreshAll(getApplication()) }
    }

    fun undoLastTask() = viewModelScope.launch {
        val prev = _undoTask.value ?: return@launch
        dao.upsertTask(prev)
        _undoTask.value = null
        refreshWidget()
        _statusMessage.value = "↩️ کار «${prev.title}» بازگردانی شد"
    }

    fun clearUndo() { _undoTask.value = null }

    init {
        refreshDigitalWellbeing()
        FocusTimerService.loadTodayMinutes(application)
        // Observe live Foreground FocusTimerService state
        viewModelScope.launch {
            FocusTimerService.state.collect { fs ->
                val mode = FocusMode.entries.find { it.name == fs.modeName } ?: FocusMode.POMODORO
                _timerState.value = TimerUiState(
                    mode = mode,
                    remainingSec = fs.remainingSec,
                    flowElapsedSec = fs.flowElapsedSec,
                    isRunning = fs.isRunning,
                    isWorkPhase = fs.isWorkPhase,
                    activeTaskId = fs.activeTaskId,
                    minutesToday = fs.minutesToday
                )
                if (!fs.isRunning && _autoDndEnabled.value) {
                    DndFocusController.restoreNormalMode(getApplication())
                }
                fs.lastCompletionEvent?.let { msg ->
                    _statusMessage.value = msg
                    FocusTimerService.clearCompletionEvent()
                }
            }
        }
        // Auto-rotating daily local backup once per Jalali day
        viewModelScope.launch(Dispatchers.IO) {
            refreshAutoBackupsList()
            val todayKey = JalaliDate.today().key()
            val lastAuto = prefs.getString("last_auto_backup_day", "")
            if (lastAuto != todayKey) {
                // Wait briefly for initial DB flows to emit if data exists
                kotlinx.coroutines.delay(2000)
                if (tasks.value.isNotEmpty() || projects.value.isNotEmpty() || habits.value.isNotEmpty()) {
                    val ok = BackupManager.writeAutoSnapshot(getApplication(), buildBackupJson())
                    if (ok) {
                        prefs.edit().putString("last_auto_backup_day", todayKey).apply()
                        refreshAutoBackupsList()
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        FocusNoisePlayer.stop()
    }

    fun refreshAutoBackupsList() {
        _autoBackups.value = BackupManager.listAutoSnapshots(getApplication())
    }

    fun triggerManualLocalSnapshot() = viewModelScope.launch(Dispatchers.IO) {
        val ok = BackupManager.writeAutoSnapshot(getApplication(), buildBackupJson())
        if (ok) {
            prefs.edit().putString("last_auto_backup_day", JalaliDate.today().key()).apply()
            refreshAutoBackupsList()
            _statusMessage.value = "💾 نسخه پشتیبان خودکار امروز در حافظه گوشی ذخیره شد"
        } else {
            _statusMessage.value = "خطا در ذخیره پشتیبان خودکار"
        }
    }

    fun restoreAutoBackup(filePath: String) = viewModelScope.launch {
        val raw = BackupManager.readAutoSnapshot(filePath)
        if (raw.isNullOrBlank()) {
            _statusMessage.value = "فایل پشتیبان یافت نشد"
        } else {
            restoreFromBackupJson(raw)
        }
    }

    fun todayPersianWeekdayIndex(): Int = when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
        Calendar.SATURDAY -> 0
        Calendar.SUNDAY -> 1
        Calendar.MONDAY -> 2
        Calendar.TUESDAY -> 3
        Calendar.WEDNESDAY -> 4
        Calendar.THURSDAY -> 5
        else -> 6
    }

    fun updateDayTheme(dayIndex: Int, themeText: String) {
        if (dayIndex !in 0..6) return
        val copy = _dayThemes.value.toMutableList()
        copy[dayIndex] = themeText.trim()
        _dayThemes.value = copy
        prefs.edit().putString("day_theme_$dayIndex", themeText.trim()).apply()
    }

    fun saveMorningIntention(text: String) {
        val clean = text.trim()
        _morningIntention.value = clean
        prefs.edit().putString("franklin_morning_${JalaliDate.today().key()}", clean).apply()
        _statusMessage.value = "🌅 نیت صبحگاهی فرانکلین ثبت شد"
    }

    fun selectFranklinVirtue(index: Int) {
        val safe = index.coerceIn(0, FranklinVirtues.list.lastIndex)
        _franklinVirtueIdx.value = safe
        prefs.edit().putInt("franklin_virtue_idx", safe).apply()
    }

    fun toggleFranklinDayCheck(dayIdx: Int) {
        if (dayIdx !in 0..6) return
        val copy = _franklinWeekChecks.value.toMutableList()
        copy[dayIdx] = !copy[dayIdx]
        _franklinWeekChecks.value = copy
        prefs.edit().putBoolean("franklin_day_$dayIdx", copy[dayIdx]).apply()
    }

    fun addAvoidItem(title: String, reason: String = "تا پایان ۵ هدف اصلی ممنوع") = viewModelScope.launch {
        if (title.isBlank()) return@launch
        dao.insertAvoidItem(AvoidItemEntity(title = title.trim(), reason = reason.ifBlank { "تا پایان ۵ هدف اصلی ممنوع" }.trim()))
        _statusMessage.value = "⛔ در لیست ممنوعه ۵/۲۵ قفل شد"
    }

    fun deleteAvoidItem(item: AvoidItemEntity) = viewModelScope.launch { dao.deleteAvoidItem(item) }

    fun selectJalaliDate(day: JalaliDay) { _selectedDate.value = day }

    fun refreshDigitalWellbeing() {
        _wellbeing.value = DigitalWellbeingTracker.readTodaySnapshot(getApplication())
    }

    fun setSoundMode(mode: FocusSoundMode) {
        _soundMode.value = mode
        FocusNoisePlayer.setMode(mode)
    }

    fun scheduleAlarmForTask(task: TaskEntity) {
        val time = task.scheduledStart.ifBlank { "09:00" }
        val ok = ReminderScheduler.scheduleExactJalali(getApplication(), task.id, task.title, task.ifThen, task.scheduledDateJalali, time, task.reminderLeadMinutes)
        _statusMessage.value = if (ok) "🔔 یادآور دقیق برای ساعت ${JalaliDate.toPersianDigits(time)} تنظیم شد" else "تنظیم یادآور ناموفق بود"
    }

    fun clearStatusMessage() { _statusMessage.value = null }

    fun captureSharedText(sharedText: String) {
        val clean = sharedText.trim()
        if (clean.isBlank()) return
        val lines = clean.lines().filter { it.isNotBlank() }
        val titleLine = lines.firstOrNull()?.take(120) ?: clean.take(120)
        val extraNotes = if (lines.size > 1) lines.drop(1).joinToString("\n") else if (clean.length > 120) clean else ""
        addQuickTask(
            rawInput = titleLine,
            toInbox = true,
            notes = extraNotes
        )
        _statusMessage.value = "📥 متن اشتراک‌گذاری‌شده به اینباکس Zurvan اضافه شد"
    }

    fun quickAddNaturalLanguage(
        rawInput: String,
        ifThen: String = "",
        microStep: String = "",
        temptationBundle: String = "",
        recurrence: RecurrenceType = RecurrenceType.NONE,
        targetDateKey: String = JalaliDate.today().key()
    ) {
        if (rawInput.isBlank()) return
        val parsed = PersianNlpParser.parse(rawInput)
        val finalDate = parsed.targetDateKey ?: targetDateKey
        val finalRecurrence = if (parsed.recurrence != RecurrenceType.NONE) parsed.recurrence else recurrence
        val timeStr = if (parsed.startHour != null) {
            "${parsed.startHour.toString().padStart(2, '0')}:${(parsed.startMinute ?: 0).toString().padStart(2, '0')}"
        } else ""
        viewModelScope.launch {
            val id = dao.upsertTask(
                TaskEntity(
                    title = parsed.title,
                    quadrant = parsed.quadrant,
                    category = parsed.category,
                    estMinutes = parsed.durationMinutes,
                    isMIT = parsed.isMIT && tasks.value.count { it.isMIT } < 3,
                    scheduledDateJalali = finalDate,
                    scheduledStart = timeStr,
                    ifThen = ifThen.trim(),
                    microStep = microStep.trim(),
                    temptationBundle = temptationBundle.trim(),
                    recurrenceRule = finalRecurrence.code,
                    tags = parsed.tags,
                    reminderEnabled = timeStr.isNotBlank()
                )
            )
            if (timeStr.isNotBlank()) {
                ReminderScheduler.scheduleExactJalali(getApplication(), id, parsed.title, ifThen, finalDate, timeStr, 0)
            }
            refreshWidget()
            _statusMessage.value = "✅ «${parsed.title}» ثبت شد"
        }
    }

    fun updateTask(updated: TaskEntity) = viewModelScope.launch {
        dao.upsertTask(updated)
        if (updated.reminderEnabled && updated.scheduledStart.isNotBlank()) {
            ReminderScheduler.scheduleExactJalali(
                getApplication(), updated.id, updated.title, updated.ifThen,
                updated.scheduledDateJalali, updated.scheduledStart, updated.reminderLeadMinutes
            )
        } else {
            ReminderScheduler.cancelReminder(getApplication(), updated.id)
        }
        refreshWidget()
        _statusMessage.value = "✏️ تغییرات کار ذخیره شد"
    }

    fun moveTaskOrder(orderedList: List<TaskEntity>, fromIndex: Int, toIndex: Int) = viewModelScope.launch {
        if (fromIndex !in orderedList.indices || toIndex !in orderedList.indices || fromIndex == toIndex) return@launch
        val mutable = orderedList.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val reindexed = mutable.mapIndexed { idx, t -> t.copy(sortOrder = idx + 1) }
        dao.updateTasks(reindexed)
        refreshWidget()
    }

    fun addSubtask(task: TaskEntity, title: String) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        val list = parseSubtasks(task.subtasksRaw) + SubtaskItem(title.trim(), false)
        dao.upsertTask(task.copy(subtasksRaw = encodeSubtasks(list)))
    }

    fun toggleSubtask(task: TaskEntity, index: Int) = viewModelScope.launch {
        val list = parseSubtasks(task.subtasksRaw).toMutableList()
        if (index in list.indices) {
            list[index] = list[index].copy(done = !list[index].done)
            dao.upsertTask(task.copy(subtasksRaw = encodeSubtasks(list)))
        }
    }

    fun startTaskWorkTimer(task: TaskEntity) = viewModelScope.launch {
        if (task.workStartedAtMs > 0L) return@launch
        dao.upsertTask(task.copy(workStartedAtMs = System.currentTimeMillis(), inProgress = true, completed = false))
        _statusMessage.value = "▶️ شروع زمان‌سنج برای «${task.title}»"
    }

    fun finishTaskWorkTimer(task: TaskEntity) = viewModelScope.launch {
        val elapsedMin = if (task.workStartedAtMs > 0L) {
            ((System.currentTimeMillis() - task.workStartedAtMs) / 60_000L).toInt().coerceAtLeast(1)
        } else 0
        val newActual = task.actualMinutes + elapsedMin
        _undoTask.value = task
        val updated = task.copy(
            completed = true,
            inProgress = false,
            workStartedAtMs = 0L,
            actualMinutes = newActual
        )
        dao.upsertTask(updated)
        ReminderScheduler.cancelReminder(getApplication(), task.id)
        refreshWidget()
        _statusMessage.value = "✅ پایان کار • ${JalaliDate.toPersianDigits(elapsedMin)} دقیقه ثبت شد (کل: ${JalaliDate.toPersianDigits(newActual)} دقیقه)"
        if (task.recurrenceRule != RecurrenceType.NONE.code) {
            scheduleNextRecurrenceIfNeeded(updated)
        }
    }

    private suspend fun scheduleNextRecurrenceIfNeeded(task: TaskEntity) {
        val baseDay = if (task.scheduledDateJalali.isNotBlank()) {
            JalaliDate.parseKey(task.scheduledDateJalali)
        } else JalaliDate.today()

        val spacedIntervals = intArrayOf(1, 3, 7, 14, 30)
        val (offsetDays, nextStage) = when (task.recurrenceRule) {
            RecurrenceType.DAILY.code -> 1 to 0
            RecurrenceType.WEEKDAYS.code -> {
                val dow = JalaliDate.dayOfWeekIndex(baseDay)
                val jump = when (dow) {
                    4 -> 3
                    5 -> 2
                    else -> 1
                }
                jump to 0
            }
            RecurrenceType.WEEKLY.code -> 7 to 0
            RecurrenceType.MONTHLY.code -> JalaliDate.daysInMonth(baseDay.year, baseDay.month) to 0
            RecurrenceType.AFTER_3_DAYS.code -> 3 to 0
            RecurrenceType.AFTER_7_DAYS.code -> 7 to 0
            RecurrenceType.SPACED.code -> {
                val idx = task.srStage.coerceIn(0, spacedIntervals.lastIndex)
                spacedIntervals[idx] to (idx + 1).coerceAtMost(spacedIntervals.lastIndex)
            }
            else -> 0 to 0
        }
        if (offsetDays > 0) {
            val nextDay = JalaliDate.addDays(baseDay, offsetDays)
            dao.upsertTask(
                task.copy(
                    id = 0,
                    completed = false,
                    inProgress = false,
                    workStartedAtMs = 0L,
                    actualMinutes = 0,
                    scheduledDateJalali = nextDay.key(),
                    srStage = nextStage,
                    createdAt = System.currentTimeMillis()
                )
            )
            _statusMessage.value = "🔁 نوبت بعدی برای ${JalaliDate.formatDay(nextDay)} (فاصله ${JalaliDate.toPersianDigits(offsetDays)} روزه) زمان‌بندی شد"
        }
    }

    fun toggleTaskComplete(task: TaskEntity) = viewModelScope.launch {
        _undoTask.value = task
        val nowCompleted = !task.completed
        val addedMin = if (nowCompleted && task.workStartedAtMs > 0L) {
            ((System.currentTimeMillis() - task.workStartedAtMs) / 60_000L).toInt().coerceAtLeast(1)
        } else 0
        dao.upsertTask(
            task.copy(
                completed = nowCompleted,
                inProgress = false,
                workStartedAtMs = 0L,
                actualMinutes = task.actualMinutes + addedMin
            )
        )
        if (nowCompleted) ReminderScheduler.cancelReminder(getApplication(), task.id)
        refreshWidget()
        if (nowCompleted && task.recurrenceRule != RecurrenceType.NONE.code) {
            val baseDay = if (task.scheduledDateJalali.isNotBlank()) {
                JalaliDate.parseKey(task.scheduledDateJalali)
            } else JalaliDate.today()

            val spacedIntervals = intArrayOf(1, 3, 7, 14, 30)
            val (offsetDays, nextStage) = when (task.recurrenceRule) {
                RecurrenceType.DAILY.code -> 1 to 0
                RecurrenceType.WEEKDAYS.code -> {
                    val dow = JalaliDate.dayOfWeekIndex(baseDay)
                    val jump = when (dow) {
                        4 -> 3 // Wed -> Sat
                        5 -> 2 // Thu -> Sat
                        else -> 1
                    }
                    jump to 0
                }
                RecurrenceType.WEEKLY.code -> 7 to 0
                RecurrenceType.MONTHLY.code -> JalaliDate.daysInMonth(baseDay.year, baseDay.month) to 0
                RecurrenceType.AFTER_3_DAYS.code -> 3 to 0
                RecurrenceType.AFTER_7_DAYS.code -> 7 to 0
                RecurrenceType.SPACED.code -> {
                    val idx = task.srStage.coerceIn(0, spacedIntervals.lastIndex)
                    spacedIntervals[idx] to (idx + 1).coerceAtMost(spacedIntervals.lastIndex)
                }
                else -> 0 to 0
            }
            if (offsetDays > 0) {
                val nextDay = JalaliDate.addDays(baseDay, offsetDays)
                dao.upsertTask(
                    task.copy(
                        id = 0,
                        completed = false,
                        inProgress = false,
                        actualMinutes = 0,
                        scheduledDateJalali = nextDay.key(),
                        srStage = nextStage,
                        createdAt = System.currentTimeMillis()
                    )
                )
                _statusMessage.value = "🔁 نوبت بعدی برای ${JalaliDate.formatDay(nextDay)} (فاصله ${JalaliDate.toPersianDigits(offsetDays)} روزه) زمان‌بندی شد"
            }
        }
    }

    fun toggleTaskMit(task: TaskEntity) = viewModelScope.launch {
        if (!task.isMIT && tasks.value.count { it.isMIT } >= 3) {
            _statusMessage.value = "حداکثر ۳ قورباغه روز مجاز است تا تمرکز حفظ شود"
            return@launch
        }
        dao.upsertTask(task.copy(isMIT = !task.isMIT))
    }

    fun toggleTaskWip(task: TaskEntity) = viewModelScope.launch {
        if (!task.inProgress && tasks.value.count { it.inProgress && !it.completed } >= 3) {
            _statusMessage.value = "سقف WIP کانبان (۳ کار هم‌زمان) پر است؛ اول یکی را تمام کنید"
            return@launch
        }
        dao.upsertTask(task.copy(inProgress = !task.inProgress))
    }

    fun deleteTask(task: TaskEntity) = viewModelScope.launch {
        _undoTask.value = task
        ReminderScheduler.cancelReminder(getApplication(), task.id)
        dao.deleteTask(task)
        refreshWidget()
        _statusMessage.value = "🗑️ «${task.title}» حذف شد"
    }

    // ═══ Templates (Reusable Multi-Step Checklists) ═══
    fun addTemplate(name: String, estMinutes: Int, subtaskLines: String, tags: String = "") = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val items = subtaskLines.lines().map { it.trim() }.filter { it.isNotBlank() }.map { SubtaskItem(it, false) }
        dao.upsertTemplate(
            TaskTemplateEntity(
                name = name.trim(),
                estMinutes = estMinutes.coerceIn(5, 360),
                subtasksRaw = encodeSubtasks(items),
                tags = tags.trim()
            )
        )
        _statusMessage.value = "📋 قالب «${name.trim()}» ذخیره شد"
    }

    fun deleteTemplate(template: TaskTemplateEntity) = viewModelScope.launch {
        dao.deleteTemplate(template)
        _statusMessage.value = "قالب حذف شد"
    }

    fun applyTemplateToDate(template: TaskTemplateEntity, targetDateKey: String = JalaliDate.today().key()) = viewModelScope.launch {
        dao.upsertTask(
            TaskEntity(
                title = template.name,
                category = template.category,
                estMinutes = template.estMinutes,
                subtasksRaw = template.subtasksRaw,
                tags = template.tags,
                scheduledDateJalali = targetDateKey,
                isInbox = false
            )
        )
        refreshWidget()
        _statusMessage.value = "📋 چک‌لیست «${template.name}» به برنامه اضافه شد"
    }

    fun runSmartAutoSchedule() = viewModelScope.launch {
        val todayKey = JalaliDate.today().key()
        val updated = SmartScheduler.autoSchedule(tasks.value, _chronotype.value, _workHours.value)
            .map { if (it.scheduledStart.isNotBlank() && it.scheduledDateJalali.isBlank()) it.copy(scheduledDateJalali = todayKey) else it }
        dao.updateTasks(updated)
        _statusMessage.value = "✨ چیدمان هوشمند روز مطابق کرونوتایپ و بافر ۷۰٪ انجام شد"
    }

    fun addOkrGoal(title: String, goalType: String, target: Int, unit: String) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        dao.upsertOkrGoal(
            OkrGoalEntity(
                title = title.trim(),
                goalType = goalType,
                currentValue = 0,
                targetValue = target.coerceAtLeast(1),
                unit = unit.ifBlank { "واحد" }.trim()
            )
        )
        _statusMessage.value = "🎯 هدف کمّی ثبت شد"
    }

    fun incrementOkrGoal(goal: OkrGoalEntity, delta: Int = 1) = viewModelScope.launch {
        val next = (goal.currentValue + delta).coerceIn(0, goal.targetValue)
        dao.upsertOkrGoal(goal.copy(currentValue = next))
    }

    fun deleteOkrGoal(goal: OkrGoalEntity) = viewModelScope.launch { dao.deleteOkrGoal(goal) }

    fun toggleHabit(habit: HabitEntity) = viewModelScope.launch {
        val nextDone = !habit.completedToday
        dao.upsertHabit(
            habit.copy(
                completedToday = nextDone,
                daysDone = (habit.daysDone + if (nextDone) 1 else -1).coerceAtLeast(0),
                weekHits = (habit.weekHits + if (nextDone) 1 else -1).coerceIn(0, 7)
            )
        )
    }

    fun addHabit(title: String, anchor: String) = viewModelScope.launch {
        if (title.isBlank()) return@launch
        dao.upsertHabit(HabitEntity(title = title.trim(), anchor = anchor.trim()))
        _statusMessage.value = "✨ عادت جدید «${title.trim()}» اضافه شد"
    }

    fun deleteHabit(habit: HabitEntity) = viewModelScope.launch {
        dao.deleteHabit(habit)
        _statusMessage.value = "🗑️ عادت حذف شد"
    }

    fun logDailyEnergy(level: Int, mood: String) = viewModelScope.launch {
        dao.insertEnergyLog(
            EnergyLogEntity(
                dateKey = JalaliDate.todayFormatted(),
                energyLevel = level.coerceIn(1, 5),
                moodLabel = mood
            )
        )
        _statusMessage.value = "⚡ انرژی امروز (${JalaliDate.toPersianDigits(level)}/۵ • $mood) ثبت شد"
    }

    fun addWoop(wish: String, intrinsicWhy: String, outcome: String, obstacle: String, plan: String, week: Int) = viewModelScope.launch {
        if (wish.isBlank() || plan.isBlank()) return@launch
        dao.insertWoop(
            WoopGoalEntity(
                wish = wish.trim(),
                intrinsicWhy = intrinsicWhy.trim(),
                outcome = outcome.trim(),
                obstacle = obstacle.trim(),
                plan = plan.trim(),
                sprintWeek = week.coerceIn(1, 12)
            )
        )
    }

    fun addPreMortem(projectTitle: String, failureCause: String, preventionPlan: String, riskLevel: Int = 2) = viewModelScope.launch {
        if (projectTitle.isBlank() || failureCause.isBlank()) return@launch
        dao.insertPreMortem(
            PreMortemEntity(
                projectTitle = projectTitle.trim(),
                failureCause = failureCause.trim(),
                preventionPlan = preventionPlan.trim(),
                riskLevel = riskLevel.coerceIn(1, 3)
            )
        )
        _statusMessage.value = "🛡️ تحلیل پیش‌مرگ (Pre-Mortem) ذخیره شد"
    }

    fun deletePreMortem(item: PreMortemEntity) = viewModelScope.launch { dao.deletePreMortem(item) }

    fun addKptRetro(keep: String, problem: String, tryNext: String) = viewModelScope.launch {
        if (keep.isBlank() && problem.isBlank() && tryNext.isBlank()) return@launch
        dao.insertKptRetro(
            KptRetroEntity(
                weekLabel = JalaliDate.todayFormatted(),
                keepText = keep.trim(),
                problemText = problem.trim(),
                tryText = tryNext.trim()
            )
        )
        _statusMessage.value = "📈 بازنگری هفتگی KPT ثبت شد"
    }

    fun parkDistraction(text: String) = viewModelScope.launch {
        if (text.isBlank()) return@launch
        dao.insertDistraction(DistractionEntity(text = text.trim()))
    }

    fun promoteDistractionToTask(item: DistractionEntity) = viewModelScope.launch {
        dao.upsertTask(TaskEntity(title = item.text, quadrant = "q2", category = "shallow", estMinutes = 30, scheduledDateJalali = JalaliDate.today().key()))
        dao.deleteDistraction(item)
    }

    fun deleteDistraction(item: DistractionEntity) = viewModelScope.launch { dao.deleteDistraction(item) }

    fun completeShutdownRitual(
        rating: Int,
        win: String,
        forgiveness: String,
        lesson: String,
        rolloverUnfinished: Boolean,
        tomorrowMitIds: Set<Long> = emptySet()
    ) = viewModelScope.launch {
        val todayKey = JalaliDate.today().key()
        val tomorrowKey = JalaliDate.addDays(JalaliDate.today(), 1).key()
        val updatedList = tasks.value.mapNotNull { t ->
            val shouldRoll = rolloverUnfinished && !t.completed && !t.isInbox &&
                (t.scheduledDateJalali == todayKey || t.scheduledDateJalali.isBlank())
            val makeMit = tomorrowMitIds.contains(t.id)
            if (shouldRoll || makeMit) {
                t.copy(
                    scheduledDateJalali = if (shouldRoll || makeMit) tomorrowKey else t.scheduledDateJalali,
                    scheduledStart = if (shouldRoll) "" else t.scheduledStart,
                    isMIT = if (tomorrowMitIds.isNotEmpty()) makeMit else t.isMIT
                )
            } else null
        }
        if (updatedList.isNotEmpty()) {
            dao.updateTasks(updatedList)
        }
        dao.insertShutdownLog(
            ShutdownLogEntity(
                dateLabel = JalaliDate.todayFormatted(),
                rating = rating,
                win = win,
                selfForgivenessNote = forgiveness,
                lesson = lesson
            )
        )
        refreshWidget()
        _statusMessage.value = "🌙 پایان روز ثبت شد و کارهای ناتمام با آرامش به فردا منتقل شدند"
    }

    fun clearAllData() = viewModelScope.launch {
        dao.clearProjects()
        dao.clearTemplates()
        dao.clearTasks()
        dao.clearOkrGoals()
        dao.clearAvoidItems()
        dao.clearHabits()
        dao.clearWoops()
        dao.clearPreMortems()
        dao.clearKptRetros()
        dao.clearEnergyLogs()
        dao.clearDistractions()
        dao.clearShutdownLogs()
        FocusTimerService.sendAction(getApplication(), FocusTimerService.ACTION_STOP)
        _morningIntention.value = ""
        refreshWidget()
        _statusMessage.value = "🧹 همه داده‌ها پاک شد — آماده شروع از صفر!"
    }

    fun buildBackupJson(): String = BackupManager.exportToJson(
        BackupPayload(
            projects = projects.value,
            templates = templates.value,
            tasks = tasks.value,
            habits = habits.value,
            woops = woops.value,
            preMortems = preMortems.value,
            kptLogs = kptRetros.value,
            shutdownLogs = shutdownLogs.value
        )
    )

    fun restoreFromBackupJson(rawJson: String) = viewModelScope.launch {
        try {
            val payload = BackupManager.importFromJson(rawJson)
            payload.projects.forEach { dao.upsertProject(it) }
            payload.templates.forEach { dao.upsertTemplate(it) }
            payload.tasks.forEach { dao.upsertTask(it) }
            payload.habits.forEach { dao.upsertHabit(it) }
            payload.woops.forEach { dao.insertWoop(it) }
            payload.preMortems.forEach { dao.insertPreMortem(it) }
            payload.kptLogs.forEach { dao.insertKptRetro(it) }
            payload.shutdownLogs.forEach { dao.insertShutdownLog(it) }
            refreshWidget()
            _statusMessage.value = "✅ بازیابی کامل پشتیبان انجام شد (${JalaliDate.toPersianDigits(payload.tasks.size)} کار)"
        } catch (_: Exception) {
            _statusMessage.value = "خطا در خواندن فایل پشتیبان JSON"
        }
    }

    // ═══ Foreground Service-Backed Focus Timer ═══
    fun selectFocusMode(mode: FocusMode, taskId: Long? = _timerState.value.activeTaskId, autoStart: Boolean = false) {
        if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
        val taskTitle = tasks.value.find { it.id == taskId }?.title.orEmpty()
        FocusTimerService.sendAction(getApplication(), FocusTimerService.ACTION_STOP)
        FocusTimerService.updateSelection(mode.name, mode.workMinutes, mode.restMinutes, taskId, taskTitle)
        if (autoStart) toggleTimer()
    }

    fun finishFlowtimeAndRest() {
        if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
        FocusTimerService.sendAction(getApplication(), FocusTimerService.ACTION_FINISH_FLOW)
    }

    fun toggleTimer() {
        val current = _timerState.value
        if (current.isRunning) {
            if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
            FocusTimerService.sendAction(getApplication(), FocusTimerService.ACTION_TOGGLE_PAUSE)
        } else {
            if (_autoDndEnabled.value && current.isWorkPhase) {
                DndFocusController.enableDeepWorkShield(getApplication())
            }
            FocusTimerService.startOrResume(getApplication())
        }
    }

    fun resetTimer() {
        if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
        FocusTimerService.sendAction(getApplication(), FocusTimerService.ACTION_STOP)
    }

    // ═══ v11–v13 ZURVAN CLARITY & FLOW: Projects, GTD Inbox, NLP Quick Add, Timeblocking & Triage ═══
    fun setCalmMode(enabled: Boolean) {
        _calmMode.value = enabled
        prefs.edit().putBoolean("calm_mode_v11", enabled).apply()
    }

    fun addProject(name: String, area: LifeArea, notes: String = "") = viewModelScope.launch {
        if (name.isBlank()) return@launch
        dao.upsertProject(ProjectEntity(name = name.trim(), area = area.code, notes = notes.trim()))
        _statusMessage.value = "📁 پروژه «${name.trim()}» ساخته شد"
    }

    fun updateProject(project: ProjectEntity) = viewModelScope.launch {
        dao.upsertProject(project)
        _statusMessage.value = "✏️ پروژه به‌روزرسانی شد"
    }

    fun deleteProject(project: ProjectEntity) = viewModelScope.launch {
        tasks.value.filter { it.projectId == project.id }.forEach {
            dao.upsertTask(it.copy(projectId = null))
        }
        dao.deleteProject(project)
        _statusMessage.value = "پروژه حذف شد"
    }

    fun addQuickTask(
        rawInput: String,
        toInbox: Boolean = false,
        projectId: Long? = null,
        targetDateKey: String = JalaliDate.today().key(),
        notes: String = "",
        recurrence: RecurrenceType = RecurrenceType.NONE,
        enableReminder: Boolean = false,
        explicitTime: String = "",
        tags: String = "",
        reminderLeadMinutes: Int = 0
    ) {
        if (rawInput.isBlank()) return
        val parsed = PersianNlpParser.parse(rawInput)
        val finalDate = parsed.targetDateKey ?: targetDateKey
        val finalRecurrence = if (parsed.recurrence != RecurrenceType.NONE) parsed.recurrence else recurrence
        val mergedTags = listOf(tags.trim(), parsed.tags.trim()).filter { it.isNotBlank() }.joinToString(" ")
        val nlpTime = if (parsed.startHour != null) {
            "${parsed.startHour.toString().padStart(2, '0')}:${(parsed.startMinute ?: 0).toString().padStart(2, '0')}"
        } else ""
        val timeStr = explicitTime.ifBlank { nlpTime }
        val effectiveInbox = toInbox && parsed.targetDateKey == null && timeStr.isBlank()
        viewModelScope.launch {
            val id = dao.upsertTask(
                TaskEntity(
                    title = parsed.title,
                    quadrant = parsed.quadrant,
                    category = parsed.category,
                    estMinutes = parsed.durationMinutes,
                    isMIT = !effectiveInbox && parsed.isMIT && tasks.value.count { it.isMIT } < 3,
                    scheduledDateJalali = if (effectiveInbox) "" else finalDate,
                    scheduledStart = if (effectiveInbox) "" else timeStr,
                    recurrenceRule = finalRecurrence.code,
                    projectId = projectId,
                    isInbox = effectiveInbox,
                    notes = notes.trim(),
                    reminderEnabled = enableReminder || timeStr.isNotBlank(),
                    tags = mergedTags,
                    reminderLeadMinutes = reminderLeadMinutes
                )
            )
            if (!effectiveInbox && (enableReminder || timeStr.isNotBlank())) {
                val alarmTime = timeStr.ifBlank { "09:00" }
                ReminderScheduler.scheduleExactJalali(
                    getApplication(), id, parsed.title, "", finalDate, alarmTime, reminderLeadMinutes
                )
            }
            refreshWidget()
            _statusMessage.value = if (effectiveInbox) "📥 به اینباکس اضافه شد" else "✅ به برنامه اضافه شد"
        }
    }

    fun triageMoveToToday(task: TaskEntity) = viewModelScope.launch {
        dao.upsertTask(task.copy(scheduledDateJalali = JalaliDate.today().key(), isInbox = false))
        refreshWidget()
    }

    fun triageMoveToTomorrow(task: TaskEntity) = viewModelScope.launch {
        _undoTask.value = task
        val tomorrow = JalaliDate.addDays(JalaliDate.today(), 1).key()
        dao.upsertTask(task.copy(scheduledDateJalali = tomorrow, isInbox = false))
        refreshWidget()
        _statusMessage.value = "📅 «${task.title}» به فردا منتقل شد"
    }

    fun triageMoveAllOverdueToToday() = viewModelScope.launch {
        val todayKey = JalaliDate.today().key()
        val overdue = tasks.value.filter { !it.completed && !it.isInbox && it.scheduledDateJalali.isNotBlank() && it.scheduledDateJalali < todayKey }
        if (overdue.isNotEmpty()) {
            dao.updateTasks(overdue.map { it.copy(scheduledDateJalali = todayKey) })
            refreshWidget()
            _statusMessage.value = "☀️ ${JalaliDate.toPersianDigits(overdue.size)} کار عقب‌افتاده به امروز منتقل شد"
        }
    }

    fun moveTaskToDate(task: TaskEntity, dateKey: String) = viewModelScope.launch {
        dao.upsertTask(task.copy(scheduledDateJalali = dateKey, isInbox = false))
        refreshWidget()
    }

    fun assignTaskToProject(task: TaskEntity, projectId: Long?) = viewModelScope.launch {
        dao.upsertTask(task.copy(projectId = projectId, isInbox = false))
    }

    fun scheduleTaskAtHour(task: TaskEntity, dateKey: String, startHHmm: String, enableReminder: Boolean = true) = viewModelScope.launch {
        dao.upsertTask(
            task.copy(
                scheduledDateJalali = dateKey,
                scheduledStart = startHHmm,
                isInbox = false,
                reminderEnabled = enableReminder
            )
        )
        if (enableReminder) {
            ReminderScheduler.scheduleExactJalali(getApplication(), task.id, task.title, task.ifThen, dateKey, startHHmm, task.reminderLeadMinutes)
        }
        refreshWidget()
        _statusMessage.value = "⏰ «${task.title}» روی ساعت ${JalaliDate.toPersianDigits(startHHmm)} چیده شد"
    }

    fun shiftTaskTime(task: TaskEntity, deltaMinutes: Int) = viewModelScope.launch {
        val parts = task.scheduledStart.split(":")
        val baseMins = if (parts.size == 2) {
            (parts[0].toIntOrNull() ?: 9) * 60 + (parts[1].toIntOrNull() ?: 0)
        } else 9 * 60
        val next = (baseMins + deltaMinutes).coerceIn(6 * 60, 23 * 60)
        val hhmm = "%02d:%02d".format(next / 60, next % 60)
        dao.upsertTask(task.copy(scheduledStart = hhmm, isInbox = false))
        if (task.reminderEnabled) {
            ReminderScheduler.scheduleExactJalali(getApplication(), task.id, task.title, task.ifThen, task.scheduledDateJalali, hhmm, task.reminderLeadMinutes)
        }
    }

    fun resizeTaskDuration(task: TaskEntity, deltaMinutes: Int) = viewModelScope.launch {
        val nextDur = (task.estMinutes + deltaMinutes).coerceIn(15, 360)
        dao.upsertTask(task.copy(estMinutes = nextDur))
    }

    fun toggleTaskReminder(task: TaskEntity) = viewModelScope.launch {
        val next = !task.reminderEnabled
        val time = task.scheduledStart.ifBlank { "09:00" }
        dao.upsertTask(task.copy(reminderEnabled = next, scheduledStart = if (next && task.scheduledStart.isBlank()) time else task.scheduledStart))
        if (next) {
            ReminderScheduler.scheduleExactJalali(getApplication(), task.id, task.title, task.ifThen, task.scheduledDateJalali, time, task.reminderLeadMinutes)
            _statusMessage.value = "🔔 یادآور ساعت ${JalaliDate.toPersianDigits(time)} فعال شد"
        } else {
            ReminderScheduler.cancelReminder(getApplication(), task.id)
            _statusMessage.value = "🔕 یادآور خاموش شد"
        }
    }

    fun setDarkTheme(enabled: Boolean) { _darkTheme.value = enabled; prefs.edit().putBoolean("dark", enabled).apply() }
    fun setDynamicColor(enabled: Boolean) { _dynamicColor.value = enabled; prefs.edit().putBoolean("dynamic", enabled).apply() }
    fun setBiometricEnabled(enabled: Boolean) { _biometricEnabled.value = enabled; prefs.edit().putBoolean("biometric", enabled).apply() }
    fun setAutoDndEnabled(enabled: Boolean) { _autoDndEnabled.value = enabled; prefs.edit().putBoolean("auto_dnd", enabled).apply() }
    fun setChronotype(type: Chronotype) { _chronotype.value = type }
    fun setWorkHours(hours: Int) { _workHours.value = hours.coerceIn(4, 12) }
    fun updateWheelScore(domain: String, value: Int) {
        val copy = LinkedHashMap(_wheelScores.value)
        copy[domain] = value.coerceIn(1, 10)
        _wheelScores.value = copy
    }
}
