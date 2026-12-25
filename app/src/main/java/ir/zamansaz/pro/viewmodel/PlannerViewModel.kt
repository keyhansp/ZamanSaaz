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

    private var timerJob: Job? = null

    init {
        refreshDigitalWellbeing()
    }

    override fun onCleared() {
        super.onCleared()
        FocusNoisePlayer.stop()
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

    fun updateTask(updated: TaskEntity) = viewModelScope.launch {
        dao.upsertTask(updated)
        if (updated.scheduledStart.isNotBlank()) {
            ReminderScheduler.scheduleDailyTime(getApplication(), updated.id, updated.title, updated.ifThen, updated.scheduledStart)
        }
        _statusMessage.value = "✏️ تغییرات کار ذخیره شد"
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

    fun clearAllData() = viewModelScope.launch {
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
        _timerState.value = TimerUiState()
        _morningIntention.value = ""
        _statusMessage.value = "🧹 همه داده‌ها پاک شد — آماده شروع از صفر!"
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
            remainingSec = if (mode == FocusMode.FLOWTIME) 0 else mode.workMinutes * 60,
            flowElapsedSec = 0,
            isRunning = false,
            activeTaskId = taskId
        )
        if (autoStart) toggleTimer()
    }

    fun finishFlowtimeAndRest() = viewModelScope.launch {
        timerJob?.cancel()
        if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
        val st = _timerState.value
        val earnedMin = (st.flowElapsedSec / 60).coerceAtLeast(1)
        val restMin = (earnedMin / 5).coerceIn(3, 25)
        tasks.value.find { it.id == st.activeTaskId }?.let { t ->
            dao.upsertTask(t.copy(actualMinutes = t.actualMinutes + earnedMin))
        }
        _timerState.value = st.copy(
            isRunning = false,
            isWorkPhase = false,
            remainingSec = restMin * 60,
            flowElapsedSec = 0,
            minutesToday = st.minutesToday + earnedMin
        )
        _statusMessage.value = "🌊 ${JalaliDate.toPersianDigits(earnedMin)} دقیقه جریان آزاد ثبت شد — ${JalaliDate.toPersianDigits(restMin)} دقیقه استراحت متناسب آماده است!"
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
            if (_timerState.value.mode == FocusMode.FLOWTIME && _timerState.value.isWorkPhase) {
                while (_timerState.value.isRunning) {
                    delay(1000)
                    _timerState.value = _timerState.value.copy(flowElapsedSec = _timerState.value.flowElapsedSec + 1)
                }
            } else {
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
                        _timerState.value = st.copy(
                            isRunning = false, isWorkPhase = true,
                            remainingSec = if (st.mode == FocusMode.FLOWTIME) 0 else st.mode.workMinutes * 60
                        )
                    }
                }
            }
        }
    }

    fun resetTimer() {
        timerJob?.cancel()
        if (_autoDndEnabled.value) DndFocusController.restoreNormalMode(getApplication())
        val st = _timerState.value
        _timerState.value = st.copy(
            isRunning = false,
            flowElapsedSec = 0,
            remainingSec = if (st.mode == FocusMode.FLOWTIME && st.isWorkPhase) 0 else (if (st.isWorkPhase) st.mode.workMinutes else st.mode.restMinutes) * 60
        )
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
