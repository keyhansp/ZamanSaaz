package ir.zamansaz.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.service.DeviceCalendarSync
import ir.zamansaz.pro.ui.theme.*
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.util.JalaliDay
import ir.zamansaz.pro.viewmodel.PlannerViewModel

@Composable
fun CalendarScreen(
    vm: PlannerViewModel,
    onRequestCalendarPermission: () -> Unit
) {
    val context = LocalContext.current
    val tasks by vm.tasks.collectAsState()
    val selectedDate by vm.selectedDate.collectAsState()
    val deviceEvents by vm.deviceEvents.collectAsState()

    var viewYear by remember { mutableIntStateOf(selectedDate.year) }
    var viewMonth by remember { mutableIntStateOf(selectedDate.month) }
    var quickTaskForDay by remember { mutableStateOf("") }

    val today = remember { JalaliDate.today() }
    val daysCount = JalaliDate.daysInMonth(viewYear, viewMonth)
    val startOffset = JalaliDate.firstDayOfMonthOffset(viewYear, viewMonth)
    val selectedKey = selectedDate.key()
    val tasksForSelectedDay = tasks.filter { it.scheduledDateJalali == selectedKey }
    val daysWithTasks = tasks.map { it.scheduledDateJalali }.toSet()
    val freshStartMsg = JalaliDate.freshStartLandmark(selectedDate)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp)
    ) {
        // Fresh Start Effect Banner (Dai, Milkman & Riis, 2014)
        if (freshStartMsg != null) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Text(
                        text = freshStartMsg,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Monthly Jalali Calendar Card
        item {
            Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (viewMonth == 1) { viewMonth = 12; viewYear-- } else viewMonth--
                        }) { Icon(Icons.Rounded.ChevronRight, contentDescription = "ماه قبل") }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "${JalaliDate.monthNames[viewMonth - 1]} ${JalaliDate.toPersianDigits(viewYear)}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            TextButton(
                                onClick = {
                                    viewYear = today.year; viewMonth = today.month; vm.selectJalaliDate(today)
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) { Text("برو به امروز", fontSize = 11.sp) }
                        }

                        IconButton(onClick = {
                            if (viewMonth == 12) { viewMonth = 1; viewYear++ } else viewMonth++
                        }) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "ماه بعد") }
                    }

                    // Weekday headers
                    Row(Modifier.fillMaxWidth()) {
                        JalaliDate.shortWeekDays.forEach { wd ->
                            Text(
                                wd,
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Calendar Grid Rows
                    val totalCells = startOffset + daysCount
                    val rows = (totalCells + 6) / 7
                    for (r in 0 until rows) {
                        Row(Modifier.fillMaxWidth()) {
                            for (c in 0 until 7) {
                                val cellIndex = r * 7 + c
                                val dayNum = cellIndex - startOffset + 1
                                if (dayNum in 1..daysCount) {
                                    val cellDay = JalaliDay(viewYear, viewMonth, dayNum)
                                    val isSelected = cellDay == selectedDate
                                    val isToday = cellDay == today
                                    val hasTasks = daysWithTasks.contains(cellDay.key())
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(2.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                when {
                                                    isSelected -> TealDeep
                                                    isToday -> MaterialTheme.colorScheme.primaryContainer
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .clickable { vm.selectJalaliDate(cellDay) }
                                            .padding(vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            JalaliDate.toPersianDigits(dayNum),
                                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (isSelected || isToday) FontWeight.ExtraBold else FontWeight.Medium,
                                            fontSize = 13.sp
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Box(
                                            Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(if (hasTasks) (if (isSelected) Color.White else TealNeon) else Color.Transparent)
                                        )
                                    }
                                } else {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Google / Android Calendar Sync Strip
        item {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📅 همگام‌سازی تقویم گوگل / گوشی", style = MaterialTheme.typography.titleMedium)
                        FilledTonalButton(onClick = onRequestCalendarPermission, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                            Text("بروزرسانی", fontSize = 11.sp)
                        }
                    }
                    if (deviceEvents.isEmpty()) {
                        Text("برای نمایش جلسات Google Calendar روی دکمه بروزرسانی بزنید و مجوز تقویم را تایید کنید.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        deviceEvents.forEach { ev ->
                            Text("• ${JalaliDate.toPersianDigits(ev.startTimeText)} — ${ev.title} (${JalaliDate.toPersianDigits(ev.durationMin)} د)", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // Add task directly to selected Jalali date
        item {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("کارهای ${JalaliDate.formatDay(selectedDate)}", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = quickTaskForDay, onValueChange = { quickTaskForDay = it },
                            label = { Text("ثبت کار برای این روز (مثلاً: جلسه ساعت 11)") },
                            modifier = Modifier.weight(1f), singleLine = true
                        )
                        Button(onClick = {
                            vm.quickAddNaturalLanguage(quickTaskForDay, targetDateKey = selectedKey)
                            quickTaskForDay = ""
                        }) { Text("ثبت") }
                    }
                }
            }
        }

        if (tasksForSelectedDay.isEmpty()) {
            item {
                Text("کاری برای این تاریخ ثبت نشده است.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(tasksForSelectedDay, key = { "cal_${it.id}" }) { t ->
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = t.completed, onCheckedChange = { vm.toggleTaskComplete(t) })
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "${if (t.scheduledStart.isNotBlank()) "ساعت ${JalaliDate.toPersianDigits(t.scheduledStart)} • " else ""}${JalaliDate.toPersianDigits(t.estMinutes)} دقیقه${if (t.recurrenceRule != "NONE") " • 🔁" else ""}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        IconButton(onClick = { vm.scheduleAlarmForTask(t) }) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = "یادآور", tint = AmberWarm)
                        }
                        IconButton(onClick = { DeviceCalendarSync.exportTaskToGoogleCalendar(context, t.title, t.ifThen, t.estMinutes) }) {
                            Icon(Icons.Rounded.EventAvailable, contentDescription = "ارسال به گوگل کلندر", tint = TealNeon)
                        }
                    }
                }
            }
        }
    }
}
