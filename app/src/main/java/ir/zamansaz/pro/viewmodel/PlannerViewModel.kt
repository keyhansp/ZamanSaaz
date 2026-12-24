package ir.zamansaz.pro.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.zamansaz.pro.data.local.AppDatabase
import ir.zamansaz.pro.data.model.*
import ir.zamansaz.pro.service.DeviceCalendarEvent
import ir.zamansaz.pro.service.DeviceCalendarSync
import ir.zamansaz.pro.service.DigitalWellbeingSnapshot
import ir.zamansaz.pro.service.DigitalWellbeingTracker
import ir.zamansaz.pro.service.DndFocusController
import ir.zamansaz.pro.service.ReminderScheduler
import ir.zamansaz.pro.util.BackupManager
import ir.zamansaz.pro.util.BackupPayload
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.util.JalaliDay
import ir.zamansaz.pro.util.PersianNlpParser
import ir.zamansaz.pro.util.SmartScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class FocusMode(val label: String, val workMinutes: Int, val restMinutes: Int) {
    MICRO("شروع ۲ دقیقه‌ای", 2, 1),
    POMODORO("پومودورو ۲۵/۵", 25, 5),
    DEEP("کار عمیق ۵۰/۱۰", 50, 10),
    ULTRADIAN("اولترادین ۹۰/۲۰", 90, 20)
}

data class TimerUiState(
    val mode: FocusMode = FocusMode.POMODORO,
    val remainingSec: Int = 25 * 60,
    val isRunning: Boolean = false,
    val isWorkPhase: Boolean = true,
    val activeTaskId: Long? = null,
    val minutesToday: Int = 0
)

class PlannerViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getInstance(application).plannerDao()
    private val prefs = application.getSharedPreferences("zamansaz_prefs", Context.MODE_PRIVATE)

    val tasks: StateFlow<List<TaskEntity>> = dao.observeTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val habits: StateFlow<List<HabitEntity>> = dao.observeHabits()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val woops: StateFlow<List<WoopGoalEntity>> = dao.observeWoops()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preMortems: StateFlow<List<PreMortemEntity>> = dao.observePreMortems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val kptRetros: StateFlow<List<KptRetroEntity>> = dao.observeKptRetros()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val distractions: StateFlow<List<DistractionEntity>> = dao.observeDistractions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val shutdownLogs: StateFlow<List<ShutdownLogEntity>> = dao.observeShutdownLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedDate = MutableStateFlow(JalaliDate.today())
    val selectedDate: StateFlow<JalaliDay> = _selectedDate.asStateFlow()

    private val _deviceEvents = MutableStateFlow<List<DeviceCalendarEvent>>(emptyList())
    val deviceEvents: StateFlow<List<DeviceCalendarEvent>> = _deviceEvents.asStateFlow()

    private val _wellbeing = MutableStateFlow(DigitalWellbeingSnapshot(hasPermission = false))
    val wellbeing: StateFlow<DigitalWellbeingSnapshot> = _wellbeing.asStateFlow()

    private val _darkTheme = MutableStateFlow(prefs.getBoolean("dark", true))
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean("dynamic", false))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    private val _biometricEnabled = MutableStateFlow(prefs.getBoolean("biometric", false))
    val biometricEnabled: StateFlow<Boolean> = _biometricEnabled.asStateFlow()

    private val _autoDndEnabled = MutableStateFlow(prefs.getBoolean("auto_dnd", false))
    val autoDndEnabled: StateFlow<Boolean> = _autoDndEnabled.asStateFlow()

    private val _chronotype = MutableStateFlow(Chronotype.THIRDBIRD)
    val chronotype: StateFlow<Chronotype> = _chronotype.asStateFlow()

    private val _workHours = MutableStateFlow(8)
    val workHours: StateFlow<Int> = _workHours.asStateFlow()

    private val _wheelScores = MutableStateFlow(
        linkedMapOf(
            "کار و تحصیل" to 7, "سلامت" to 6, "مالی" to 6, "روابط" to 8,
            "رشد فردی" to 7, "تفریح" to 5, "آرامش ذهن" to 6, "نظم محیط" to 7
        )
    )
    val wheelScores: StateFlow<Map<String, Int>> = _wheelScores.asStateFlow()

    private val _timerState = MutableStateFlow(TimerUiState())
    val timerState: StateFlow<TimerUiState> = _timerState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var timerJob: Job? = null

    init {
        seedInitialDataIfEmpty()
        refreshDeviceCalendar()
        refreshDigitalWellbeing()
    }

    private fun seedInitialDataIfEmpty() {
        val todayKey = JalaliDate.today().key()
        viewModelScope.launch {
            if (dao.observeTasks().first().isEmpty()) {
                dao.upsertTask(
                    TaskEntity(
                        title = "تکمیل پروژه اصلی (کار عمیق)",
                        quadrant = "q1", category = "deep", estMinutes = 90, actualMinutes = 50,
                        isMIT = true, inProgress = true,
                        scheduledDateJalali = todayKey, scheduledStart = "09:00",
                        microStep = "فقط سند پروژه را باز کنم و تیتر بخش اول را بنویسم.",
                        ifThen = "اگر ساعت ۹ شد، سپر DND را روشن می‌کنم و تایمر را می‌زنم.",
                        temptationBundle = "فقط حین این بلوک، قهوه تخصصی موردعلاقه‌ام را می‌نوشم."
                    )
                )
                dao.upsertTask(
                    TaskEntity(
                        title = "مرور مفاهیم تخصصی (تکرار با فاصله)",
                        quadrant = "q2", category = "learn", estMinutes = 45, actualMinutes = 30,
                        isMIT = true,
                        scheduledDateJalali = todayKey, scheduledStart = "11:00",
                        recurrenceRule = RecurrenceType.SPACED.code,
                        srStage = 0,
                        microStep = "۵ فلش‌کارت اول را مرور کنم.",
                        ifThen = "اگر ساعت ۱۱ شد، مرور فعال را شروع می‌کنم.",
                        temptationBundle = "با موسیقی بی‌کلام لوفای موردعلاقه."
                    )
                )
                dao.upsertTask(
                    TaskEntity(
                        title = "پاسخ دسته‌ای پیام‌ها و ایمیل‌ها",
                        quadrant = "q3", category = "shallow", estMinutes = 30,
                        scheduledDateJalali = todayKey, scheduledStart = "14:30",
                        recurrenceRule = RecurrenceType.DAILY.code,
                        ifThen = "در بازه افت انرژی تمام پیام‌ها را یکجا پاسخ می‌دهم."
                    )
                )
                dao.upsertHabit(HabitEntity(title = "آب کافی (۸ لیوان)", anchor = "بعد از بیدار شدن", daysDone = 28, weekHits = 6, completedToday = true))
                dao.upsertHabit(HabitEntity(title = "۳۰ دقیقه ورزش", anchor = "بعد از پایان کار", daysDone = 14, weekHits = 5))
                dao.upsertHabit(HabitEntity(title = "مطالعه ۲۰ دقیقه‌ای", anchor = "بعد از مسواک شب", daysDone = 41, weekHits = 7, completedToday = true))
                dao.insertWoop(
                    WoopGoalEntity(
                        wish = "روزانه ۲ ساعت کار عمیق در اسپرینت ۱۲ هفته‌ای",
                        intrinsicWhy = "ساختن آزادی شغلی و احساس تسلط واقعی بر تخصصم",
                        outcome = "پیشرفت چشمگیر و آرامش کامل عصرگاهی",
                        obstacle = "وسوسه چک کردن گوشی در کارهای سخت",
                        plan = "اگر وسوسه آمد، سپر DND و تایمر ۲ دقیقه‌ای را می‌زنم.",
                        sprintWeek = 2
                    )
                )
                dao.insertPreMortem(
                    PreMortemEntity(
                        projectTitle = "تحویل به‌موقع پروژه اصلی فصل",
                        failureCause = "پراکندگی روی کارهای ریز غیرفوری و برآورد خوش‌بینانه زمان",
                        preventionPlan = "قفل کردن ۲ بلوک صبحگاهی قبل از چک کردن پیام‌ها + بافر ۳۰٪",
                        riskLevel = 3
                    )
                )
            }
        }
    }

    fun selectJalaliDate(day: JalaliDay) { _selectedDate.value = day }

    fun refreshDeviceCalendar() {
        _deviceEvents.value = DeviceCalendarSync.readTodayEvents(getApplication())
    }

    fun refreshDigitalWellbeing() {
        _wellbeing.value = DigitalWellbeingTracker.readTodaySnapshot(getApplication())
    }

    fun scheduleAlarmForTask(task: TaskEntity) {
        val time = task.scheduledStart.ifBlank { "09:00" }
        val ok = ReminderScheduler.scheduleDailyTime(getApplication(), task.id, task.title, task.ifThen, time)
        _statusMessage.value = if (ok) "🔔 یادآور دقیق برای ساعت ${JalaliDate.toPersianDigits(time)} تنظیم شد" else "تنظیم یادآور ناموفق بود"
    }

    fun clearStatusMessage() { _statusMessage.value = null }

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
                    scheduledDateJalali = targetDateKey,
                    scheduledStart = timeStr,
                    ifThen = ifThen.trim(),
                    microStep = microStep.trim(),
                    temptationBundle = temptationBundle.trim(),
                    recurrenceRule = recurrence.code
                )
            )
            if (timeStr.isNotBlank()) {
                ReminderScheduler.scheduleDailyTime(getApplication(), id, parsed.title, ifThen, timeStr)
            }
        }
    }

    /**
     * Completes a task and automatically spawns the next occurrence when
     * Recurrence or Spaced Repetition (Cepeda et al., 2006: 1, 3, 7, 14, 30 days) is active.
     */
    fun toggleTaskComplete(task: TaskEntity) = viewModelScope.launch {
        val nowCompleted = !task.completed
        dao.upsertTask(task.copy(completed = nowCompleted, inProgress = false))
        if (nowCompleted && task.recurrenceRule != RecurrenceType.NONE.code) {
            val baseDay = if (task.scheduledDateJalali.isNotBlank()) {
                JalaliDate.parseKey(task.scheduledDateJalali)
            } else JalaliDate.today()

            val spacedIntervals = intArrayOf(1, 3, 7, 14, 30)
            val (offsetDays, nextStage) = when (task.recurrenceRule) {
                RecurrenceType.DAILY.code -> 1 to 0
                RecurrenceType.WEEKLY.code -> 7 to 0
                RecurrenceType.MONTHLY.code -> 30 to 0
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

    fun deleteTask(task: TaskEntity) = viewModelScope.launch { dao.deleteTask(task) }

    fun runSmartAutoSchedule() = viewModelScope.launch {
        val todayKey = JalaliDate.today().key()
        val updated = SmartScheduler.autoSchedule(tasks.value, _chronotype.value, _workHours.value)
            .map { if (it.scheduledStart.isNotBlank() && it.scheduledDateJalali.isBlank()) it.copy(scheduledDateJalali = todayKey) else it }
        dao.updateTasks(updated)
        _statusMessage.value = "✨ چیدمان هوشمند روز مطابق کرونوتایپ و بافر ۷۰٪ انجام شد"
    }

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

    fun completeShutdownRitual(rating: Int, win: String, forgiveness: String, lesson: String, rolloverUnfinished: Boolean) = viewModelScope.launch {
        if (rolloverUnfinished) {
            val rolled = tasks.value.map { if (!it.completed) it.copy(scheduledStart = "") else it }
            dao.updateTasks(rolled)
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
        _statusMessage.value = "🌙 پایان روز با آرامش و خودبخشودگی ثبت شد"
    }

    fun buildBackupJson(): String = BackupManager.exportToJson(
        BackupPayload(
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
            payload.tasks.forEach { dao.upsertTask(it) }
            payload.habits.forEach { dao.upsertHabit(it) }
            payload.woops.forEach { dao.insertWoop(it) }
            payload.preMortems.forEach { dao.insertPreMortem(it) }
            payload.kptLogs.forEach { dao.insertKptRetro(it) }
            payload.shutdownLogs.forEach { dao.insertShutdownLog(it) }
            _statusMessage.value = "✅ بازیابی کامل پشتیبان انجام شد (${JalaliDate.toPersianDigits(payload.tasks.size)} کار)"
        } catch (_: Exception) {
            _statusMessage.value = "خطا در خواندن فایل پشتیبان JSON"
        }
    }

    fun selectFocusMode(mode: FocusMode, taskId: Long? = _timerState.value.activeTaskId, autoStart: Boolean = false) {
        timerJob?.cancel()
        if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
        _timerState.value = _timerState.value.copy(
            mode = mode,
            isWorkPhase = true,
            remainingSec = mode.workMinutes * 60,
            isRunning = false,
            activeTaskId = taskId
        )
        if (autoStart) toggleTimer()
    }

    fun toggleTimer() {
        val current = _timerState.value
        if (current.isRunning) {
            timerJob?.cancel()
            if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
            _timerState.value = current.copy(isRunning = false)
            return
        }
        if (_autoDndEnabled.value && current.isWorkPhase) {
            DndFocusController.enableDeepWorkShield(getApplication())
        }
        _timerState.value = current.copy(isRunning = true)
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (_timerState.value.isRunning && _timerState.value.remainingSec > 0) {
                delay(1000)
                _timerState.value = _timerState.value.copy(remainingSec = _timerState.value.remainingSec - 1)
            }
            if (_timerState.value.remainingSec == 0) {
                val st = _timerState.value
                if (st.isWorkPhase) {
                    if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
                    val earned = st.mode.workMinutes
                    tasks.value.find { it.id == st.activeTaskId }?.let { t ->
                        dao.upsertTask(t.copy(actualMinutes = t.actualMinutes + earned))
                    }
                    _timerState.value = st.copy(
                        isRunning = false, isWorkPhase = false,
                        remainingSec = st.mode.restMinutes * 60,
                        minutesToday = st.minutesToday + earned
                    )
                    _statusMessage.value = "🌿 وقت استراحت کوتاه و تنفس ۴-۴-۴-۴ برای بازیابی انرژی (Albulescu 2022)"
                } else {
                    _timerState.value = st.copy(isRunning = false, isWorkPhase = true, remainingSec = st.mode.workMinutes * 60)
                }
            }
        }
    }

    fun resetTimer() {
        timerJob?.cancel()
        if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
        val st = _timerState.value
        _timerState.value = st.copy(isRunning = false, remainingSec = (if (st.isWorkPhase) st.mode.workMinutes else st.mode.restMinutes) * 60)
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
