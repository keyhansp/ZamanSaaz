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
import ir.zamansaz.pro.service.DigitalWellbeingTracker
import ir.zamansaz.pro.service.DndFocusController
import ir.zamansaz.pro.ui.theme.*
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.viewmodel.FocusMode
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
    val deviceEvents by vm.deviceEvents.collectAsState()

    val scheduled = tasks.filter { it.scheduledStart.isNotBlank() }.sortedBy { it.scheduledStart }
    val scheduledMin = scheduled.sumOf { it.estMinutes }
    val capacityPct = ((scheduledMin.toFloat() / (workHours * 60).coerceAtLeast(60)) * 100).toInt().coerceIn(0, 100)
    val mits = tasks.filter { it.isMIT }
    val freshStartToday = remember { JalaliDate.freshStartLandmark(JalaliDate.today()) }

    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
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
                    Text(JalaliDate.todayFormatted(), color = Color(0xFFCCFBF1), style = MaterialTheme.typography.bodyMedium)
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

        if (deviceEvents.isNotEmpty()) {
            item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("📅 رویدادهای امروز از تقویم گوشی", style = MaterialTheme.typography.labelLarge)
                        deviceEvents.take(3).forEach { ev ->
                            Text("• ${JalaliDate.toPersianDigits(ev.startTimeText)} — ${ev.title}", style = MaterialTheme.typography.bodyMedium)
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
        items(mits, key = { "mit_${it.id}" }) { task ->
            TaskCard(task = task, vm = vm, onMicro = { onStartMicroFocus(task.id) }, onFocus = { onStartFocus(task.id) })
        }

        item {
            Text("✨ عادت‌های ۶۶ روزه (Lally et al.)", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(habits, key = { it.id }) { h ->
                    val pct = ((h.daysDone / 66f) * 100).toInt().coerceIn(0, 100)
                    Card(
                        onClick = { vm.toggleHabit(h) },
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (h.completedToday) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier.width(170.dp)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(h.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                            Text("روز ${JalaliDate.toPersianDigits(h.daysDone)} از ۶۶ • ${JalaliDate.toPersianDigits(h.weekHits)}/۷", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        item { Text("🗓️ خط زمانی بلوک‌بندی امروز", style = MaterialTheme.typography.titleMedium) }
        items(scheduled, key = { "tl_${it.id}" }) { task ->
            TaskCard(task = task, vm = vm, onMicro = { onStartMicroFocus(task.id) }, onFocus = { onStartFocus(task.id) })
        }
    }
}

@Composable
private fun TaskCard(task: TaskEntity, vm: PlannerViewModel, onMicro: () -> Unit, onFocus: () -> Unit) {
    Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                IconButton(onClick = { vm.scheduleAlarmForTask(task) }) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = "یادآور دقیق", tint = AmberWarm)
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
            if (!task.completed) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onMicro, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("⚡ شروع ۲ دقیقه‌ای", fontSize = 11.sp)
                    }
                    Button(onClick = onFocus, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(16.dp))
                        Text("تمرکز", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun MatrixWoopScreen(vm: PlannerViewModel, onVoiceCapture: () -> Unit) {
    val tasks by vm.tasks.collectAsState()
    val woops by vm.woops.collectAsState()
    val preMortems by vm.preMortems.collectAsState()

    var nlpInput by remember { mutableStateOf("") }
    var ifThenInput by remember { mutableStateOf("") }
    var bundleInput by remember { mutableStateOf("") }
    var selectedRecurrence by remember { mutableStateOf(RecurrenceType.NONE) }

    var wish by remember { mutableStateOf("") }
    var intrinsicWhy by remember { mutableStateOf("") }
    var obstacle by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf("") }

    var pmProject by remember { mutableStateOf("") }
    var pmCause by remember { mutableStateOf("") }
    var pmPrevent by remember { mutableStateOf("") }

    val wipCount = tasks.count { it.inProgress && !it.completed }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)
    ) {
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
            val qTasks = tasks.filter { it.quadrant == qKey }
            item { Text("$qLabel (${JalaliDate.toPersianDigits(qTasks.size)})", style = MaterialTheme.typography.titleMedium) }
            items(qTasks, key = { "m_${it.id}" }) { t ->
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = t.completed, onCheckedChange = { vm.toggleTaskComplete(t) })
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${JalaliDate.toPersianDigits(t.estMinutes)} دقیقه ${if (t.inProgress) "• 🟢 در جریان (WIP)" else ""}", style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(onClick = { vm.toggleTaskWip(t) }) {
                            Icon(Icons.Rounded.Bolt, null, tint = if (t.inProgress) EmeraldOk else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.toggleTaskMit(t) }) {
                            Icon(Icons.Rounded.Star, null, tint = if (t.isMIT) AmberWarm else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.deleteTask(t) }) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = RoseAlert)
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
}

@Composable
fun FocusScreen(vm: PlannerViewModel) {
    val context = LocalContext.current
    val timer by vm.timerState.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val distractions by vm.distractions.collectAsState()
    val autoDnd by vm.autoDndEnabled.collectAsState()

    var parkText by remember { mutableStateOf("") }
    var showForgivenessCard by remember { mutableStateOf(false) }
    var showMicroBreak by remember { mutableStateOf(false) }

    val activeTask = tasks.find { it.id == timer.activeTaskId } ?: tasks.firstOrNull { !it.completed }
    val mins = timer.remainingSec / 60
    val secs = timer.remainingSec % 60
    val totalSec = (if (timer.isWorkPhase) timer.mode.workMinutes else timer.mode.restMinutes) * 60
    val progress = if (totalSec > 0) timer.remainingSec.toFloat() / totalSec else 0f

    // 4-4-4-4 Box Breathing cycle cue (16 seconds loop)
    val breathPhase = when ((timer.remainingSec % 16) / 4) {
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

        // Micro-Break & 4-4-4-4 Box Breathing Recovery (Albulescu et al., 2022, PLOS ONE)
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
    val dark by vm.darkTheme.collectAsState()
    val dynamic by vm.dynamicColor.collectAsState()
    val biometric by vm.biometricEnabled.collectAsState()
    val chrono by vm.chronotype.collectAsState()
    val hours by vm.workHours.collectAsState()

    var keepTxt by remember { mutableStateOf("") }
    var problemTxt by remember { mutableStateOf("") }
    var tryTxt by remember { mutableStateOf("") }

    val estTotal = tasks.sumOf { it.estMinutes }.coerceAtLeast(1)
    val actTotal = tasks.sumOf { it.actualMinutes }
    val doneCount = tasks.count { it.completed }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)
    ) {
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

        // Settings, Security & JSON Backup/Restore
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

        // Weekly KPT Retrospective (Keep / Problem / Try)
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
}
