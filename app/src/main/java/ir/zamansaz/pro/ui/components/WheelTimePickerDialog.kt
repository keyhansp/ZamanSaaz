package ir.zamansaz.pro.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import ir.zamansaz.pro.ui.theme.RoseAlert
import ir.zamansaz.pro.ui.theme.TealNeon
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Alarm-style OLED dual-wheel time picker (Hour 00..23 & Minute 00..59),
 * matching the native Android alarm scroll wheel UX.
 */
@Composable
fun WheelTimePickerDialog(
    initialTime: String,
    title: String = "تنظیم ساعت",
    onDismiss: () -> Unit,
    onClear: (() -> Unit)? = null,
    onConfirm: (String) -> Unit
) {
    val parsed = remember(initialTime) { parseHourMinute(initialTime) }
    var selectedHour by remember(initialTime) { mutableIntStateOf(parsed.first) }
    var selectedMinute by remember(initialTime) { mutableIntStateOf(parsed.second) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF0A0E12),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top bar: X (Cancel) — Title — ✓ (Confirm)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "انصراف", tint = Color.White.copy(alpha = 0.85f))
                    }
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = {
                        onConfirm("%02d:%02d".format(selectedHour, selectedMinute))
                    }) {
                        Icon(Icons.Rounded.Check, contentDescription = "تأیید", tint = TealNeon)
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Dual scrollable wheels strictly LTR (HH : mm)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        // Subtle center selection band
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.78f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(0.76f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            NumberWheelColumn(
                                range = 0..23,
                                initialValue = selectedHour,
                                onValueChanged = { selectedHour = it },
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = ":",
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            NumberWheelColumn(
                                range = 0..59,
                                initialValue = selectedMinute,
                                onValueChanged = { selectedMinute = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (onClear != null && initialTime.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = onClear) {
                        Text("حذف ساعت", color = RoseAlert, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberWheelColumn(
    range: IntRange,
    initialValue: Int,
    onValueChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val values = remember(range) { range.toList() }
    val itemHeight = 46.dp
    // 2 empty spacers above and 2 below so index `v` centers cleanly when firstVisibleItemIndex == v
    val paddedCount = values.size + 4
    val safeInitial = initialValue.coerceIn(range.first, range.last) - range.first
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitial)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val scope = rememberCoroutineScope()

    val centeredIndex by remember {
        derivedStateOf {
            val base = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            val idx = if (offset > 55) base + 1 else base
            idx.coerceIn(0, values.lastIndex)
        }
    }

    LaunchedEffect(centeredIndex) {
        onValueChanged(values[centeredIndex])
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        modifier = modifier.height(itemHeight * 5),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(paddedCount) { rawIdx ->
            val valueIdx = rawIdx - 2
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .let { baseMod ->
                        if (valueIdx in values.indices) {
                            baseMod.clickable {
                                scope.launch { listState.animateScrollToItem(valueIdx) }
                            }
                        } else baseMod
                    },
                contentAlignment = Alignment.Center
            ) {
                if (valueIdx in values.indices) {
                    val dist = abs(valueIdx - centeredIndex)
                    val fontSize = when (dist) {
                        0 -> 30.sp
                        1 -> 21.sp
                        else -> 15.sp
                    }
                    val alpha = when (dist) {
                        0 -> 1.0f
                        1 -> 0.45f
                        else -> 0.22f
                    }
                    Text(
                        text = "%02d".format(values[valueIdx]),
                        color = Color.White.copy(alpha = alpha),
                        fontSize = fontSize,
                        fontWeight = if (dist == 0) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

private fun parseHourMinute(raw: String): Pair<Int, Int> {
    val latin = raw.trim()
        .replace('۰', '0').replace('۱', '1').replace('۲', '2').replace('۳', '3').replace('۴', '4')
        .replace('۵', '5').replace('۶', '6').replace('۷', '7').replace('۸', '8').replace('۹', '9')
    val parts = latin.split(":")
    if (parts.size == 2) {
        val h = parts[0].filter { it.isDigit() }.toIntOrNull()
        val m = parts[1].filter { it.isDigit() }.toIntOrNull()
        if (h != null && m != null) {
            return h.coerceIn(0, 23) to m.coerceIn(0, 59)
        }
    }
    val cal = java.util.Calendar.getInstance()
    return cal.get(java.util.Calendar.HOUR_OF_DAY) to cal.get(java.util.Calendar.MINUTE)
}
