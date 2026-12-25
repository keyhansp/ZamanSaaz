package ir.zamansaz.pro.ui.screens

import androidx.compose.foundation.background
import kotlinx.coroutines.delay
import ir.zamansaz.pro.ui.components.WheelTimePickerDialog
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.data.model.*
import ir.zamansaz.pro.ui.theme.*
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.util.SecularIranCalendar
import ir.zamansaz.pro.viewmodel.FranklinVirtues
import ir.zamansaz.pro.viewmodel.PlannerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClarityTodayScreen(
    vm: PlannerViewModel,
    onStartMicroFocus: (Long?) -> Unit,
    onStartFocus: (Long?) -> Unit,
    onOpenShutdown: () -> Unit
) {
    val tasks by vm.tasks.collectAsState()
    val projects by vm.projects.collectAsState()
    val templates by vm.templates.collectAsState()
    val habits by vm.habits.collectAsState()
    val workHours by vm.workHours.collectAsState()
    val calmMode by vm.calmMode.collectAsState()
    val dayThemes by vm.dayThemes.collectAsState()
    val morningIntention by vm.morningIntention.collectAsState()
    val virtueIdx by vm.franklinVirtueIdx.collectAsState()
    val virtueChecks by vm.franklinWeekChecks.collectAsState()

    val today = remember { JalaliDate.today() }
    val todayKey = remember { today.key() }
    val tomorrowKey = remember { JalaliDate.addDays(today, 1).key() }

    var subView by remember { mutableIntStateOf(0) } // 0=Today, 1=Upcoming 14d, 2=Inbox, 3=Projects
    var quickInput by remember { mutableStateOf("") }
    var captureDest by remember { mutableIntStateOf(0) } // 0=Today, 1=Tomorrow, 2=Inbox
    var captureQuickTime by remember { mutableStateOf("") }
    var showCaptureWheelTimePicker by remember { mutableStateOf(false) }
    var captureQuickTag by remember { mutableStateOf("") }
    var activeTagFilter by remember { mutableStateOf<String?>(null) }

    var showTriageDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var selectedProjectId by remember { mutableStateOf<Long?>(null) }
    var selectedAreaFilter by remember { mutableStateOf<String?>(null) }
    var showNewHabitDialog by remember { mutableStateOf(false) }
    var reorderMode by remember { mutableStateOf(false) }
    var showTemplatesDialog by remember { mutableStateOf(false) }

    val projectMap = remember(projects) { projects.associateBy { it.id } }

    val allUsedTags = remember(tasks) {
        val defaults = listOf("#۵دقیقه‌ای", "#تلفنی", "#بیرون", "#انرژی‌کم")
        val fromTasks = tasks.flatMap { parseTags(it.tags) }
        (defaults + fromTasks).distinct()
    }

    val inboxTasks = remember(tasks) { tasks.filter { !it.completed && it.isInbox } }
    val overdueTasks = remember(tasks, todayKey) {
        tasks.filter { !it.completed && !it.isInbox && it.scheduledDateJalali.isNotBlank() && it.scheduledDateJalali < todayKey }
    }
    val todayTasks = remember(tasks, todayKey, activeTagFilter) {
        tasks.filter { !it.isInbox && (it.scheduledDateJalali == todayKey || it.scheduledDateJalali.isBlank()) }
            .filter { t -> activeTagFilter == null || parseTags(t.tags).contains(activeTagFilter) }
            .sortedWith(compareBy<TaskEntity> { it.completed }.thenBy { if (it.sortOrder > 0) it.sortOrder else Int.MAX_VALUE }.thenByDescending { it.isMIT }.thenBy { it.scheduledStart.ifBlank { "99:99" } })
    }

    val plannedMinsToday = todayTasks.filter { !it.completed }.sumOf { it.estMinutes }
    val availableMins = workHours * 60
    val loadRatio = (plannedMinsToday.toFloat() / availableMins.coerceAtLeast(60).toFloat()).coerceIn(0f, 1.5f)
    val overbooked = plannedMinsToday > availableMins

    val completedWithActual = tasks.filter { it.completed && it.actualMinutes > 0 && it.estMinutes > 0 }
    val realismPct = if (completedWithActual.isNotEmpty()) {
        val avgErr = completedWithActual.map {
            val ratio = it.actualMinutes.toFloat() / it.estMinutes.toFloat()
            (1f - kotlin.math.abs(1f - ratio)).coerceIn(0f, 1f)
        }.average()
        (avgErr * 100).toInt()
    } else null

    Column(Modifier.fillMaxSize()) {
        // Top 4-Pill Clarity Switcher: Today | Upcoming | Inbox | Projects
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                FilterChip(
                    selected = subView == 0,
                    onClick = { subView = 0 },
                    label = { Text("☀️ امروز (${JalaliDate.toPersianDigits(todayTasks.count { !it.completed })})", fontSize = 11.sp) }
                )
            }
            item {
                FilterChip(
                    selected = subView == 1,
                    onClick = { subView = 1 },
                    label = { Text("🗓️ پیش‌رو (۱۴ روز)", fontSize = 11.sp) }
                )
            }
            item {
                FilterChip(
                    selected = subView == 2,
                    onClick = { subView = 2 },
                    label = { Text("📥 اینباکس (${JalaliDate.toPersianDigits(inboxTasks.size)})", fontSize = 11.sp) }
                )
            }
            item {
                FilterChip(
                    selected = subView == 3,
                    onClick = { subView = 3; selectedProjectId = null },
                    label = { Text("📁 پروژه‌ها (${JalaliDate.toPersianDigits(projects.size)})", fontSize = 11.sp) }
                )
            }
        }

        when (subView) {
            // ═══════════════════════════════ VIEW 0: CALM TODAY ═══════════════════════════════
            0 -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
            ) {
                // Header: Date + Daily Completion Progress Chart (Donut % + Completed Tasks List)
                item {
                    val totalTodayCount = todayTasks.size
                    val doneTodayList = todayTasks.filter { it.completed }
                    val doneTodayCount = doneTodayList.size
                    val completionRatio = if (totalTodayCount > 0) doneTodayCount.toFloat() / totalTodayCount.toFloat() else 0f
                    val completionPct = (completionRatio * 100f).toInt()
                    val totalSpentTodayMin = todayTasks.sumOf { it.actualMinutes }

                    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text(JalaliDate.todayFormatted(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    val todayTheme = dayThemes.getOrNull(vm.todayPersianWeekdayIndex()).orEmpty()
                                    if (todayTheme.isNotBlank()) {
                                        Text("🎯 تم امروز: $todayTheme", fontSize = 11.sp, color = TealNeon)
                                    }
                                }
                                IconButton(onClick = onOpenShutdown) {
                                    Icon(Icons.Rounded.NightsStay, "مراسم پایان روز", tint = AmberWarm)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // Circular Donut Progress Chart
                                Box(
                                    modifier = Modifier.size(78.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    val arcColor = when {
                                        completionPct >= 100 && totalTodayCount > 0 -> EmeraldOk
                                        completionPct >= 50 -> TealNeon
                                        else -> AmberWarm
                                    }
                                    Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                                        val strokeWidth = 9.dp.toPx()
                                        drawArc(
                                            color = trackColor,
                                            startAngle = -90f,
                                            sweepAngle = 360f,
                                            useCenter = false,
                                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                        )
                                        if (completionRatio > 0f) {
                                            drawArc(
                                                color = arcColor,
                                                startAngle = -90f,
                                                sweepAngle = 360f * completionRatio.coerceIn(0f, 1f),
                                                useCenter = false,
                                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                            )
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            "${JalaliDate.toPersianDigits(completionPct)}٪",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 16.sp,
                                            color = if (completionPct >= 100 && totalTodayCount > 0) EmeraldOk else TealNeon
                                        )
                                        Text(
                                            "انجام‌شده",
                                            fontSize = 8.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                // Daily Progress Summary
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        if (totalTodayCount == 0) {
                                            "هنوز کاری برای امروز ثبت نشده"
                                        } else {
                                            "پیشرفت امروز: ${JalaliDate.toPersianDigits(doneTodayCount)} از ${JalaliDate.toPersianDigits(totalTodayCount)} کار"
                                        },
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    LinearProgressIndicator(
                                        progress = { completionRatio.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)),
                                        color = if (completionPct >= 100 && totalTodayCount > 0) EmeraldOk else TealNeon
                                    )
                                    if (totalSpentTodayMin > 0) {
                                        Text(
                                            "⏱ زمان صرف‌شده امروز: ${JalaliDate.toPersianDigits(totalSpentTodayMin)} دقیقه",
                                            fontSize = 11.sp,
                                            color = AmberWarm,
                                            fontWeight = FontWeight.Medium
                                        )
                                    } else if (totalTodayCount > 0 && doneTodayCount == totalTodayCount) {
                                        Text("🎉 تمام کارهای امروز با موفقیت انجام شد!", fontSize = 11.sp, color = EmeraldOk, fontWeight = FontWeight.SemiBold)
                                    } else if (totalTodayCount > 0) {
                                        val rem = totalTodayCount - doneTodayCount
                                        Text("${JalaliDate.toPersianDigits(rem)} کار باقی‌مانده برای امروز", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }

                            // Compact list of tasks completed today
                            if (doneTodayList.isNotEmpty()) {
                                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                Text(
                                    "✅ کارهای انجام‌شده امروز:",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldOk
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(doneTodayList, key = { "done_chip_${it.id}" }) { doneTask ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = EmeraldOk.copy(alpha = 0.14f)
                                        ) {
                                            Row(
                                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Rounded.CheckCircle, null, tint = EmeraldOk, modifier = Modifier.size(13.dp))
                                                Text(
                                                    doneTask.title,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.widthIn(max = 150.dp)
                                                )
                                                if (doneTask.actualMinutes > 0) {
                                                    Text(
                                                        "(${JalaliDate.toPersianDigits(doneTask.actualMinutes)} د)",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = AmberWarm
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Morning Overdue Triage Banner
                if (overdueTasks.isNotEmpty()) {
                    item {
                        Card(
                            onClick = { showTriageDialog = true },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = AmberWarm.copy(alpha = 0.16f))
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("🌅 ${JalaliDate.toPersianDigits(overdueTasks.size)} کار عقب‌افتاده داری", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AmberWarm)
                                    Text("تصفیه ۲ دقیقه‌ای: امروز / فردا / حذف", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                FilledTonalButton(onClick = { showTriageDialog = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                    Text("تصفیه", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                // 2-Second Quick Capture with Inline Chips (Date, Time, Tag)
                item {
                    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = quickInput,
                                    onValueChange = { quickInput = it },
                                    placeholder = { Text("مثلاً: فردا ۱۷:۳۰ تماس #تلفنی !فوری هر هفته", fontSize = 11.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                FilledIconButton(
                                    onClick = {
                                        if (quickInput.isNotBlank()) {
                                            val destDate = if (captureDest == 1) tomorrowKey else todayKey
                                            vm.addQuickTask(
                                                rawInput = quickInput,
                                                toInbox = captureDest == 2,
                                                targetDateKey = destDate,
                                                explicitTime = captureQuickTime,
                                                tags = captureQuickTag
                                            )
                                            quickInput = ""
                                            captureQuickTime = ""
                                            captureQuickTag = ""
                                        }
                                    }
                                ) { Icon(Icons.Rounded.Add, "افزودن") }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                item { FilterChip(selected = captureDest == 0, onClick = { captureDest = 0 }, label = { Text("☀️ امروز", fontSize = 10.sp) }) }
                                item { FilterChip(selected = captureDest == 1, onClick = { captureDest = 1 }, label = { Text("📅 فردا", fontSize = 10.sp) }) }
                                item { FilterChip(selected = captureDest == 2, onClick = { captureDest = 2 }, label = { Text("📥 اینباکس", fontSize = 10.sp) }) }
                                item {
                                    FilterChip(
                                        selected = captureQuickTime.isNotBlank(),
                                        onClick = { showCaptureWheelTimePicker = true },
                                        label = {
                                            Text(
                                                if (captureQuickTime.isBlank()) "⏰ تنظیم ساعت" else "⏰ ${JalaliDate.toPersianDigits(captureQuickTime)}",
                                                fontSize = 10.sp
                                            )
                                        }
                                    )
                                }
                                items(listOf("#۵دقیقه‌ای", "#تلفنی", "#بیرون")) { tg ->
                                    FilterChip(
                                        selected = captureQuickTag == tg,
                                        onClick = { captureQuickTag = if (captureQuickTag == tg) "" else tg },
                                        label = { Text(tg, fontSize = 10.sp) }
                                    )
                                }
                            }
                        }
                    }
                }

                // #Tag Filter + Reorder + Templates Strip
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = reorderMode,
                                onClick = { reorderMode = !reorderMode },
                                label = { Text(if (reorderMode) "✓ پایان چیدمان" else "↕️ مرتب‌سازی", fontSize = 10.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { showTemplatesDialog = true },
                                label = { Text("📋 قالب‌ها (${JalaliDate.toPersianDigits(templates.size)})", fontSize = 10.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = activeTagFilter == null,
                                onClick = { activeTagFilter = null },
                                label = { Text("همه تگ‌ها", fontSize = 10.sp) }
                            )
                        }
                        items(allUsedTags) { tg ->
                            FilterChip(
                                selected = activeTagFilter == tg,
                                onClick = { activeTagFilter = if (activeTagFilter == tg) null else tg },
                                label = { Text(tg, fontSize = 10.sp) }
                            )
                        }
                    }
                }

                // Today's Swipeable Task Cards
                if (todayTasks.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.CheckCircleOutline, null, tint = TealNeon, modifier = Modifier.size(38.dp))
                                Text("امروزت خلوت و آرام است", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("از کادر بالا یک کار اضافه کن یا از اینباکس انتخاب کن.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    items(todayTasks.indices.toList(), key = { idx -> todayTasks[idx].id }) { idx ->
                        val task = todayTasks[idx]
                        if (reorderMode) {
                            ClarityTaskCard(
                                task = task,
                                project = task.projectId?.let { projectMap[it] },
                                onToggleComplete = { vm.toggleTaskComplete(task) },
                                onToggleReminder = { vm.toggleTaskReminder(task) },
                                onStartWorkTimer = { vm.startTaskWorkTimer(task) },
                                onFinishWorkTimer = { vm.finishTaskWorkTimer(task) },
                                onStartFocus = { onStartFocus(task.id) },
                                onStartMicro = { onStartMicroFocus(task.id) },
                                onToggleSubtask = { subIdx -> vm.toggleSubtask(task, subIdx) },
                                onAddSubtask = { subTitle -> vm.addSubtask(task, subTitle) },
                                onEdit = { editingTask = task },
                                reorderMode = true,
                                canMoveUp = idx > 0,
                                canMoveDown = idx < todayTasks.lastIndex,
                                onMoveUp = { vm.moveTaskOrder(todayTasks, idx, idx - 1) },
                                onMoveDown = { vm.moveTaskOrder(todayTasks, idx, idx + 1) }
                            )
                        } else {
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                when (value) {
                                    SwipeToDismissBoxValue.StartToEnd -> {
                                        vm.toggleTaskComplete(task)
                                        false
                                    }
                                    SwipeToDismissBoxValue.EndToStart -> {
                                        vm.triageMoveToTomorrow(task)
                                        false
                                    }
                                    SwipeToDismissBoxValue.Settled -> false
                                }
                            }
                        )
                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {
                                val dir = dismissState.dismissDirection
                                val bg = when (dir) {
                                    SwipeToDismissBoxValue.StartToEnd -> EmeraldOk.copy(alpha = 0.30f)
                                    SwipeToDismissBoxValue.EndToStart -> AmberWarm.copy(alpha = 0.30f)
                                    else -> Color.Transparent
                                }
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(bg)
                                        .padding(horizontal = 18.dp),
                                    contentAlignment = if (dir == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
                                ) {
                                    Text(
                                        if (dir == SwipeToDismissBoxValue.StartToEnd) "✓ انجام شد" else "📅 انتقال به فردا",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = Color.White
                                    )
                                }
                            },
                            content = {
                                ClarityTaskCard(
                                    task = task,
                                    project = task.projectId?.let { projectMap[it] },
                                    onToggleComplete = { vm.toggleTaskComplete(task) },
                                    onToggleReminder = { vm.toggleTaskReminder(task) },
                                    onStartWorkTimer = { vm.startTaskWorkTimer(task) },
                                    onFinishWorkTimer = { vm.finishTaskWorkTimer(task) },
                                    onStartFocus = { onStartFocus(task.id) },
                                    onStartMicro = { onStartMicroFocus(task.id) },
                                    onToggleSubtask = { subIdx -> vm.toggleSubtask(task, subIdx) },
                                    onAddSubtask = { subTitle -> vm.addSubtask(task, subTitle) },
                                    onEdit = { editingTask = task }
                                )
                            }
                        )
                        }
                    }
                }

                // Collapsible Advanced Methods Drawer
                item {
                    Surface(
                        onClick = { vm.setCalmMode(!calmMode) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (calmMode) "✨ نمایش ابزارهای پیشرفته (عادت‌ها و فرانکلین)" else "🧘 بازگشت به نمای ساده و آرام",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TealNeon
                            )
                            Icon(if (calmMode) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, null, tint = TealNeon)
                        }
                    }
                }

                if (!calmMode) {
                    item {
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("🔥 عادت‌های روزانه (۶۶ روزه)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    TextButton(onClick = { showNewHabitDialog = true }) { Text("+ عادت", fontSize = 11.sp) }
                                }
                                if (habits.isEmpty()) {
                                    Text("هنوز عادتی ثبت نکرده‌ای.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    habits.forEach { h ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = h.completedToday, onCheckedChange = { vm.toggleHabit(h) })
                                            Column(Modifier.weight(1f)) {
                                                Text(h.title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                                Text("${JalaliDate.toPersianDigits(h.daysDone)} روز از ۶۶", fontSize = 10.sp, color = TealNeon)
                                            }
                                            IconButton(onClick = { vm.deleteHabit(h) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Rounded.DeleteOutline, null, tint = RoseAlert, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        var intentDraft by remember(morningIntention) { mutableStateOf(morningIntention) }
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("🪶 پرسش صبحگاهی فرانکلین", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AmberWarm)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = intentDraft,
                                        onValueChange = { intentDraft = it },
                                        placeholder = { Text("امروز چه کار ارزشمندی انجام می‌دهم؟", fontSize = 11.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(onClick = { vm.saveMorningIntention(intentDraft) }) { Text("ثبت", fontSize = 11.sp) }
                                }
                                val v = FranklinVirtues.list[virtueIdx.coerceIn(0, FranklinVirtues.list.lastIndex)]
                                Text("فضیلت هفته: $v", fontSize = 11.sp, color = TealNeon)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    JalaliDate.shortWeekDays.forEachIndexed { idx, wd ->
                                        val ok = virtueChecks.getOrNull(idx) == true
                                        FilterChip(selected = ok, onClick = { vm.toggleFranklinDayCheck(idx) }, label = { Text(wd, fontSize = 10.sp) })
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ═══════════════════════════════ VIEW 1: UPCOMING 14-DAY STREAM ═══════════════════════════════
            1 -> {
                val next14Days = remember(today) { List(14) { offset -> JalaliDate.addDays(today, offset) } }
                val dayNames = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                ) {
                    items(next14Days, key = { it.key() }) { day ->
                        val dKey = day.key()
                        val dow = JalaliDate.dayOfWeekIndex(day)
                        val info = SecularIranCalendar.getDayInfo(day)
                        val dayTasks = tasks.filter { !it.isInbox && it.scheduledDateJalali == dKey }
                        val tagLabel = when (dKey) {
                            todayKey -> "امروز • "
                            tomorrowKey -> "فردا • "
                            else -> ""
                        }

                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (info.isOfficialHoliday) RoseAlert.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface
                            )
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "$tagLabel${dayNames[dow]}، ${JalaliDate.formatDay(day)}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = if (info.isOfficialHoliday) RoseAlert else TealNeon
                                    )
                                    Text(
                                        "${JalaliDate.toPersianDigits(dayTasks.count { !it.completed })} کار",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (info.occasions.isNotEmpty()) {
                                    Text(
                                        info.occasions.first(),
                                        fontSize = 10.sp,
                                        color = if (info.isOfficialHoliday) RoseAlert else AmberWarm
                                    )
                                }
                                if (dayTasks.isEmpty()) {
                                    Text("بدون کار زمان‌بندی‌شده", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                                } else {
                                    dayTasks.forEach { t ->
                                        Row(
                                            Modifier.fillMaxWidth().clickable { editingTask = t }.padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(checked = t.completed, onCheckedChange = { vm.toggleTaskComplete(t) }, modifier = Modifier.size(30.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                t.title,
                                                fontSize = 12.sp,
                                                textDecoration = if (t.completed) TextDecoration.LineThrough else TextDecoration.None,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (t.scheduledStart.isNotBlank()) {
                                                Text(JalaliDate.toPersianDigits(t.scheduledStart), fontSize = 10.sp, color = TealNeon)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ═══════════════════════════════ VIEW 2: GTD INBOX ═══════════════════════════════
            2 -> {
                var inboxDraft by remember { mutableStateOf("") }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                ) {
                    item {
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("📥 صندوق ورودی (تخلیه سریع ذهن)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TealNeon)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = inboxDraft,
                                        onValueChange = { inboxDraft = it },
                                        placeholder = { Text("یادداشت یا کار خام...", fontSize = 12.sp) },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledIconButton(onClick = {
                                        if (inboxDraft.isNotBlank()) {
                                            vm.addQuickTask(inboxDraft, toInbox = true)
                                            inboxDraft = ""
                                        }
                                    }) { Icon(Icons.Rounded.Add, "افزودن به اینباکس") }
                                }
                            }
                        }
                    }
                    if (inboxTasks.isEmpty()) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                                Text("✨ اینباکس خالی است (Inbox Zero)", fontWeight = FontWeight.Bold, color = TealNeon)
                            }
                        }
                    } else {
                        items(inboxTasks, key = { it.id }) { task ->
                            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(task.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                        IconButton(onClick = { editingTask = task }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Rounded.Edit, "ویرایش", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilledTonalButton(onClick = { vm.triageMoveToToday(task) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("☀️ امروز", fontSize = 11.sp) }
                                        OutlinedButton(onClick = { vm.triageMoveToTomorrow(task) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("📅 فردا", fontSize = 11.sp) }
                                        Spacer(Modifier.weight(1f))
                                        IconButton(onClick = { vm.deleteTask(task) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.DeleteOutline, "حذف", tint = RoseAlert, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ═══════════════════════════════ VIEW 3: PROJECTS HIERARCHY ═══════════════════════════════
            3 -> {
                val activeProject = selectedProjectId?.let { projectMap[it] }
                if (activeProject != null) {
                    var projectTaskDraft by remember { mutableStateOf("") }
                    var projectNotesDraft by remember(activeProject.id) { mutableStateOf(activeProject.notes) }
                    val projTasks = tasks.filter { it.projectId == activeProject.id }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                    ) {
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(onClick = { selectedProjectId = null }) {
                                    Icon(Icons.Rounded.ArrowForward, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("بازگشت به پروژه‌ها", fontSize = 12.sp)
                                }
                                IconButton(onClick = { vm.deleteProject(activeProject); selectedProjectId = null }) {
                                    Icon(Icons.Rounded.DeleteOutline, "حذف پروژه", tint = RoseAlert)
                                }
                            }
                        }
                        item {
                            val area = LifeArea.entries.find { it.code == activeProject.area } ?: LifeArea.WORK
                            Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${area.emoji} ${activeProject.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TealNeon)
                                    OutlinedTextField(
                                        value = projectNotesDraft,
                                        onValueChange = { projectNotesDraft = it },
                                        label = { Text("یادداشت‌ها و لینک‌های پروژه") },
                                        minLines = 2,
                                        maxLines = 4,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        FilledTonalButton(onClick = { vm.updateProject(activeProject.copy(notes = projectNotesDraft)) }) {
                                            Text("ذخیره یادداشت", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = projectTaskDraft,
                                    onValueChange = { projectTaskDraft = it },
                                    placeholder = { Text("افزودن کار به این پروژه...", fontSize = 12.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                FilledIconButton(onClick = {
                                    if (projectTaskDraft.isNotBlank()) {
                                        vm.addQuickTask(projectTaskDraft, toInbox = false, projectId = activeProject.id, targetDateKey = todayKey)
                                        projectTaskDraft = ""
                                    }
                                }) { Icon(Icons.Rounded.Add, "افزودن") }
                            }
                        }
                        items(projTasks, key = { it.id }) { task ->
                            ClarityTaskCard(
                                task = task,
                                project = activeProject,
                                onToggleComplete = { vm.toggleTaskComplete(task) },
                                onToggleReminder = { vm.toggleTaskReminder(task) },
                                onStartWorkTimer = { vm.startTaskWorkTimer(task) },
                                onFinishWorkTimer = { vm.finishTaskWorkTimer(task) },
                                onStartFocus = { onStartFocus(task.id) },
                                onStartMicro = { onStartMicroFocus(task.id) },
                                onToggleSubtask = { idx -> vm.toggleSubtask(task, idx) },
                                onAddSubtask = { subTitle -> vm.addSubtask(task, subTitle) },
                                onEdit = { editingTask = task }
                            )
                        }
                    }
                } else {
                    val filteredProjects = if (selectedAreaFilter == null) projects else projects.filter { it.area == selectedAreaFilter }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
                    ) {
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("📁 حوزه‌های زندگی و پروژه‌ها", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                FilledTonalButton(onClick = { showNewProjectDialog = true }) {
                                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("پروژه جدید", fontSize = 11.sp)
                                }
                            }
                        }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item { FilterChip(selected = selectedAreaFilter == null, onClick = { selectedAreaFilter = null }, label = { Text("همه", fontSize = 11.sp) }) }
                                items(LifeArea.entries) { area ->
                                    FilterChip(selected = selectedAreaFilter == area.code, onClick = { selectedAreaFilter = area.code }, label = { Text("${area.emoji} ${area.label}", fontSize = 11.sp) })
                                }
                            }
                        }
                        if (filteredProjects.isEmpty()) {
                            item {
                                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                    Text("پروژه‌ای ساخته نشده. با «پروژه جدید» کارهایت را دسته‌بندی کن.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            items(filteredProjects, key = { it.id }) { proj ->
                                val pTasks = tasks.filter { it.projectId == proj.id }
                                val doneCount = pTasks.count { it.completed }
                                val prog = if (pTasks.isNotEmpty()) doneCount.toFloat() / pTasks.size.toFloat() else 0f
                                val area = LifeArea.entries.find { it.code == proj.area } ?: LifeArea.WORK
                                Card(
                                    onClick = { selectedProjectId = proj.id },
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("${area.emoji} ${proj.name}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                            Text("${JalaliDate.toPersianDigits(doneCount)} / ${JalaliDate.toPersianDigits(pTasks.size)}", fontSize = 11.sp, color = TealNeon, fontWeight = FontWeight.Bold)
                                        }
                                        LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp)), color = TealNeon)
                                        if (proj.notes.isNotBlank()) {
                                            Text(proj.notes, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

    // Morning Overdue Triage Dialog
    if (showTriageDialog) {
        AlertDialog(
            onDismissRequest = { showTriageDialog = false },
            title = { Text("🌅 تصفیه ۲ دقیقه‌ای کارهای عقب‌افتاده") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (overdueTasks.isEmpty()) {
                        Text("همه کارهای عقب‌افتاده تصفیه شدند! ✨")
                    } else {
                        overdueTasks.forEach { task ->
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(task.title, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilledTonalButton(onClick = { vm.triageMoveToToday(task) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("☀️ امروز", fontSize = 10.sp) }
                                        OutlinedButton(onClick = { vm.triageMoveToTomorrow(task) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("📅 فردا", fontSize = 10.sp) }
                                        IconButton(onClick = { vm.deleteTask(task) }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Rounded.DeleteOutline, "حذف", tint = RoseAlert, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (overdueTasks.isNotEmpty()) {
                    Button(onClick = { vm.triageMoveAllOverdueToToday(); showTriageDialog = false }) { Text("انتقال همه به امروز") }
                }
            },
            dismissButton = { TextButton(onClick = { showTriageDialog = false }) { Text("بستن") } }
        )
    }

    // New Project Dialog
    if (showNewProjectDialog) {
        var name by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var chosenArea by remember { mutableStateOf(LifeArea.WORK) }
        AlertDialog(
            onDismissRequest = { showNewProjectDialog = false },
            title = { Text("📁 ساخت پروژه جدید") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("نام پروژه") }, singleLine = true)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(LifeArea.entries) { a ->
                            FilterChip(selected = chosenArea == a, onClick = { chosenArea = a }, label = { Text("${a.emoji} ${a.label}", fontSize = 10.sp) })
                        }
                    }
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("یادداشت یا لینک (اختیاری)") }, minLines = 2)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) { vm.addProject(name, chosenArea, notes); showNewProjectDialog = false }
                }) { Text("ساخت پروژه") }
            },
            dismissButton = { TextButton(onClick = { showNewProjectDialog = false }) { Text("انصراف") } }
        )
    }

    // New Habit Dialog
    if (showNewHabitDialog) {
        var hTitle by remember { mutableStateOf("") }
        var hAnchor by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewHabitDialog = false },
            title = { Text("🔥 عادت جدید (۶۶ روزه)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = hTitle, onValueChange = { hTitle = it }, label = { Text("عنوان عادت") }, singleLine = true)
                    OutlinedTextField(value = hAnchor, onValueChange = { hAnchor = it }, label = { Text("لنگر زمانی (مثلاً بعد از صبحانه)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (hTitle.isNotBlank()) { vm.addHabit(hTitle, hAnchor); showNewHabitDialog = false }
                }) { Text("ثبت") }
            },
            dismissButton = { TextButton(onClick = { showNewHabitDialog = false }) { Text("انصراف") } }
        )
    }

    // Reusable Checklist Templates Dialog
    if (showTemplatesDialog) {
        var tplName by remember { mutableStateOf("") }
        var tplSubs by remember { mutableStateOf("") }
        var tplEst by remember { mutableStateOf("45") }
        AlertDialog(
            onDismissRequest = { showTemplatesDialog = false },
            title = { Text("📋 قالب‌ها و چک‌لیست‌های آماده") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (templates.isEmpty()) {
                        Text("هنوز قالبی نساخته‌ای. برای کارهای چندمرحله‌ای تکرارشونده (مثل چک‌لیست سفر یا انتشار پروژه) یک قالب بساز:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        templates.forEach { tpl ->
                            val subCount = parseSubtasks(tpl.subtasksRaw).size
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(tpl.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text("${JalaliDate.toPersianDigits(subCount)} زیرکار • ${JalaliDate.toPersianDigits(tpl.estMinutes)} دقیقه", fontSize = 10.sp, color = TealNeon)
                                    }
                                    FilledTonalButton(
                                        onClick = { vm.applyTemplateToDate(tpl, todayKey); showTemplatesDialog = false },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) { Text("+ امروز", fontSize = 10.sp) }
                                    IconButton(onClick = { vm.deleteTemplate(tpl) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, "حذف", tint = RoseAlert, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("ساخت قالب جدید:", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    OutlinedTextField(value = tplName, onValueChange = { tplName = it }, label = { Text("نام قالب (مثلاً چک‌لیست سفر)") }, singleLine = true)
                    OutlinedTextField(value = tplEst, onValueChange = { tplEst = it.filter { c -> c.isDigit() } }, label = { Text("مدت کل (دقیقه)") }, singleLine = true)
                    OutlinedTextField(value = tplSubs, onValueChange = { tplSubs = it }, label = { Text("زیرکارها (هر خط یک مورد)") }, minLines = 3, maxLines = 5)
                    Button(
                        onClick = {
                            if (tplName.isNotBlank()) {
                                vm.addTemplate(tplName, tplEst.toIntOrNull() ?: 45, tplSubs)
                                tplName = ""; tplSubs = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ذخیره قالب جدید") }
                }
            },
            confirmButton = { TextButton(onClick = { showTemplatesDialog = false }) { Text("بستن") } }
        )
    }

    if (showCaptureWheelTimePicker) {
        WheelTimePickerDialog(
            initialTime = captureQuickTime,
            title = "تنظیم ساعت کار",
            onDismiss = { showCaptureWheelTimePicker = false },
            onClear = { captureQuickTime = ""; showCaptureWheelTimePicker = false },
            onConfirm = { picked -> captureQuickTime = picked; showCaptureWheelTimePicker = false }
        )
    }

    // Full Rich Task Editor Dialog (Notes, Tags, Advance Reminder, Project, Recurrence, Subtasks)
    editingTask?.let { t ->
        var title by remember(t.id) { mutableStateOf(t.title) }
        var notes by remember(t.id) { mutableStateOf(t.notes) }
        var tags by remember(t.id) { mutableStateOf(t.tags) }
        var start by remember(t.id) { mutableStateOf(t.scheduledStart) }
        var showEditWheelTimePicker by remember(t.id) { mutableStateOf(false) }

        if (showEditWheelTimePicker) {
            WheelTimePickerDialog(
                initialTime = start,
                title = "تنظیم ساعت یادآور",
                onDismiss = { showEditWheelTimePicker = false },
                onClear = { start = ""; showEditWheelTimePicker = false },
                onConfirm = { picked -> start = picked; showEditWheelTimePicker = false }
            )
        }
        var est by remember(t.id) { mutableStateOf(t.estMinutes.toString()) }
        var leadMin by remember(t.id) { mutableIntStateOf(t.reminderLeadMinutes) }
        var projId by remember(t.id) { mutableStateOf(t.projectId) }
        var rec by remember(t.id) { mutableStateOf(RecurrenceType.entries.find { it.code == t.recurrenceRule } ?: RecurrenceType.NONE) }
        var newSub by remember(t.id) { mutableStateOf("") }
        val latestTask = tasks.find { it.id == t.id } ?: t

        AlertDialog(
            onDismissRequest = { editingTask = null },
            title = { Text("✏️ جزئیات، تگ و یادآور کار") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان کار") }, singleLine = true)
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("یادداشت یا لینک") }, minLines = 2)
                    OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("تگ‌ها (مثلاً #تلفنی #بیرون)") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showEditWheelTimePicker = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(56.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Schedule, null, tint = TealNeon, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (start.isBlank()) "انتخاب ساعت" else JalaliDate.toPersianDigits(start),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (start.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else TealNeon
                            )
                        }
                        OutlinedTextField(value = est, onValueChange = { est = it.filter { c -> c.isDigit() } }, label = { Text("مدت (دقیقه)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Text("زمان زنگ یادآور:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "سر وقت", 15 to "۱۵ د قبل", 60 to "۱ س قبل").forEach { (m, lbl) ->
                            FilterChip(selected = leadMin == m, onClick = { leadMin = m }, label = { Text(lbl, fontSize = 10.sp) })
                        }
                    }
                    Text("تکرار هوشمند:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(RecurrenceType.entries) { r ->
                            FilterChip(selected = rec == r, onClick = { rec = r }, label = { Text(r.label, fontSize = 10.sp) })
                        }
                    }
                    if (projects.isNotEmpty()) {
                        Text("پروژه:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { FilterChip(selected = projId == null, onClick = { projId = null }, label = { Text("بدون پروژه", fontSize = 10.sp) }) }
                            items(projects) { p ->
                                FilterChip(selected = projId == p.id, onClick = { projId = p.id }, label = { Text(p.name, fontSize = 10.sp) })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = newSub, onValueChange = { newSub = it }, label = { Text("+ زیرکار") }, singleLine = true, modifier = Modifier.weight(1f))
                        FilledTonalButton(onClick = {
                            if (newSub.isNotBlank()) { vm.addSubtask(latestTask, newSub); newSub = "" }
                        }) { Text("افزودن", fontSize = 11.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { vm.triageMoveToTomorrow(latestTask); editingTask = null }) { Text("📅 فردا", fontSize = 11.sp) }
                        TextButton(onClick = { vm.deleteTask(latestTask); editingTask = null }) { Text("حذف کار", color = RoseAlert, fontSize = 11.sp) }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.updateTask(
                        latestTask.copy(
                            title = title.trim().ifBlank { latestTask.title },
                            notes = notes.trim(),
                            tags = tags.trim(),
                            scheduledStart = start.trim(),
                            estMinutes = est.toIntOrNull()?.coerceIn(5, 480) ?: latestTask.estMinutes,
                            reminderLeadMinutes = leadMin,
                            projectId = projId,
                            recurrenceRule = rec.code
                        )
                    )
                    editingTask = null
                }) { Text("ذخیره") }
            },
            dismissButton = { TextButton(onClick = { editingTask = null }) { Text("بستن") } }
        )
    }
}

@Composable
private fun ClarityTaskCard(
    task: TaskEntity,
    project: ProjectEntity?,
    onToggleComplete: () -> Unit,
    onToggleReminder: () -> Unit,
    onStartWorkTimer: () -> Unit = {},
    onFinishWorkTimer: () -> Unit = {},
    onStartFocus: () -> Unit,
    onStartMicro: () -> Unit,
    onToggleSubtask: (Int) -> Unit,
    onAddSubtask: (String) -> Unit,
    onEdit: () -> Unit,
    reorderMode: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {}
) {
    val subs = remember(task.subtasksRaw) { parseSubtasks(task.subtasksRaw) }
    val tagList = remember(task.tags) { parseTags(task.tags) }
    var addingInlineSub by remember(task.id) { mutableStateOf(false) }
    var inlineSubDraft by remember(task.id) { mutableStateOf("") }

    // Live 1-second ticker when optional task stopwatch is running
    val isTiming = task.workStartedAtMs > 0L && !task.completed
    var nowMs by remember(task.workStartedAtMs, isTiming) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(task.workStartedAtMs, isTiming) {
        while (isTiming) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val elapsedSec = if (isTiming) ((nowMs - task.workStartedAtMs) / 1000L).coerceAtLeast(0L) else 0L
    val liveTimerLabel = remember(elapsedSec) {
        val m = elapsedSec / 60L
        val s = elapsedSec % 60L
        JalaliDate.toPersianDigits("%02d:%02d".format(m, s))
    }

    Card(
        onClick = onEdit,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isTiming -> TealDeep.copy(alpha = 0.24f)
                task.completed -> MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Free Checkbox: always works independently without requiring Start/Finish or logging minutes
                Checkbox(checked = task.completed, onCheckedChange = { onToggleComplete() })
                Column(Modifier.weight(1f)) {
                    Text(
                        task.title,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (task.completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (task.scheduledStart.isNotBlank()) {
                            Text("⏰ ${JalaliDate.toPersianDigits(task.scheduledStart)}", fontSize = 10.sp, color = TealNeon, fontWeight = FontWeight.Bold)
                        }
                        if (task.actualMinutes > 0) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (task.completed) EmeraldOk.copy(alpha = 0.16f) else AmberWarm.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    "⏱ ${JalaliDate.toPersianDigits(task.actualMinutes)} دقیقه انجام‌شده",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (task.completed) EmeraldOk else AmberWarm,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        } else {
                            Text("${JalaliDate.toPersianDigits(task.estMinutes)} دقیقه", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (project != null) {
                            Text("📁 ${project.name}", fontSize = 10.sp, color = AmberWarm, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (task.recurrenceRule != RecurrenceType.NONE.code) {
                            Text("🔁", fontSize = 10.sp)
                        }
                    }
                }
                if (reorderMode) {
                    IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "بالا", tint = if (canMoveUp) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f))
                    }
                    IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "پایین", tint = if (canMoveDown) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f))
                    }
                } else {
                    if (!task.completed) {
                        if (isTiming) {
                            FilledTonalButton(
                                onClick = onFinishWorkTimer,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = RoseAlert.copy(alpha = 0.22f),
                                    contentColor = RoseAlert
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Icon(Icons.Rounded.Stop, "پایان", modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("پایان $liveTimerLabel", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onStartWorkTimer,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = TealDeep.copy(alpha = 0.32f),
                                    contentColor = TealNeon
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.height(30.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, "شروع", modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("شروع", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    IconButton(onClick = onToggleReminder, modifier = Modifier.size(30.dp)) {
                        Icon(
                            if (task.reminderEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                            "یادآور",
                            tint = if (task.reminderEnabled) AmberWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
            if (tagList.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(start = 12.dp)) {
                    tagList.take(4).forEach { tg ->
                        Surface(shape = RoundedCornerShape(6.dp), color = TealDeep.copy(alpha = 0.20f)) {
                            Text(tg, fontSize = 9.sp, color = TealNeon, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
            }
            if (task.notes.isNotBlank()) {
                Text(task.notes, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
            }
            if (subs.isNotEmpty()) {
                Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    subs.forEachIndexed { idx, s ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onToggleSubtask(idx) }) {
                            Icon(
                                if (s.done) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                null,
                                tint = if (s.done) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(s.title, fontSize = 11.sp, textDecoration = if (s.done) TextDecoration.LineThrough else TextDecoration.None)
                        }
                    }
                }
            }
            if (!task.completed && !reorderMode) {
                if (addingInlineSub) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        OutlinedTextField(
                            value = inlineSubDraft,
                            onValueChange = { inlineSubDraft = it },
                            placeholder = { Text("عنوان زیرکار...", fontSize = 10.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            if (inlineSubDraft.isNotBlank()) {
                                onAddSubtask(inlineSubDraft)
                                inlineSubDraft = ""
                                addingInlineSub = false
                            }
                        }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Check, "افزودن", tint = TealNeon, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { addingInlineSub = false; inlineSubDraft = "" }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Close, "بستن", modifier = Modifier.size(16.dp))
                        }
                    }
                } else {
                    Text(
                        "+ زیرکار سریع",
                        fontSize = 10.sp,
                        color = TealNeon.copy(alpha = 0.85f),
                        modifier = Modifier.padding(start = 14.dp).clickable { addingInlineSub = true }
                    )
                }
            }
        }
    }
}
