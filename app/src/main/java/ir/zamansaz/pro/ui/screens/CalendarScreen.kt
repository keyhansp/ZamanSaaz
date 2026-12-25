package ir.zamansaz.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.data.model.TaskEntity
import ir.zamansaz.pro.data.model.parseSubtasks
import ir.zamansaz.pro.ui.theme.*
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.util.JalaliDay
import ir.zamansaz.pro.util.SecularIranCalendar
import ir.zamansaz.pro.viewmodel.PlannerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(vm: PlannerViewModel) {
    val tasks by vm.tasks.collectAsState()
    val selectedDate by vm.selectedDate.collectAsState()
    val workHours by vm.workHours.collectAsState()

    var calMode by remember { mutableIntStateOf(0) } // 0=ماهانه، 1=هفته، 2=تایم‌لاین روز
    var viewYear by remember { mutableIntStateOf(selectedDate.year) }
    var viewMonth by remember { mutableIntStateOf(selectedDate.month) }
    var quickTaskForDay by remember { mutableStateOf("") }
    var pickingTaskForSlot by remember { mutableStateOf<TaskEntity?>(null) }
    var showDayDetailSheet by remember { mutableStateOf(false) }

    val today = remember { JalaliDate.today() }
    val selectedKey = selectedDate.key()
    val tasksForSelectedDay = tasks.filter { !it.isInbox && it.scheduledDateJalali == selectedKey }
        .sortedWith(compareBy<TaskEntity> { it.completed }.thenBy { it.scheduledStart.ifBlank { "99:99" } }.thenBy { it.sortOrder })
    val unscheduledPool = tasks.filter { !it.completed && (it.isInbox || it.scheduledStart.isBlank()) }

    val doneCountSelected = tasksForSelectedDay.count { it.completed }
    val totalCountSelected = tasksForSelectedDay.size
    val completionPctSelected = if (totalCountSelected > 0) (doneCountSelected * 100) / totalCountSelected else 0
    val estMinSelected = tasksForSelectedDay.sumOf { it.estMinutes }
    val actualMinSelected = tasksForSelectedDay.sumOf { it.actualMinutes }

    // Pre-compute per-day task completion map for calendar dots
    val tasksByDateKey = remember(tasks) {
        tasks.filter { !it.isInbox && it.scheduledDateJalali.isNotBlank() }
            .groupBy { it.scheduledDateJalali }
    }

    Column(Modifier.fillMaxSize()) {
        // 3-Mode Calendar Switcher: Month | Week | Interactive Day Timeline
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = calMode == 0, onClick = { calMode = 0 }, label = { Text("📅 ماهانه", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
            FilterChip(selected = calMode == 1, onClick = { calMode = 1 }, label = { Text("🗓️ هفته", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
            FilterChip(selected = calMode == 2, onClick = { calMode = 2 }, label = { Text("⏰ تایم‌لاین", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
        }

        when (calMode) {
            // ═══════════════════════════════ MODE 0: SECULAR MONTHLY CALENDAR ═══════════════════════════════
            0 -> {
                val daysCount = JalaliDate.daysInMonth(viewYear, viewMonth)
                val startOffset = JalaliDate.firstDayOfMonthOffset(viewYear, viewMonth)
                val selectedInfo = SecularIranCalendar.getDayInfo(selectedDate)
                val freshStartMsg = JalaliDate.freshStartLandmark(selectedDate)

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                ) {
                    item {
                        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = {
                                        if (viewMonth == 1) { viewMonth = 12; viewYear-- } else viewMonth--
                                    }) { Icon(Icons.Rounded.ChevronRight, "ماه قبل") }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("${JalaliDate.monthNames[viewMonth - 1]} ${JalaliDate.toPersianDigits(viewYear)}", style = MaterialTheme.typography.titleMedium)
                                        TextButton(
                                            onClick = { viewYear = today.year; viewMonth = today.month; vm.selectJalaliDate(today); showDayDetailSheet = true },
                                            contentPadding = PaddingValues(0.dp)
                                        ) { Text("برو به امروز", fontSize = 11.sp) }
                                    }

                                    IconButton(onClick = {
                                        if (viewMonth == 12) { viewMonth = 1; viewYear++ } else viewMonth++
                                    }) { Icon(Icons.Rounded.ChevronLeft, "ماه بعد") }
                                }

                                Row(Modifier.fillMaxWidth()) {
                                    JalaliDate.shortWeekDays.forEachIndexed { idx, wd ->
                                        Text(
                                            wd,
                                            modifier = Modifier.weight(1f),
                                            textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (idx == 6) RoseAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                val totalCells = startOffset + daysCount
                                val rows = (totalCells + 6) / 7
                                for (r in 0 until rows) {
                                    Row(Modifier.fillMaxWidth()) {
                                        for (c in 0 until 7) {
                                            val dayNum = r * 7 + c - startOffset + 1
                                            if (dayNum in 1..daysCount) {
                                                val cellDay = JalaliDay(viewYear, viewMonth, dayNum)
                                                val dayInfo = SecularIranCalendar.getDayInfo(cellDay)
                                                val isSelected = cellDay == selectedDate
                                                val isToday = cellDay == today
                                                val cellTasks = tasksByDateKey[cellDay.key()].orEmpty()
                                                val hasTasks = cellTasks.isNotEmpty()
                                                val allDone = hasTasks && cellTasks.all { it.completed }
                                                val hasOccasion = dayInfo.occasions.isNotEmpty()

                                                Column(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .padding(2.dp)
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .background(
                                                            when {
                                                                isSelected -> if (dayInfo.isOfficialHoliday) RoseAlert else TealDeep
                                                                isToday -> MaterialTheme.colorScheme.primaryContainer
                                                                dayInfo.isOfficialHoliday -> RoseAlert.copy(alpha = 0.14f)
                                                                else -> Color.Transparent
                                                            }
                                                        )
                                                        .clickable {
                                                            vm.selectJalaliDate(cellDay)
                                                            showDayDetailSheet = true
                                                        }
                                                        .padding(vertical = 8.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Text(
                                                        JalaliDate.toPersianDigits(dayNum),
                                                        color = when {
                                                            isSelected -> Color.White
                                                            dayInfo.isOfficialHoliday -> RoseAlert
                                                            else -> MaterialTheme.colorScheme.onSurface
                                                        },
                                                        fontWeight = if (isSelected || isToday || dayInfo.isOfficialHoliday) FontWeight.ExtraBold else FontWeight.Medium,
                                                        fontSize = 13.sp
                                                    )
                                                    Spacer(Modifier.height(3.dp))
                                                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                        if (hasTasks) {
                                                            val dotColor = when {
                                                                isSelected -> Color.White
                                                                allDone -> EmeraldOk
                                                                else -> TealNeon
                                                            }
                                                            Box(Modifier.size(5.dp).clip(CircleShape).background(dotColor))
                                                        }
                                                        if (hasOccasion && !dayInfo.isOfficialHoliday) {
                                                            Box(Modifier.size(5.dp).clip(CircleShape).background(if (isSelected) Color.White else AmberWarm))
                                                        }
                                                    }
                                                }
                                            } else {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }
                                Text(
                                    "💡 روی هر روز بزن تا برنامه کامل و آمار پیشرفت آن روز باز شود",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Selected Day Stats + Secular Holiday Card
                    item {
                        Card(
                            onClick = { showDayDetailSheet = true },
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (selectedInfo.isOfficialHoliday) RoseAlert.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface
                            )
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(JalaliDate.formatDay(selectedDate), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Surface(shape = RoundedCornerShape(10.dp), color = if (selectedInfo.isOfficialHoliday) RoseAlert else EmeraldOk.copy(alpha = 0.2f)) {
                                        Text(
                                            if (selectedInfo.isOfficialHoliday) "🔴 تعطیل رسمی ایران" else "🟢 روز کاری",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            color = if (selectedInfo.isOfficialHoliday) Color.White else EmeraldOk,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                // Inline Completion Stats Bar
                                DayStatsStrip(
                                    doneCount = doneCountSelected,
                                    totalCount = totalCountSelected,
                                    completionPct = completionPctSelected,
                                    estMinutes = estMinSelected,
                                    actualMinutes = actualMinSelected
                                )

                                if (selectedInfo.occasions.isEmpty()) {
                                    Text("مناسبت خاصی ثبت نشده است.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    selectedInfo.occasions.forEach { occ ->
                                        Text("• $occ", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (selectedInfo.isOfficialHoliday) RoseAlert else AmberWarm)
                                    }
                                }
                                if (freshStartMsg != null) {
                                    Text(freshStartMsg, fontSize = 11.sp, color = TealNeon)
                                }
                            }
                        }
                    }

                    // Quick Add directly on Selected Jalali Date
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = quickTaskForDay,
                                onValueChange = { quickTaskForDay = it },
                                placeholder = { Text("افزودن کار برای ${JalaliDate.formatDay(selectedDate)}...", fontSize = 12.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            FilledIconButton(onClick = {
                                if (quickTaskForDay.isNotBlank()) {
                                    vm.addQuickTask(quickTaskForDay, toInbox = false, targetDateKey = selectedKey)
                                    quickTaskForDay = ""
                                }
                            }) { Icon(Icons.Rounded.Add, "افزودن") }
                        }
                    }

                    // Tasks for Selected Date with 1-tap Reschedule
                    items(tasksForSelectedDay, key = { it.id }) { task ->
                        CalendarDayTaskRow(
                            task = task,
                            onToggle = { vm.toggleTaskComplete(task) },
                            onNextDay = { vm.moveTaskToDate(task, JalaliDate.addDays(selectedDate, 1).key()) },
                            onOpenTimeline = { calMode = 2 }
                        )
                    }
                }
            }

            // ═══════════════════════════════ MODE 1: WEEKLY PLANNER (SAT -> FRI) ═══════════════════════════════
            1 -> {
                val weekDays = remember(selectedDate) { JalaliDate.persianWeekOf(selectedDate) }
                val dayNames = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { vm.selectJalaliDate(JalaliDate.addDays(selectedDate, -7)) }) {
                                Icon(Icons.Rounded.ChevronRight, "هفته قبل")
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "${JalaliDate.formatDay(weekDays.first())} تا ${JalaliDate.formatDay(weekDays.last())}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                TextButton(onClick = { vm.selectJalaliDate(today) }, contentPadding = PaddingValues(0.dp)) {
                                    Text("هفته جاری", fontSize = 11.sp)
                                }
                            }
                            IconButton(onClick = { vm.selectJalaliDate(JalaliDate.addDays(selectedDate, 7)) }) {
                                Icon(Icons.Rounded.ChevronLeft, "هفته بعد")
                            }
                        }
                    }

                    items(weekDays.indices.toList()) { idx ->
                        val day = weekDays[idx]
                        val dayKey = day.key()
                        val info = SecularIranCalendar.getDayInfo(day)
                        val dayTasks = tasks.filter { !it.isInbox && it.scheduledDateJalali == dayKey }
                        val doneN = dayTasks.count { it.completed }
                        val pct = if (dayTasks.isNotEmpty()) (doneN * 100) / dayTasks.size else 0
                        val mins = dayTasks.filter { !it.completed }.sumOf { it.estMinutes }
                        val ratio = if (dayTasks.isNotEmpty()) doneN.toFloat() / dayTasks.size.toFloat() else 0f

                        Card(
                            onClick = { vm.selectJalaliDate(day); showDayDetailSheet = true },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    day == today -> TealDeep.copy(alpha = 0.22f)
                                    info.isOfficialHoliday -> RoseAlert.copy(alpha = 0.12f)
                                    else -> MaterialTheme.colorScheme.surface
                                }
                            )
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${dayNames[idx]} ${JalaliDate.toPersianDigits(day.day)} ${JalaliDate.monthNames[day.month - 1]}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = if (info.isOfficialHoliday) RoseAlert else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (day == today) Text("• امروز", fontSize = 11.sp, color = TealNeon, fontWeight = FontWeight.Bold)
                                    }
                                    Text(
                                        if (dayTasks.isEmpty()) "خالی" else "${JalaliDate.toPersianDigits(doneN)}/${JalaliDate.toPersianDigits(dayTasks.size)} (${JalaliDate.toPersianDigits(pct)}٪)",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (pct == 100 && dayTasks.isNotEmpty()) EmeraldOk else TealNeon
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)),
                                    color = if (pct == 100 && dayTasks.isNotEmpty()) EmeraldOk else TealNeon
                                )
                                dayTasks.take(3).forEach { t ->
                                    Text(
                                        "${if (t.completed) "✅" else "•"} ${if (t.scheduledStart.isNotBlank()) "${JalaliDate.toPersianDigits(t.scheduledStart)} " else ""}${t.title}",
                                        fontSize = 11.sp,
                                        color = if (t.completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ═══════════════════════════════ MODE 2: INTERACTIVE HOURLY TIMEBLOCKING ═══════════════════════════════
            2 -> {
                val scheduled = tasksForSelectedDay.filter { it.scheduledStart.isNotBlank() }
                val startEndPairs = scheduled.map { t ->
                    val parts = t.scheduledStart.split(":")
                    val startM = (parts.getOrNull(0)?.toIntOrNull() ?: 9) * 60 + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
                    Triple(t, startM, startM + t.estMinutes)
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                ) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { vm.selectJalaliDate(JalaliDate.addDays(selectedDate, -1)) }) { Icon(Icons.Rounded.ChevronRight, "روز قبل") }
                            Text("⏰ تایم‌لاین ${JalaliDate.formatDay(selectedDate)}", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TealNeon)
                            IconButton(onClick = { vm.selectJalaliDate(JalaliDate.addDays(selectedDate, 1)) }) { Icon(Icons.Rounded.ChevronLeft, "روز بعد") }
                        }
                    }

                    if (unscheduledPool.isNotEmpty()) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    if (pickingTaskForSlot == null) "📥 کارهای زمان‌بندی‌نشده (یکی را انتخاب کن و روی ساعت بزن):"
                                    else "👇 حالا روی هر ساعت پایین بزن تا «${pickingTaskForSlot!!.title}» آنجا چیده شود:",
                                    fontSize = 11.sp,
                                    color = if (pickingTaskForSlot != null) AmberWarm else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(unscheduledPool, key = { it.id }) { t ->
                                        FilterChip(
                                            selected = pickingTaskForSlot?.id == t.id,
                                            onClick = { pickingTaskForSlot = if (pickingTaskForSlot?.id == t.id) null else t },
                                            label = { Text(t.title, fontSize = 11.sp, maxLines = 1) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    items((6..23).toList()) { hour ->
                        val hh = "%02d:00".format(hour)
                        val slotTasks = startEndPairs.filter { it.second / 60 == hour }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (pickingTaskForSlot != null) TealDeep.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                                )
                                .clickable {
                                    pickingTaskForSlot?.let { t ->
                                        vm.scheduleTaskAtHour(t, selectedKey, hh, enableReminder = true)
                                        pickingTaskForSlot = null
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                JalaliDate.toPersianDigits(hh),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(46.dp).padding(top = 4.dp)
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (slotTasks.isEmpty()) {
                                    Text(
                                        if (pickingTaskForSlot != null) "+ چیدن در ساعت ${JalaliDate.toPersianDigits(hh)}" else "— آزاد —",
                                        fontSize = 11.sp,
                                        color = if (pickingTaskForSlot != null) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    )
                                } else {
                                    slotTasks.forEach { (task, sMin, eMin) ->
                                        val hasConflict = startEndPairs.any { other ->
                                            other.first.id != task.id && sMin < other.third && eMin > other.second
                                        }
                                        val endStr = "%02d:%02d".format((eMin / 60) % 24, eMin % 60)
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (hasConflict) RoseAlert.copy(alpha = 0.22f) else TealDeep.copy(alpha = 0.30f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    Text(task.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                                    Text(
                                                        "${JalaliDate.toPersianDigits(task.scheduledStart)}–${JalaliDate.toPersianDigits(endStr)}",
                                                        fontSize = 10.sp,
                                                        color = TealNeon
                                                    )
                                                }
                                                if (hasConflict) {
                                                    Text("⚠️ تداخل زمانی با کار دیگر", fontSize = 10.sp, color = RoseAlert, fontWeight = FontWeight.Bold)
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    SmallTimeBtn("↑ -۱س") { vm.shiftTaskTime(task, -60) }
                                                    SmallTimeBtn("↓ +۱س") { vm.shiftTaskTime(task, 60) }
                                                    SmallTimeBtn("-۳۰د") { vm.resizeTaskDuration(task, -30) }
                                                    SmallTimeBtn("+۳۰د") { vm.resizeTaskDuration(task, 30) }
                                                    SmallTimeBtn(if (task.reminderEnabled) "🔔" else "🔕") { vm.toggleTaskReminder(task) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ═══ TAPPED DAY PLAN & PROGRESS STATS MODAL BOTTOM SHEET ═══
    if (showDayDetailSheet) {
        val dayInfo = SecularIranCalendar.getDayInfo(selectedDate)
        var sheetQuickDraft by remember(selectedKey) { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showDayDetailSheet = false },
            containerColor = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "📅 برنامه ${JalaliDate.formatDay(selectedDate)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (dayInfo.occasions.isNotEmpty()) {
                            Text(
                                dayInfo.occasions.first(),
                                fontSize = 11.sp,
                                color = if (dayInfo.isOfficialHoliday) RoseAlert else AmberWarm
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = { showDayDetailSheet = false; calMode = 2 },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("⏰ تایم‌لاین", fontSize = 11.sp)
                    }
                }

                // Rich Daily Completion Stats Card
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DayStatsStrip(
                            doneCount = doneCountSelected,
                            totalCount = totalCountSelected,
                            completionPct = completionPctSelected,
                            estMinutes = estMinSelected,
                            actualMinutes = actualMinSelected
                        )
                    }
                }

                // Quick-Add straight onto the tapped day
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = sheetQuickDraft,
                        onValueChange = { sheetQuickDraft = it },
                        placeholder = { Text("کار جدید برای این روز (مثلاً ۱۷:۳۰ مطالعه #عمیق)...", fontSize = 11.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    FilledIconButton(onClick = {
                        if (sheetQuickDraft.isNotBlank()) {
                            vm.addQuickTask(sheetQuickDraft, toInbox = false, targetDateKey = selectedKey)
                            sheetQuickDraft = ""
                        }
                    }) { Icon(Icons.Rounded.Add, "افزودن") }
                }

                // Task List for tapped day
                if (tasksForSelectedDay.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "برای این روز هنوز کاری ثبت نشده است.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(tasksForSelectedDay, key = { it.id }) { task ->
                            CalendarDayTaskRow(
                                task = task,
                                onToggle = { vm.toggleTaskComplete(task) },
                                onNextDay = { vm.moveTaskToDate(task, JalaliDate.addDays(selectedDate, 1).key()) },
                                onOpenTimeline = { showDayDetailSheet = false; calMode = 2 }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayStatsStrip(
    doneCount: Int,
    totalCount: Int,
    completionPct: Int,
    estMinutes: Int,
    actualMinutes: Int
) {
    val ratio = if (totalCount > 0) doneCount.toFloat() / totalCount.toFloat() else 0f
    val barColor = when {
        totalCount == 0 -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
        completionPct == 100 -> EmeraldOk
        completionPct >= 50 -> TealNeon
        else -> AmberWarm
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (totalCount == 0) "هنوز برنامه‌ای ثبت نشده"
                else "پیشرفت روز: ${JalaliDate.toPersianDigits(completionPct)}٪ انجام شده",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = barColor
            )
            Text(
                "${JalaliDate.toPersianDigits(doneCount)} از ${JalaliDate.toPersianDigits(totalCount)} کار",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(6.dp)),
            color = barColor
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatMiniBox("انجام‌شده", "${JalaliDate.toPersianDigits(doneCount)}/${JalaliDate.toPersianDigits(totalCount)}", EmeraldOk, Modifier.weight(1f))
            StatMiniBox("زمان برنامه", "${JalaliDate.toPersianDigits(estMinutes)} د", TealNeon, Modifier.weight(1f))
            StatMiniBox("تمرکز واقعی", "${JalaliDate.toPersianDigits(actualMinutes)} د", AmberWarm, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatMiniBox(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.12f),
        modifier = modifier
    ) {
        Column(Modifier.padding(vertical = 6.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = tint)
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmallTimeBtn(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
    ) {
        Text(label, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
    }
}

@Composable
private fun CalendarDayTaskRow(
    task: TaskEntity,
    onToggle: () -> Unit,
    onNextDay: () -> Unit,
    onOpenTimeline: () -> Unit
) {
    val subs = remember(task.subtasksRaw) { parseSubtasks(task.subtasksRaw) }
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = task.completed, onCheckedChange = { onToggle() })
            Column(Modifier.weight(1f)) {
                Text(
                    task.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None
                )
                val subInfo = if (subs.isNotEmpty()) " • ${JalaliDate.toPersianDigits(subs.count { it.done })}/${JalaliDate.toPersianDigits(subs.size)} زیرکار" else ""
                Text(
                    "${if (task.scheduledStart.isNotBlank()) "⏰ ${JalaliDate.toPersianDigits(task.scheduledStart)} • " else ""}${JalaliDate.toPersianDigits(task.estMinutes)} دقیقه$subInfo",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onOpenTimeline, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("تایم‌لاین", fontSize = 10.sp) }
            TextButton(onClick = onNextDay, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("فردا", fontSize = 10.sp) }
        }
    }
}
