package ir.zamansaz.pro.ui.screens

import androidx.compose.foundation.*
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.data.model.Chronotype
import ir.zamansaz.pro.data.model.RecurrenceType
import ir.zamansaz.pro.data.model.TaskEntity
import ir.zamansaz.pro.data.model.parseSubtasks
import ir.zamansaz.pro.service.DigitalWellbeingTracker
import ir.zamansaz.pro.service.DndFocusController
import ir.zamansaz.pro.service.FocusSoundMode
import ir.zamansaz.pro.ui.components.WheelTimePickerDialog
import ir.zamansaz.pro.ui.theme.*
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.util.SecularIranCalendar
import ir.zamansaz.pro.util.SystemHealthHelper
import ir.zamansaz.pro.viewmodel.FocusMode
import ir.zamansaz.pro.viewmodel.FranklinVirtues
import ir.zamansaz.pro.viewmodel.PlannerViewModel
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun TodayScreen(
    vm: PlannerViewModel,
    onStartMicroFocus: (Long) -> Unit,
    onStartFocus: (Long) -> Unit,
    onOpenShutdown: () -> Unit
) {
    val tasks by vm.tasks.collectAsState()
    val habits by vm.habits.collectAsState()
    val chrono by vm.chronotype.collectAsState()
    val workHours by vm.workHours.collectAsState()
    val energyLogs by vm.energyLogs.collectAsState()
    val dayThemes by vm.dayThemes.collectAsState()
    val morningIntention by vm.morningIntention.collectAsState()
    var morningDraft by remember(morningIntention) { mutableStateOf(morningIntention) }
    var editingMorning by remember { mutableStateOf(morningIntention.isBlank()) }

    var showAddHabitDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }

    val scheduled = tasks.filter { it.scheduledStart.isNotBlank() }.sortedBy { it.scheduledStart }
    val scheduledMin = scheduled.sumOf { it.estMinutes }
    val capacityPct = ((scheduledMin.toFloat() / (workHours * 60).coerceAtLeast(60)) * 100).toInt().coerceIn(0, 100)
    val mits = tasks.filter { it.isMIT }
    val todayWeekdayIdx = remember { vm.todayPersianWeekdayIndex() }
    val todayThemeText = dayThemes.getOrElse(todayWeekdayIdx) { "تمرکز عمیق" }
    val ivyLeeTop6 = remember(tasks) {
        tasks.filter { !it.completed }
            .sortedWith(
                compareByDescending<TaskEntity> { it.isMIT }
                    .thenBy { when (it.quadrant) { "q1" -> 0; "q2" -> 1; "q3" -> 2; else -> 3 } }
                    .thenBy { it.createdAt }
            )
            .take(6)
    }
    val todayDay = remember { JalaliDate.today() }
    val todayHolidayInfo = remember { SecularIranCalendar.getDayInfo(todayDay) }
    val freshStartToday = remember { JalaliDate.freshStartLandmark(todayDay) }

    val nowCal = Calendar.getInstance()
    val hour = nowCal.get(Calendar.HOUR_OF_DAY)
    val minute = nowCal.get(Calendar.MINUTE)
    val nowTimeText = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

    val phaseText = when {
        hour in chrono.peakStartHour until chrono.peakEndHour -> "🔥 بازه اوج تمرکز (${chrono.persianName})"
        hour in chrono.troughStartHour until chrono.troughEndHour -> "🌤️ بازه افت انرژی — مناسب کارهای سبک"
        else -> "✨ بازه بازیابی و خلاقیت"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Brush.horizontalGradient(listOf(TealDeep, Color(0xFF0F766E), Color(0xFF1E3A8A))))
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(phaseText, color = Color.White, style = MaterialTheme.typography.labelLarge)
                        FilledTonalButton(onClick = onOpenShutdown, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            Text("🌙 پایان روز", fontSize = 11.sp)
                        }
                    }
                    Text(
                        "${JalaliDate.todayFormatted()} • ${if (todayHolidayInfo.isOfficialHoliday) "🔴 تعطیل رسمی" else "🟢 روز کاری"}",
                        color = Color(0xFFCCFBF1),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (todayHolidayInfo.occasions.isNotEmpty()) {
                        Text(todayHolidayInfo.occasions.first(), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White.copy(alpha = 0.14f)
                    ) {
                        Text(
                            "🏷️ تم امروز (دورسی / ماسک): $todayThemeText",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = { vm.runSmartAutoSchedule() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0F172A)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("چیدمان هوشمند روز", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (freshStartToday != null) {
            item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Text(freshStartToday, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Benjamin Franklin Morning Question (1784 Autobiography)
        item {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🌅 پرسش صبحگاهی بنجامین فرانکلین (۱۷۸۴)", style = MaterialTheme.typography.titleMedium)
                        if (morningIntention.isNotBlank() && !editingMorning) {
                            IconButton(onClick = { editingMorning = true }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Edit, contentDescription = "ویرایش نیت", modifier = Modifier.size(16.dp), tint = TealNeon)
                            }
                        }
                    }
                    Text("«امروز چه کار نیکی انجام خواهم داد؟»", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                    if (!editingMorning && morningIntention.isNotBlank()) {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f), modifier = Modifier.fillMaxWidth()) {
                            Text(morningIntention, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = morningDraft,
                                onValueChange = { morningDraft = it },
                                label = { Text("یک نیت مشخص برای امروز...") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            Button(onClick = {
                                vm.saveMorningIntention(morningDraft)
                                editingMorning = false
                            }) { Text("ثبت") }
                        }
                    }
                }
            }
        }

        // Ivy Lee Method (1918 — Charles Schwab, Bethlehem Steel): Strict #1 Single-Task Spotlight
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🏛️ حالت تک‌کاری آیوی لی (۱۹۱۸)", style = MaterialTheme.typography.titleMedium)
                        Text("${JalaliDate.toPersianDigits(ivyLeeTop6.size)} از ۶ اولویت", style = MaterialTheme.typography.labelSmall, color = AmberWarm, fontWeight = FontWeight.Bold)
                    }
                    if (ivyLeeTop6.isEmpty()) {
                        Text("همه کارها انجام شده یا هنوز کاری ثبت نکرده‌اید. حداکثر ۶ کار مهم روز را از تب «ماتریس» اضافه کنید.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val firstTask = ivyLeeTop6.first()
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = TealDeep.copy(alpha = 0.22f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("🎯 فقط روی کار شماره ۱ تمرکز کن تا تمام شود:", style = MaterialTheme.typography.labelSmall, color = TealNeon, fontWeight = FontWeight.Bold)
                                Text("۱. ${firstTask.title}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { onStartFocus(firstTask.id) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                                        Text("شروع کار ۱", fontSize = 11.sp)
                                    }
                                    FilledTonalButton(onClick = { vm.toggleTaskComplete(firstTask) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                        Text("✅ تمام شد", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        if (ivyLeeTop6.size > 1) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("صف انتظار (پس از اتمام شماره ۱):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                ivyLeeTop6.drop(1).forEachIndexed { i, nextTask ->
                                    Text(
                                        "${JalaliDate.toPersianDigits(i + 2)}. ${nextTask.title} (${JalaliDate.toPersianDigits(nextTask.estMinutes)} د)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Visual Hourly Timeblock Strip (Structured / Sunsama Style)
        if (scheduled.isNotEmpty()) {
            item {
                Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("⏱️ نمای ساعتی بلوک‌های امروز", style = MaterialTheme.typography.titleMedium)
                            Surface(shape = RoundedCornerShape(10.dp), color = TealDeep.copy(alpha = 0.2f)) {
                                Text("اکنون ${JalaliDate.toPersianDigits(nowTimeText)}", modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 11.sp, color = TealNeon, fontWeight = FontWeight.Bold)
                            }
                        }
                        scheduled.forEach { blk ->
                            val barColor = when (blk.category) {
                                "deep" -> TealNeon
                                "learn" -> IndigoAccent
                                "shallow" -> AmberWarm
                                else -> EmeraldOk
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                    .clickable { editingTask = blk }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    JalaliDate.toPersianDigits(blk.scheduledStart),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = barColor,
                                    fontSize = 13.sp
                                )
                                Box(Modifier.width(4.dp).height(28.dp).clip(CircleShape).background(barColor))
                                Column(Modifier.weight(1f)) {
                                    Text(blk.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textDecoration = if (blk.completed) TextDecoration.LineThrough else TextDecoration.None)
                                    Text("${JalaliDate.toPersianDigits(blk.estMinutes)} دقیقه", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Rounded.Edit, contentDescription = "ویرایش", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // Daily Energy & Mood Check-In
        item {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("⚡ ثبت سریع انرژی و حال الان", style = MaterialTheme.typography.titleMedium)
                        energyLogs.firstOrNull()?.let { latest ->
                            Text("${JalaliDate.toPersianDigits(latest.energyLevel)}/۵ (${latest.moodLabel})", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val moods = listOf(1 to "خسته", 2 to "کم‌حوصله", 3 to "عادی", 4 to "متمرکز", 5 to "پرانرژی")
                        moods.forEach { (lvl, label) ->
                            FilledTonalButton(
                                onClick = { vm.logDailyEnergy(lvl, label) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)
                            ) {
                                Text(label, fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("ظرفیت و بافر روزانه (قانون ۶۰–۷۰٪)", style = MaterialTheme.typography.titleMedium)
                        Text("${JalaliDate.toPersianDigits(capacityPct)}٪", color = if (capacityPct > 75) RoseAlert else TealNeon, fontWeight = FontWeight.ExtraBold)
                    }
                    LinearProgressIndicator(
                        progress = { capacityPct / 100f },
                        modifier = Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
                        color = if (capacityPct > 75) RoseAlert else TealDeep
                    )
                    Text(
                        if (capacityPct > 75) "هشدار: بافر ۳۰٪ پر شده؛ کارهای غیرضروری را جابه‌جا کنید."
                        else "زمان‌بندی‌شده: ${JalaliDate.toPersianDigits(scheduledMin)} از ${JalaliDate.toPersianDigits(workHours * 60)} دقیقه",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { Text("🐸 قورباغه‌های امروز (${JalaliDate.toPersianDigits(mits.size)} از ۳)", style = MaterialTheme.typography.titleMedium) }
        if (mits.isEmpty()) {
            item {
                Text("هنوز قورباغه‌ای انتخاب نشده — از تب «ماتریس» کارهای مهم را ثبت و ستاره‌دار کنید.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(mits, key = { "mit_${it.id}" }) { task ->
                TaskCard(task = task, vm = vm, onMicro = { onStartMicroFocus(task.id) }, onFocus = { onStartFocus(task.id) }, onEdit = { editingTask = task })
            }
        }

        // Habits section with Add & Delete
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("✨ عادت‌های ۶۶ روزه (Lally et al.)", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(onClick = { showAddHabitDialog = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("+ عادت جدید", fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (habits.isEmpty()) {
                Text("هنوز عادتی نساخته‌اید. روی «+ عادت جدید» بزنید تا عادت‌های واقعی خودتان را اضافه کنید.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(habits, key = { it.id }) { h ->
                        val pct = ((h.daysDone / 66f) * 100).toInt().coerceIn(0, 100)
                        Card(
                            onClick = { vm.toggleHabit(h) },
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (h.completedToday) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                            ),
                            modifier = Modifier.width(185.dp)
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(h.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { vm.deleteHabit(h) }, modifier = Modifier.size(20.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "حذف عادت", modifier = Modifier.size(14.dp), tint = RoseAlert)
                                    }
                                }
                                LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                                Text("روز ${JalaliDate.toPersianDigits(h.daysDone)} از ۶۶ • ${JalaliDate.toPersianDigits(h.weekHits)}/۷", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        item { Text("🗓️ کارت‌های زمان‌بندی‌شده امروز", style = MaterialTheme.typography.titleMedium) }
        if (scheduled.isEmpty()) {
            item {
                Text("برنامه امروز خالی است. از تب «ماتریس» یا «تقویم» اولین کارتان را ثبت کنید.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(scheduled, key = { "tl_${it.id}" }) { task ->
                TaskCard(task = task, vm = vm, onMicro = { onStartMicroFocus(task.id) }, onFocus = { onStartFocus(task.id) }, onEdit = { editingTask = task })
            }
        }
    }

    if (showAddHabitDialog) {
        var hTitle by remember { mutableStateOf("") }
        var hAnchor by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddHabitDialog = false },
            title = { Text("✨ ساخت عادت ۶۶ روزه جدید") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = hTitle, onValueChange = { hTitle = it }, label = { Text("نام عادت (مثلاً: ۲۰ دقیقه مطالعه)") })
                    OutlinedTextField(value = hAnchor, onValueChange = { hAnchor = it }, label = { Text("لنگر زمانی (مثلاً: بعد از مسواک شب)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.addHabit(hTitle, hAnchor)
                    showAddHabitDialog = false
                }) { Text("افزودن عادت") }
            },
            dismissButton = {
                TextButton(onClick = { showAddHabitDialog = false }) { Text("انصراف") }
            }
        )
    }

    editingTask?.let { taskToEdit ->
        EditTaskDialog(
            task = taskToEdit,
            onDismiss = { editingTask = null },
            onSave = { updated -> vm.updateTask(updated); editingTask = null }
        )
    }
}

@Composable
private fun EditTaskDialog(task: TaskEntity, onDismiss: () -> Unit, onSave: (TaskEntity) -> Unit) {
    var title by remember { mutableStateOf(task.title) }
    var start by remember { mutableStateOf(task.scheduledStart) }
    var estMin by remember { mutableStateOf(task.estMinutes.toString()) }
    var quadrant by remember { mutableStateOf(task.quadrant) }
    var ifThen by remember { mutableStateOf(task.ifThen) }
    var bundle by remember { mutableStateOf(task.temptationBundle) }
    var showWheelTimePicker by remember { mutableStateOf(false) }

    if (showWheelTimePicker) {
        WheelTimePickerDialog(
            initialTime = start,
            title = "تنظیم ساعت کار",
            onDismiss = { showWheelTimePicker = false },
            onClear = { start = ""; showWheelTimePicker = false },
            onConfirm = { picked -> start = picked; showWheelTimePicker = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("✏️ ویرایش کامل کار") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان کار") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showWheelTimePicker = true },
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
                    OutlinedTextField(value = estMin, onValueChange = { estMin = it.filter { ch -> ch.isDigit() } }, label = { Text("مدت (دقیقه)") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("q1" to "فوری+مهم", "q2" to "مهم", "q3" to "فوری", "q4" to "حذف").forEach { (q, lbl) ->
                        FilterChip(selected = quadrant == q, onClick = { quadrant = q }, label = { Text(lbl, fontSize = 10.sp) })
                    }
                }
                OutlinedTextField(value = ifThen, onValueChange = { ifThen = it }, label = { Text("قصد اجرایی (اگر... آنگاه...)") }, singleLine = true)
                OutlinedTextField(value = bundle, onValueChange = { bundle = it }, label = { Text("پاداش همراه (پیوند وسوسه)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    task.copy(
                        title = title.ifBlank { task.title }.trim(),
                        scheduledStart = start.trim(),
                        estMinutes = estMin.toIntOrNull()?.coerceIn(5, 480) ?: task.estMinutes,
                        quadrant = quadrant,
                        ifThen = ifThen.trim(),
                        temptationBundle = bundle.trim()
                    )
                )
            }) { Text("ذخیره تغییرات") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
private fun TaskCard(task: TaskEntity, vm: PlannerViewModel, onMicro: () -> Unit, onFocus: () -> Unit, onEdit: () -> Unit) {
    val subtasks = remember(task.subtasksRaw) { parseSubtasks(task.subtasksRaw) }
    var newSubtask by remember { mutableStateOf("") }
    var showSubtaskInput by remember { mutableStateOf(false) }

    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Checkbox(checked = task.completed, onCheckedChange = { vm.toggleTaskComplete(task) })
                Column(Modifier.weight(1f)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium, textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None)
                    val recTag = when (task.recurrenceRule) {
                        RecurrenceType.SPACED.code -> " • 🧠 مرور با فاصله"
                        RecurrenceType.DAILY.code -> " • 🔁 روزانه"
                        RecurrenceType.WEEKLY.code -> " • 🔁 هفتگی"
                        RecurrenceType.MONTHLY.code -> " • 🔁 ماهانه"
                        else -> ""
                    }
                    Text(
                        "${if (task.scheduledStart.isNotBlank()) "ساعت ${JalaliDate.toPersianDigits(task.scheduledStart)} • " else ""}${JalaliDate.toPersianDigits(task.estMinutes)} دقیقه (واقعی: ${JalaliDate.toPersianDigits(task.actualMinutes)})$recTag",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Edit, contentDescription = "ویرایش", modifier = Modifier.size(18.dp), tint = TealNeon)
                }
                IconButton(onClick = { vm.scheduleAlarmForTask(task) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = "یادآور دقیق", modifier = Modifier.size(18.dp), tint = AmberWarm)
                }
            }
            if (task.ifThen.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text("⚡ ${task.ifThen}", modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (task.temptationBundle.isNotBlank()) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
                    Text("🎁 پیوند وسوسه: ${task.temptationBundle}", modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            if (subtasks.isNotEmpty()) {
                val doneSub = subtasks.count { it.done }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("ریزگام‌ها (${JalaliDate.toPersianDigits(doneSub)} از ${JalaliDate.toPersianDigits(subtasks.size)})", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                    subtasks.forEachIndexed { idx, sub ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.toggleSubtask(task, idx) }) {
                            Checkbox(checked = sub.done, onCheckedChange = { vm.toggleSubtask(task, idx) }, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(sub.title, style = MaterialTheme.typography.bodyMedium, textDecoration = if (sub.done) TextDecoration.LineThrough else TextDecoration.None)
                        }
                    }
                }
            }
            if (showSubtaskInput) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = newSubtask, onValueChange = { newSubtask = it }, label = { Text("ریزگام جدید...") }, modifier = Modifier.weight(1f), singleLine = true)
                    Button(onClick = { vm.addSubtask(task, newSubtask); newSubtask = ""; showSubtaskInput = false }) { Text("+") }
                }
            }
            if (!task.completed) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onMicro, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("⚡ ۲ دقیقه", fontSize = 11.sp)
                    }
                    Button(onClick = onFocus, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                        Text("تمرکز", fontSize = 11.sp)
                    }
                    TextButton(onClick = { showSubtaskInput = !showSubtaskInput }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Text("+ ریزگام", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun MatrixWoopScreen(vm: PlannerViewModel, onVoiceCapture: () -> Unit) {
    val tasks by vm.tasks.collectAsState()
    val okrGoals by vm.okrGoals.collectAsState()
    val woops by vm.woops.collectAsState()
    val preMortems by vm.preMortems.collectAsState()
    val avoidItems by vm.avoidItems.collectAsState()
    var avoidTitle by remember { mutableStateOf("") }
    var avoidReason by remember { mutableStateOf("") }

    var searchQuery by remember { mutableStateOf("") }
    var editingTask by remember { mutableStateOf<TaskEntity?>(null) }

    var nlpInput by remember { mutableStateOf("") }
    var ifThenInput by remember { mutableStateOf("") }
    var bundleInput by remember { mutableStateOf("") }
    var selectedRecurrence by remember { mutableStateOf(RecurrenceType.NONE) }

    var okrTitle by remember { mutableStateOf("") }
    var okrTarget by remember { mutableStateOf("10") }
    var okrUnit by remember { mutableStateOf("فصل") }
    var okrType by remember { mutableStateOf("LEARNING") }

    var wish by remember { mutableStateOf("") }
    var intrinsicWhy by remember { mutableStateOf("") }
    var obstacle by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf("") }

    var pmProject by remember { mutableStateOf("") }
    var pmCause by remember { mutableStateOf("") }
    var pmPrevent by remember { mutableStateOf("") }

    val filteredTasks = if (searchQuery.isBlank()) tasks else tasks.filter { it.title.contains(searchQuery, ignoreCase = true) }
    val wipCount = tasks.count { it.inProgress && !it.completed }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                label = { Text("جستجو در کارها...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(18.dp)
            )
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("ثبت سریع (NLP + صوتی + مرور با فاصله)", style = MaterialTheme.typography.titleMedium)
                        FilledTonalIconButton(onClick = onVoiceCapture) {
                            Icon(Icons.Rounded.Mic, contentDescription = "ثبت صوتی فارسی", tint = TealNeon)
                        }
                    }
                    Text("سقف کار در جریان (WIP کانبان): ${JalaliDate.toPersianDigits(wipCount)} از ۳", color = TealNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = nlpInput, onValueChange = { nlpInput = it }, label = { Text("مثال: گزارش ساعت 10 60 دقیقه #عمیق !1") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = ifThenInput, onValueChange = { ifThenInput = it }, label = { Text("قصد اجرایی: اگر ... آنگاه ...") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = bundleInput, onValueChange = { bundleInput = it }, label = { Text("پاداش همراه / پیوند وسوسه (قهوه یا پادکست)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(RecurrenceType.entries) { rec ->
                            FilterChip(
                                selected = selectedRecurrence == rec,
                                onClick = { selectedRecurrence = rec },
                                label = { Text(rec.label, fontSize = 11.sp) }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            vm.quickAddNaturalLanguage(
                                rawInput = nlpInput,
                                ifThen = ifThenInput,
                                temptationBundle = bundleInput,
                                recurrence = selectedRecurrence
                            )
                            nlpInput = ""; ifThenInput = ""; bundleInput = ""
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("ثبت هوشمند در ماتریس و تقویم") }
                }
            }
        }

        val quadrants = listOf(
            "q1" to "🔥 ۱. فوری و مهم (انجام فوری)",
            "q2" to "🎯 ۲. مهم و غیرفوری (زمان‌بندی)",
            "q3" to "⚡ ۳. فوری و غیرمهم (واگذاری)",
            "q4" to "🗑️ ۴. غیرفوری و غیرمهم (حذف)"
        )
        quadrants.forEach { (qKey, qLabel) ->
            val qTasks = filteredTasks.filter { it.quadrant == qKey }
            item { Text("$qLabel (${JalaliDate.toPersianDigits(qTasks.size)})", style = MaterialTheme.typography.titleMedium) }
            items(qTasks, key = { "m_${it.id}" }) { t ->
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = t.completed, onCheckedChange = { vm.toggleTaskComplete(t) })
                        Column(Modifier.weight(1f).clickable { editingTask = t }) {
                            Text(t.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${JalaliDate.toPersianDigits(t.estMinutes)} دقیقه ${if (t.inProgress) "• 🟢 WIP" else ""}", style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { editingTask = t }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp), tint = TealNeon)
                        }
                        IconButton(onClick = { vm.toggleTaskWip(t) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Bolt, null, Modifier.size(18.dp), tint = if (t.inProgress) EmeraldOk else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.toggleTaskMit(t) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Star, null, Modifier.size(18.dp), tint = if (t.isMIT) AmberWarm else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.deleteTask(t) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp), tint = RoseAlert)
                        }
                    }
                }
            }
        }

        // 5/25 Two-List Method (Avoid-At-All-Cost List)
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("⛔ لیست ممنوعه ۵/۲۵ (به هیچ قیمت انجام نده!)", style = MaterialTheme.typography.titleMedium, color = RoseAlert)
                    Text("قانون دو لیست ۵/۲۵: اهداف رده ۶ تا ۲۵ خطرناک‌ترین حواس‌پرتی‌ها هستند چون وسوسه‌انگیزند اما زمان ۵ هدف اصلی را می‌دزدند. اینجا قفلشان کن تا پایان ۵ هدف اول سراغشان نروی.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = avoidTitle, onValueChange = { avoidTitle = it }, label = { Text("هدف وسوسه‌انگیز ولی غیرضروری فعلی...") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = avoidReason, onValueChange = { avoidReason = it }, label = { Text("قانون توقف (اختیاری)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(
                        onClick = {
                            vm.addAvoidItem(avoidTitle, avoidReason)
                            avoidTitle = ""; avoidReason = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RoseAlert)
                    ) { Text("⛔ قفل در لیست ممنوعه") }

                    avoidItems.forEach { item ->
                        Surface(shape = RoundedCornerShape(14.dp), color = RoseAlert.copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("⛔ ${item.title}", fontWeight = FontWeight.Bold, color = RoseAlert)
                                    Text(item.reason, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { vm.deleteAvoidItem(item) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Close, null, Modifier.size(16.dp), tint = RoseAlert)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Measurable OKR & Learning Goals (Locke & Latham, 2002: d = 0.52..0.82)
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🎯 اهداف کمّی OKR و یادگیری (Locke & Latham 2002)", style = MaterialTheme.typography.titleMedium)
                    Text("اهداف چالش‌برانگیز و دقیق همراه با بازخورد عددی (d=0.52 تا 0.82). برای مهارت‌های جدید «هدف یادگیری» انتخاب کنید تا اضطراب عملکرد کاهش یابد.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = okrType == "LEARNING", onClick = { okrType = "LEARNING" }, label = { Text("🧠 هدف یادگیری") })
                        FilterChip(selected = okrType == "PERFORMANCE", onClick = { okrType = "PERFORMANCE" }, label = { Text("🏆 هدف عملکردی") })
                    }
                    OutlinedTextField(value = okrTitle, onValueChange = { okrTitle = it }, label = { Text("عنوان هدف (مثلاً: یادگیری ۱۰ الگوی معماری)") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = okrTarget, onValueChange = { okrTarget = it.filter { ch -> ch.isDigit() } }, label = { Text("عدد هدف") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = okrUnit, onValueChange = { okrUnit = it }, label = { Text("واحد (فصل/ساعت)") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    Button(onClick = {
                        vm.addOkrGoal(okrTitle, okrType, okrTarget.toIntOrNull() ?: 10, okrUnit)
                        okrTitle = ""
                    }) { Text("ثبت هدف کمّی") }

                    okrGoals.forEach { g ->
                        val ratio = (g.currentValue.toFloat() / g.targetValue.coerceAtLeast(1)).coerceIn(0f, 1f)
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("${if (g.goalType == "LEARNING") "🧠" else "🏆"} ${g.title}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    FilledTonalButton(onClick = { vm.incrementOkrGoal(g, 1) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                                        Text("+۱", fontSize = 12.sp)
                                    }
                                    IconButton(onClick = { vm.deleteOkrGoal(g) }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Close, null, Modifier.size(15.dp))
                                    }
                                }
                                LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape), color = TealNeon)
                                Text("${JalaliDate.toPersianDigits(g.currentValue)} از ${JalaliDate.toPersianDigits(g.targetValue)} ${g.unit} (${JalaliDate.toPersianDigits((ratio * 100).toInt())}٪)", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        // Pre-Mortem Risk Analyzer (Gary Klein, 2007, HBR)
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🛡️ تحلیل پیش‌مرگ پروژه (Pre-Mortem — Gary Klein)", style = MaterialTheme.typography.titleMedium)
                    Text("فرض کن ۶ ماه گذشته و پروژه شکست خورده؛ دقیقاً چرا شکست خورد و از الان چطور جلویش را بگیریم؟ (+۳۰٪ دقت پیش‌بینی)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = pmProject, onValueChange = { pmProject = it }, label = { Text("نام هدف یا پروژه مهم") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pmCause, onValueChange = { pmCause = it }, label = { Text("محتمل‌ترین علت شکست فرضی") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = pmPrevent, onValueChange = { pmPrevent = it }, label = { Text("اقدام پیشگیرانه از همین امروز") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        vm.addPreMortem(pmProject, pmCause, pmPrevent, 3)
                        pmProject = ""; pmCause = ""; pmPrevent = ""
                    }) { Text("ثبت سپر پیش‌مرگ") }

                    preMortems.forEach { pm ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("🛡️ ${pm.projectTitle}", fontWeight = FontWeight.Bold)
                                    Text("علت احتمالی شکست: ${pm.failureCause}", style = MaterialTheme.typography.labelSmall, color = RoseAlert)
                                    Text("اقدام پیشگیرانه: ${pm.preventionPlan}", style = MaterialTheme.typography.bodyMedium, color = EmeraldOk)
                                }
                                IconButton(onClick = { vm.deletePreMortem(pm) }) {
                                    Icon(Icons.Rounded.Close, null, Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🧭 اسپرینت ۱۲ هفته‌ای + WOOP + چرایی درونی (SDT)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = wish, onValueChange = { wish = it }, label = { Text("هدف ۱۲ هفته‌ای (Wish)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = intrinsicWhy, onValueChange = { intrinsicWhy = it }, label = { Text("چرایی درونی (انگیزه اصیل — Deci & Ryan)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = obstacle, onValueChange = { obstacle = it }, label = { Text("مانع درونی اصلی (Obstacle)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = plan, onValueChange = { plan = it }, label = { Text("برنامه اگر-آنگاه (Plan)") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { vm.addWoop(wish, intrinsicWhy, "پیشرفت و آرامش", obstacle, plan, 1); wish = ""; intrinsicWhy = ""; obstacle = ""; plan = "" }) {
                        Text("ثبت هدف اسپرینت ۱۲ هفته‌ای")
                    }
                    woops.forEach { w ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("🎯 هفته ${JalaliDate.toPersianDigits(w.sprintWeek)}/۱۲: ${w.wish}", fontWeight = FontWeight.Bold)
                                if (w.intrinsicWhy.isNotBlank()) Text("💎 چرایی درونی: ${w.intrinsicWhy}", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                                Text("مانع: ${w.obstacle}", style = MaterialTheme.typography.labelSmall, color = RoseAlert)
                                Text("⚡ ${w.plan}", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    editingTask?.let { taskToEdit ->
        EditTaskDialog(
            task = taskToEdit,
            onDismiss = { editingTask = null },
            onSave = { updated -> vm.updateTask(updated); editingTask = null }
        )
    }
}

@Composable
fun FocusScreen(vm: PlannerViewModel) {
    val context = LocalContext.current
    val timer by vm.timerState.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val distractions by vm.distractions.collectAsState()
    val autoDnd by vm.autoDndEnabled.collectAsState()
    val soundMode by vm.soundMode.collectAsState()

    var parkText by remember { mutableStateOf("") }
    var showForgivenessCard by remember { mutableStateOf(false) }
    var showMicroBreak by remember { mutableStateOf(false) }

    // Duckworth, Gendler & Gross (2016) Situational Strategies for Self-Control
    var envPhoneAway by remember { mutableStateOf(false) }
    var envDeskClear by remember { mutableStateOf(false) }
    var envTabsClosed by remember { mutableStateOf(false) }

    val activeTask = tasks.find { it.id == timer.activeTaskId } ?: tasks.firstOrNull { !it.completed }
    val isFlowtimeWork = timer.mode == FocusMode.FLOWTIME && timer.isWorkPhase
    val displaySec = if (isFlowtimeWork) timer.flowElapsedSec else timer.remainingSec
    val mins = displaySec / 60
    val secs = displaySec % 60
    val totalSec = (if (timer.isWorkPhase) timer.mode.workMinutes else timer.mode.restMinutes) * 60
    val progress = when {
        isFlowtimeWork -> ((timer.flowElapsedSec % 3600) / 3600f).coerceIn(0.05f, 1f)
        totalSec > 0 -> timer.remainingSec.toFloat() / totalSec
        else -> 0f
    }

    val breathPhase = when ((displaySec % 16) / 4) {
        0 -> "🌬️ دم آرام از بینی (۴ ثانیه)"
        1 -> "⏸️ نگه داشتن نفس (۴ ثانیه)"
        2 -> "💨 بازدم آهسته (۴ ثانیه)"
        else -> "🌿 مکث آرام (۴ ثانیه)"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(top = 14.dp, bottom = 96.dp)
    ) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(FocusMode.entries) { mode ->
                    FilterChip(selected = timer.mode == mode, onClick = { vm.selectFocusMode(mode) }, label = { Text(mode.label, fontSize = 12.sp) })
                }
            }
        }

        // Duckworth (2016) Pre-Focus Situation Modification Shield
        item {
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("🧠 آماده‌سازی محیط پیش از شروع (Duckworth 2016)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FilterChip(selected = envPhoneAway, onClick = { envPhoneAway = !envPhoneAway }, label = { Text("📱 گوشی دور", fontSize = 10.sp) })
                        FilterChip(selected = envDeskClear, onClick = { envDeskClear = !envDeskClear }, label = { Text("🧹 میز خلوت", fontSize = 10.sp) })
                        FilterChip(selected = envTabsClosed, onClick = { envTabsClosed = !envTabsClosed }, label = { Text("🌐 تب‌ها بسته", fontSize = 10.sp) })
                    }
                }
            }
        }

        // Offline Focus Soundscape Selector (Nigg et al., 2024)
        item {
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("🎧 صدای پس‌زمینه تمرکز آفلاین (Nigg et al., 2024)", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        FocusSoundMode.entries.forEach { sm ->
                            FilterChip(
                                selected = soundMode == sm,
                                onClick = { vm.setSoundMode(sm) },
                                label = { Text(sm.label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }

        // Auto-DND Deep Work Shield Banner
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("🛡️ سپر خودکار مزاحم نشوید (Auto-DND)", style = MaterialTheme.typography.labelLarge)
                        Text(
                            if (DndFocusController.hasPolicyAccess(context)) "اعلان‌ها حین تمرکز قطع و بعدش بازگردانده می‌شوند"
                            else "برای قطع خودکار اعلان‌ها، مجوز DND را تایید کنید",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoDnd,
                        onCheckedChange = { enable ->
                            if (enable && !DndFocusController.hasPolicyAccess(context)) {
                                DndFocusController.openPolicyAccessSettings(context)
                            } else {
                                vm.setAutoDndEnabled(enable)
                            }
                        }
                    )
                }
            }
        }

        if (activeTask != null && activeTask.temptationBundle.isNotBlank()) {
            item {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text("🎁 پاداش پیوند وسوسه (Milkman): ${activeTask.temptationBundle}", modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        item {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(224.dp)) {
                val trackColor = MaterialTheme.colorScheme.surfaceVariant
                val ringColor = if (timer.isWorkPhase) TealNeon else IndigoAccent
                Canvas(Modifier.fillMaxSize()) {
                    drawArc(color = trackColor, startAngle = 0f, sweepAngle = 360f, useCenter = false, style = Stroke(22f))
                    drawArc(color = ringColor, startAngle = -90f, sweepAngle = 360f * progress, useCenter = false, style = Stroke(22f, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (timer.isWorkPhase) timer.mode.label else "استراحت بازیابی", style = MaterialTheme.typography.labelLarge, color = ringColor)
                    Text("${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}", fontSize = 42.sp, fontWeight = FontWeight.ExtraBold)
                    Text("تمرکز امروز: ${JalaliDate.toPersianDigits(timer.minutesToday)} دقیقه", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.resetTimer() }) { Text("بازنشانی", fontSize = 12.sp) }
                Button(onClick = { vm.toggleTimer() }, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(if (timer.isRunning) "توقف موقت" else "شروع تمرکز", fontWeight = FontWeight.Bold)
                }
                FilledTonalButton(onClick = { showForgivenessCard = !showForgivenessCard }) {
                    Text("💚 نجات", fontSize = 11.sp)
                }
                FilledTonalButton(onClick = { showMicroBreak = !showMicroBreak }) {
                    Text("🌿 تنفس", fontSize = 11.sp)
                }
            }
        }

        if (isFlowtimeWork && timer.flowElapsedSec >= 60) {
            item {
                FilledTonalButton(
                    onClick = { vm.finishFlowtimeAndRest() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("🌊 پایان جریان آزاد و محاسبه استراحت متناسب (${JalaliDate.toPersianDigits(((timer.flowElapsedSec / 60) / 5).coerceIn(3, 25))} دقیقه)")
                }
            }
        }

        if (!timer.isWorkPhase || showMicroBreak) {
            item {
                Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("🌿 استراحت کوتاه و بازیابی انرژی (Albulescu et al., 2022)", style = MaterialTheme.typography.labelLarge, color = TealNeon)
                        Text("تنفس جعبه‌ای ۴-۴-۴-۴: $breathPhase", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("چشم‌ها را از صفحه بردار، به نقطه دور نگاه کن و کمی آب بنوش (افزایش نشاط d=0.36 و کاهش خستگی d=0.35).", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (showForgivenessCard) {
            item {
                Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("💚 بازتنظیم خودبخشودگی (Wohl, Pychyl & Bennett, 2010)", style = MaterialTheme.typography.labelLarge, color = EmeraldOk)
                        Text("عذاب وجدان بابت عقب‌افتادن، خودش باعث اهمال‌کاری بیشتر می‌شود. همین الان خودت را ببخش و فقط ۲ دقیقه شروع کن!", style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { showForgivenessCard = false; vm.selectFocusMode(FocusMode.MICRO, autoStart = true) }) {
                            Text("خودم را بخشیدم — شروع ۲ دقیقه‌ای ⚡")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🅿️ پارکینگ حواس‌پرتی (ضدرسوب توجه)", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(value = parkText, onValueChange = { parkText = it }, label = { Text("فکر مزاحم را پارک کن...") }, modifier = Modifier.weight(1f), singleLine = true)
                        Button(onClick = { vm.parkDistraction(parkText); parkText = "" }) { Text("پارک") }
                    }
                    distractions.forEach { d ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("• ${d.text}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { vm.promoteDistractionToTask(d) }) { Text("+ کار", fontSize = 11.sp) }
                            IconButton(onClick = { vm.deleteDistraction(d) }) { Icon(Icons.Rounded.Close, null, Modifier.size(16.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AnalyticsAndSettingsScreen(
    vm: PlannerViewModel,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val context = LocalContext.current
    val wheel by vm.wheelScores.collectAsState()
    val logs by vm.shutdownLogs.collectAsState()
    val kptLogs by vm.kptRetros.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val wellbeing by vm.wellbeing.collectAsState()
    val projects by vm.projects.collectAsState()
    val autoBackups by vm.autoBackups.collectAsState()
    val dark by vm.darkTheme.collectAsState()
    var healthRefreshTick by remember { mutableIntStateOf(0) }
    val health = remember(healthRefreshTick) { SystemHealthHelper.check(context) }
    val dynamic by vm.dynamicColor.collectAsState()
    val biometric by vm.biometricEnabled.collectAsState()
    val chrono by vm.chronotype.collectAsState()
    val hours by vm.workHours.collectAsState()
    val franklinVirtueIdx by vm.franklinVirtueIdx.collectAsState()
    val franklinChecks by vm.franklinWeekChecks.collectAsState()
    val dayThemes by vm.dayThemes.collectAsState()
    var editingDayIdx by remember { mutableStateOf<Int?>(null) }
    var editingDayText by remember { mutableStateOf("") }

    var keepTxt by remember { mutableStateOf("") }
    var problemTxt by remember { mutableStateOf("") }
    var tryTxt by remember { mutableStateOf("") }
    var confirmClearAll by remember { mutableStateOf(false) }

    val estTotal = tasks.sumOf { it.estMinutes }.coerceAtLeast(1)
    val actTotal = tasks.sumOf { it.actualMinutes }
    val doneCount = tasks.count { it.completed }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)
    ) {
        // ═══ WEEKLY REVIEW DASHBOARD (7-Day Completion, Estimation Bias, Stalled Projects) ═══
        item {
            val today = remember { JalaliDate.today() }
            val last7Keys = remember(today) { (0..6).map { JalaliDate.addDays(today, -it).key() }.toSet() }
            val weekTasks = tasks.filter { !it.isInbox && it.scheduledDateJalali in last7Keys }
            val weekDone = weekTasks.count { it.completed }
            val weekPct = if (weekTasks.isNotEmpty()) (weekDone * 100) / weekTasks.size else 0

            val measured = tasks.filter { it.completed && it.actualMinutes > 0 && it.estMinutes > 0 }
            val biasInsight = if (measured.isNotEmpty()) {
                val estSum = measured.sumOf { it.estMinutes }.coerceAtLeast(1)
                val actSum = measured.sumOf { it.actualMinutes }
                val diffPct = ((actSum - estSum) * 100) / estSum
                when {
                    diffPct > 15 -> "⚠️ تخمین‌هایت حدود ${JalaliDate.toPersianDigits(diffPct)}٪ کمتر از زمان واقعی است؛ زمان کارها را بیشتر در نظر بگیر."
                    diffPct < -15 -> "✨ معمولاً ${JalaliDate.toPersianDigits(-diffPct)}٪ سریع‌تر از تخمینت کارها را تمام می‌کنی."
                    else -> "✅ دقت تخمین زمانت عالی است (خطای کمتر از ۱۵٪)."
                }
            } else "با اجرای تایمر تمرکز روی کارها، سوگیری تخمین زمانت خودکار محاسبه می‌شود."

            val sevenDaysAgoMs = System.currentTimeMillis() - 7L * 24L * 3600L * 1000L
            val stalledProjects = projects.filter { proj ->
                val pTasks = tasks.filter { it.projectId == proj.id }
                pTasks.any { !it.completed } && pTasks.maxOfOrNull { it.createdAt }?.let { it < sevenDaysAgoMs } == true
            }

            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📊 گزارش بازبینی ۷ روز اخیر", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${JalaliDate.toPersianDigits(weekPct)}٪ تکمیل",
                            fontWeight = FontWeight.ExtraBold,
                            color = if (weekPct >= 70) EmeraldOk else AmberWarm,
                            fontSize = 13.sp
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (weekPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                        color = if (weekPct >= 70) EmeraldOk else TealNeon
                    )
                    Text(
                        "انجام‌شده در هفته: ${JalaliDate.toPersianDigits(weekDone)} از ${JalaliDate.toPersianDigits(weekTasks.size)} کار",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(biasInsight, style = MaterialTheme.typography.bodySmall, color = TealNeon)
                    if (stalledProjects.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(12.dp), color = AmberWarm.copy(alpha = 0.14f), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("⏳ پروژه‌های راکد (بیش از ۷ روز بدون حرکت):", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = AmberWarm)
                                stalledProjects.forEach { sp ->
                                    Text("• ${sp.name}", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ═══ ANDROID OEM RELIABILITY HEALTH CHECK & 7-DAY AUTO-ROTATING LOCAL BACKUP ═══
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🛡️ سلامت یادآورها (شیائومی/سامسونگ)", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { healthRefreshTick++ }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("بررسی مجدد", fontSize = 11.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (health.notificationsEnabled) "✅ مجوز اعلان (Notification) فعال است" else "❌ مجوز اعلان غیرفعال است", fontSize = 12.sp)
                        if (!health.notificationsEnabled) {
                            TextButton(onClick = { SystemHealthHelper.openNotificationSettings(context) }) { Text("فعال‌سازی", fontSize = 11.sp) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (health.exactAlarmAllowed) "✅ آلارم دقیق (Exact Alarm) مجاز است" else "⚠️ آلارم دقیق محدود شده است", fontSize = 12.sp)
                        if (!health.exactAlarmAllowed) {
                            TextButton(onClick = { SystemHealthHelper.openExactAlarmSettings(context) }) { Text("تنظیم", fontSize = 11.sp) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (health.batteryUnrestricted) "✅ استثنای باتری (بدون توقف پس‌زمینه) فعال است" else "⚠️ بهینه‌سازی باتری ممکن است یادآور را به تاخیر بیندازد", fontSize = 12.sp, modifier = Modifier.weight(1f))
                        if (!health.batteryUnrestricted) {
                            TextButton(onClick = { SystemHealthHelper.requestBatteryOptimizationExemption(context) }) { Text("رفع محدودیت", fontSize = 11.sp) }
                        }
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("💾 بکاپ خودکار ۷ روزه (حافظه گوشی)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        FilledTonalButton(onClick = { vm.triggerManualLocalSnapshot() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("بکاپ همین الان", fontSize = 10.sp)
                        }
                    }
                    if (autoBackups.isEmpty()) {
                        Text("بکاپ خودکار روزانه با ثبت اولین کار به صورت خودکار ساخته می‌شود.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        autoBackups.take(5).forEach { snap ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("📄 ${JalaliDate.toPersianDigits(snap.fileName)} (${JalaliDate.toPersianDigits(snap.sizeKb.toInt())} KB)", fontSize = 11.sp)
                                TextButton(onClick = { vm.restoreAutoBackup(snap.filePath) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                    Text("بازیابی", fontSize = 11.sp, color = TealNeon)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Digital Wellbeing Telemetry (Android UsageStatsManager)
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📱 سلامت دیجیتال و آنلاک گوشی (واقعی)", style = MaterialTheme.typography.titleMedium)
                        FilledTonalButton(
                            onClick = {
                                if (!DigitalWellbeingTracker.hasUsageAccess(context)) {
                                    DigitalWellbeingTracker.openUsageAccessSettings(context)
                                } else {
                                    vm.refreshDigitalWellbeing()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(if (wellbeing.hasPermission) "بروزرسانی" else "فعال‌سازی", fontSize = 11.sp)
                        }
                    }
                    if (!wellbeing.hasPermission) {
                        Text("با تایید دسترسی Usage Access، تعداد قفل‌گشایی امروز و پرمصرف‌ترین اپ‌های حواس‌پرت‌کن به صورت زنده نمایش داده می‌شوند.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(
                            "🔓 قفل‌گشایی امروز: ${JalaliDate.toPersianDigits(wellbeing.unlocksToday)} بار  •  ⏱️ کل صفحه: ${JalaliDate.toPersianDigits(wellbeing.totalScreenMinutes)} دقیقه",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = TealNeon
                        )
                        wellbeing.topApps.forEach { app ->
                            Text("• ${app.appName}: ${JalaliDate.toPersianDigits(app.minutesToday)} دقیقه", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // GitHub-Style 28-Day Consistency Heatmap
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("🟩 نقشه حرارتی استمرار ۲۸ روزه (Consistency Heatmap)", style = MaterialTheme.typography.titleMedium)
                    val levels = remember(logs, doneCount) {
                        List(28) { idx ->
                            val log = logs.getOrNull(27 - idx)
                            when {
                                log != null -> (log.rating - 1).coerceIn(1, 4)
                                idx == 27 && doneCount > 0 -> doneCount.coerceIn(1, 4)
                                else -> 0
                            }
                        }
                    }
                    val palette = listOf(
                        Color(0xFF1E293B),
                        Color(0xFF115E59),
                        Color(0xFF0D9488),
                        Color(0xFF14B8A6),
                        Color(0xFF2DD4BF)
                    )
                    Canvas(Modifier.fillMaxWidth().height(92.dp)) {
                        val cols = 7
                        val rows = 4
                        val gap = 8f
                        val cellW = (size.width - gap * (cols - 1)) / cols
                        val cellH = (size.height - gap * (rows - 1)) / rows
                        for (i in 0 until 28) {
                            val r = i / cols
                            val c = i % cols
                            drawRoundRect(
                                color = palette[levels[i].coerceIn(0, 4)],
                                topLeft = Offset(c * (cellW + gap), r * (cellH + gap)),
                                size = Size(cellW, cellH),
                                cornerRadius = CornerRadius(10f, 10f)
                            )
                        }
                    }
                    Text("کالیبراسیون زمان: ${JalaliDate.toPersianDigits(actTotal)} دقیقه واقعی از ${JalaliDate.toPersianDigits(estTotal)} دقیقه تخمینی", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Settings, Security, JSON Backup & Clean Wipe
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("⚙️ تنظیمات مدرن، امنیت و پشتیبان‌گیری", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("تم تاریک OLED عمیق")
                        Switch(checked = dark, onCheckedChange = { vm.setDarkTheme(it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("رنگ پویا از والپیپر (Android 12+)")
                        Switch(checked = dynamic, onCheckedChange = { vm.setDynamicColor(it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🔒 قفل بیومتریک (اثرانگشت / چهره)")
                        Switch(checked = biometric, onCheckedChange = { vm.setBiometricEnabled(it) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                            Text("📤 خروجی JSON", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onImportBackup, modifier = Modifier.weight(1f)) {
                            Text("📥 بازیابی JSON", fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = { confirmClearAll = true },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseAlert)
                    ) {
                        Text("🧹 پاکسازی کل داده‌ها (شروع از صفر)", fontSize = 12.sp)
                    }
                    Text("کرونوتایپ زیستی شما:", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chronotype.entries.forEach { c ->
                            FilterChip(selected = chrono == c, onClick = { vm.setChronotype(c) }, label = { Text(c.persianName) })
                        }
                    }
                    Text("ساعت مفید کاری روزانه: ${JalaliDate.toPersianDigits(hours)} ساعت")
                    Slider(value = hours.toFloat(), onValueChange = { vm.setWorkHours(it.toInt()) }, valueRange = 4f..12f, steps = 7)
                }
            }
        }

        // Benjamin Franklin 13 Virtues Weekly Grid (1784 Autobiography)
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📜 جدول ۱۳ فضیلت بنجامین فرانکلین", style = MaterialTheme.typography.titleMedium)
                        Text("${JalaliDate.toPersianDigits(franklinChecks.count { it })}/۷ روز", color = TealNeon, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    Text("هر هفته فقط روی یک فضیلت تمرکز کن و هر شب روزهای پایبندی را تیک بزن (چرخه ۱۳ هفته‌ای فرانکلین):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(FranklinVirtues.list.indices.toList()) { idx ->
                            val shortName = FranklinVirtues.list[idx].substringBefore(" ")
                            FilterChip(
                                selected = franklinVirtueIdx == idx,
                                onClick = { vm.selectFranklinVirtue(idx) },
                                label = { Text("${JalaliDate.toPersianDigits(idx + 1)}. $shortName", fontSize = 11.sp) }
                            )
                        }
                    }
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                        Text("فضیلت فعال این هفته: ${FranklinVirtues.list.getOrElse(franklinVirtueIdx) { "" }}", modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    }
                    val persianDays = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        persianDays.forEachIndexed { idx, label ->
                            val checked = franklinChecks.getOrElse(idx) { false }
                            Surface(
                                onClick = { vm.toggleFranklinDayCheck(idx) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (checked) TealDeep else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(label, fontWeight = FontWeight.Bold, color = if (checked) Color.White else MaterialTheme.colorScheme.onSurface)
                                    Text(if (checked) "✓" else "•", fontSize = 11.sp, color = if (checked) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Jack Dorsey & Elon Musk Weekly Day-Theming Customizer
        item {
            val fullWeekdays = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنج‌شنبه", "جمعه")
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🗓️ تم‌بندی روزهای هفته (جک دورسی / ایلان ماسک)", style = MaterialTheme.typography.titleMedium)
                    Text("برای هر روز هفته یک محور اصلی تعیین کن تا پرش ذهنی روزانه به حداقل برسد (برای ویرایش روی هر روز بزنید):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    fullWeekdays.forEachIndexed { idx, dayName ->
                        val themeStr = dayThemes.getOrElse(idx) { "" }
                        if (editingDayIdx == idx) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = editingDayText,
                                    onValueChange = { editingDayText = it },
                                    label = { Text(dayName) },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                Button(onClick = {
                                    vm.updateDayTheme(idx, editingDayText)
                                    editingDayIdx = null
                                }) { Text("ذخیره") }
                            }
                        } else {
                            Surface(
                                onClick = { editingDayIdx = idx; editingDayText = themeStr },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(dayName, fontWeight = FontWeight.Bold, color = TealNeon, fontSize = 12.sp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(themeStr, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                    Icon(Icons.Rounded.Edit, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Weekly KPT Retrospective
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("📈 بازنگری هفتگی KPT (حفظ / مشکل / آزمایش)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = keepTxt, onValueChange = { keepTxt = it }, label = { Text("Keep — چه چیزی عالی جواب داد؟") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = problemTxt, onValueChange = { problemTxt = it }, label = { Text("Problem — چه گلوگاهی پیش آمد؟") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = tryTxt, onValueChange = { tryTxt = it }, label = { Text("Try — هفته بعد چه تغییری می‌دهم؟") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = {
                        vm.addKptRetro(keepTxt, problemTxt, tryTxt)
                        keepTxt = ""; problemTxt = ""; tryTxt = ""
                    }) { Text("ثبت بازنگری هفتگی") }
                    kptLogs.forEach { k ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("🗓️ ${k.weekLabel}", fontWeight = FontWeight.Bold)
                                if (k.keepText.isNotBlank()) Text("✅ حفظ: ${k.keepText}", style = MaterialTheme.typography.labelSmall, color = EmeraldOk)
                                if (k.problemText.isNotBlank()) Text("⚠️ مشکل: ${k.problemText}", style = MaterialTheme.typography.labelSmall, color = RoseAlert)
                                if (k.tryText.isNotBlank()) Text("🧪 آزمایش: ${k.tryText}", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("🎡 چرخ تعادل زندگی (۸ حوزه)", style = MaterialTheme.typography.titleMedium)
                    Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
                        val entries = wheel.entries.toList()
                        Canvas(Modifier.size(170.dp)) {
                            val cx = size.width / 2f; val cy = size.height / 2f; val maxR = size.minDimension / 2.2f
                            for (ring in 1..5) drawCircle(Color.Gray.copy(alpha = 0.25f), radius = maxR * ring / 5f, style = Stroke(2f))
                            val pts = entries.mapIndexed { i, e ->
                                val angle = Math.toRadians((i * 360.0 / entries.size) - 90.0)
                                val r = maxR * (e.value / 10f)
                                Offset(cx + (r * cos(angle)).toFloat(), cy + (r * sin(angle)).toFloat())
                            }
                            for (i in pts.indices) {
                                drawLine(TealNeon, pts[i], pts[(i + 1) % pts.size], strokeWidth = 5f)
                                drawCircle(TealNeon, radius = 7f, center = pts[i])
                            }
                        }
                    }
                    wheel.forEach { (domain, score) ->
                        Column {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(domain, style = MaterialTheme.typography.bodyMedium)
                                Text("${JalaliDate.toPersianDigits(score)} / ۱۰", fontWeight = FontWeight.Bold, color = TealNeon)
                            }
                            Slider(value = score.toFloat(), onValueChange = { vm.updateWheelScore(domain, it.toInt()) }, valueRange = 1f..10f, steps = 8)
                        }
                    }
                }
            }
        }

        item { Text("🌙 ژورنال پایان روزها و خودبخشودگی", style = MaterialTheme.typography.titleMedium) }
        items(logs, key = { it.id }) { log ->
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${log.dateLabel} • امتیاز ${JalaliDate.toPersianDigits(log.rating)}/۵", fontWeight = FontWeight.Bold)
                    Text("🏆 ${log.win}", color = EmeraldOk, style = MaterialTheme.typography.bodyMedium)
                    if (log.selfForgivenessNote.isNotBlank()) Text("💚 ${log.selfForgivenessNote}", style = MaterialTheme.typography.labelSmall)
                    if (log.lesson.isNotBlank()) Text("💡 ${log.lesson}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("🧹 پاکسازی کامل همه داده‌ها") },
            text = { Text("مطمئنید می‌خواهید همه کارها، عادت‌ها، اهداف و ژورنال‌ها پاک شوند و از صفر شروع کنید؟") },
            confirmButton = {
                Button(
                    onClick = { vm.clearAllData(); confirmClearAll = false },
                    colors = ButtonDefaults.buttonColors(containerColor = RoseAlert)
                ) { Text("بله، همه را پاک کن") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("انصراف") }
            }
        )
    }
}
