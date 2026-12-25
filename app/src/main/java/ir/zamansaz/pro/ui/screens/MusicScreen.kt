package ir.zamansaz.pro.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ir.zamansaz.pro.music.*
import ir.zamansaz.pro.ui.theme.*
import ir.zamansaz.pro.util.JalaliDate
import kotlin.math.roundToInt

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return JalaliDate.toPersianDigits("${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}")
}

@Composable
fun MusicScreen(musicVm: MusicViewModel) {
    val context = LocalContext.current
    val library by musicVm.library.collectAsState()
    val queue by musicVm.queue.collectAsState()
    val playback by musicVm.playback.collectAsState()
    val dsp by musicVm.dsp.collectAsState()
    val favorites by musicVm.favorites.collectAsState()
    val playlists by musicVm.playlists.collectAsState()
    val lyrics by musicVm.lyrics.collectAsState()
    val bars by musicVm.visualizerBars.collectAsState()
    val isScanning by musicVm.isScanning.collectAsState()

    var subTab by remember { mutableIntStateOf(0) } // 0=Player, 1=EQ/DSP, 2=Library, 3=Lyrics/Queue
    var showSleepDialog by remember { mutableStateOf(false) }
    var showTrackInfoDialog by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showAddToPlaylistTrack by remember { mutableStateOf<AudioTrackItem?>(null) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }

    val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) musicVm.scanLibrary()
    }

    val pickAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            musicVm.importDirectAudioUris(uris)
            subTab = 0
        }
    }

    val pickLrcLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!raw.isNullOrBlank()) musicVm.saveLyricsForCurrentTrack(raw)
            } catch (_: Exception) {
            }
        }
    }

    // Auto-scan once if permission is already granted
    LaunchedEffect(Unit) {
        if (library.isEmpty() && ContextCompat.checkSelfPermission(context, audioPerm) == PackageManager.PERMISSION_GRANTED) {
            musicVm.scanLibrary()
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Sub-navigation pills (Now Playing / 20-Band EQ & DSP / Library / Lyrics & Queue)
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val tabs = listOf(
                0 to "🎧 پخش‌کننده",
                1 to "🎛️ اکولایزر ۲۰ بانده و DSP",
                2 to "📚 کتابخانه (${JalaliDate.toPersianDigits(library.size)})",
                3 to "📝 متن و صف"
            )
            items(tabs) { (idx, title) ->
                FilterChip(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    label = { Text(title, fontSize = 12.sp, fontWeight = if (subTab == idx) FontWeight.Bold else FontWeight.Normal) }
                )
            }
        }

        when (subTab) {
            0 -> NowPlayingTab(
                playback = playback,
                dsp = dsp,
                bars = bars,
                isFavorite = playback.currentTrack?.uri?.toString()?.let { favorites.contains(it) } == true,
                musicVm = musicVm,
                onOpenSleep = { showSleepDialog = true },
                onOpenInfo = { showTrackInfoDialog = true },
                onOpenLibrary = { subTab = 2 },
                onPickFiles = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                onAddToPlaylist = { playback.currentTrack?.let { showAddToPlaylistTrack = it } }
            )
            1 -> EqualizerDspTab(dsp = dsp, musicVm = musicVm)
            2 -> MusicLibraryTab(
                library = library,
                favorites = favorites,
                playlists = playlists,
                isScanning = isScanning,
                currentTrackUri = playback.currentTrack?.uri?.toString(),
                onRequestScan = {
                    if (ContextCompat.checkSelfPermission(context, audioPerm) == PackageManager.PERMISSION_GRANTED) {
                        musicVm.scanLibrary()
                    } else {
                        permLauncher.launch(audioPerm)
                    }
                },
                onPickDirectFiles = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                onPlayTrack = { track, list ->
                    musicVm.playTrackFromLibrary(track, list)
                    subTab = 0
                },
                onToggleFav = { musicVm.toggleFavorite(it) },
                onAddToPlaylist = { showAddToPlaylistTrack = it },
                onCreatePlaylist = { showNewPlaylistDialog = true },
                onDeletePlaylist = { musicVm.deletePlaylist(it) }
            )
            3 -> LyricsAndQueueTab(
                playback = playback,
                lyrics = lyrics,
                queue = queue,
                onImportLrc = { pickLrcLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                onEditLyrics = { showLyricsEditor = true },
                onPlayQueueIndex = { idx -> musicVm.playQueue(queue, idx) }
            )
        }
    }

    // Sleep Timer Dialog (up to 24 hours)
    if (showSleepDialog) {
        var customMin by remember { mutableStateOf("45") }
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("🌙 تایمر خواب (تا ۲۴ ساعت با محو تدریجی)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(0 to "خاموش", 15 to "۱۵ د", 30 to "۳۰ د", 60 to "۱ س", 120 to "۲ س").forEach { (m, lbl) ->
                            FilledTonalButton(
                                onClick = { musicVm.setSleepTimerMinutes(m); showSleepDialog = false },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)
                            ) { Text(lbl, fontSize = 10.sp, maxLines = 1) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = customMin,
                            onValueChange = { customMin = it.filter { c -> c.isDigit() } },
                            label = { Text("دقیقه دلخواه (تا ۱۴۴۰)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(onClick = {
                            musicVm.setSleepTimerMinutes(customMin.toIntOrNull() ?: 30)
                            showSleepDialog = false
                        }) { Text("تنظیم") }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("بستن") } }
        )
    }

    // Track Tag / Technical Info Inspector
    if (showTrackInfoDialog) {
        val t = playback.currentTrack
        AlertDialog(
            onDismissRequest = { showTrackInfoDialog = false },
            title = { Text("ℹ️ مشخصات و تگ‌های فایل صوتی") },
            text = {
                if (t == null) {
                    Text("هنوز آهنگی انتخاب نشده است.")
                } else {
                    val mb = String.format("%.2f", t.sizeBytes / (1024f * 1024f))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("عنوان: ${t.title}", fontWeight = FontWeight.Bold)
                        Text("هنرمند: ${t.artist}")
                        Text("آلبوم: ${t.album}")
                        Text("فرمت: ${t.formatBadge} (${t.mimeType})")
                        Text("بیت‌ریت تقریبی: ${JalaliDate.toPersianDigits(t.bitrateKbps)} kbps")
                        if (t.sampleRateHz > 0) Text("نرخ نمونه‌برداری: ${JalaliDate.toPersianDigits(t.sampleRateHz)} Hz")
                        Text("حجم فایل: ${JalaliDate.toPersianDigits(mb)} مگابایت")
                        Text("پوشه: ${t.folderPath}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = { Button(onClick = { showTrackInfoDialog = false }) { Text("بستن") } }
        )
    }

    // Lyrics Editor Dialog
    if (showLyricsEditor) {
        var rawLrc by remember { mutableStateOf(lyrics.joinToString("\n") { it.text }) }
        AlertDialog(
            onDismissRequest = { showLyricsEditor = false },
            title = { Text("📝 ثبت یا ویرایش متن آهنگ (پشتیبانی از فرمت LRC)") },
            text = {
                OutlinedTextField(
                    value = rawLrc,
                    onValueChange = { rawLrc = it },
                    label = { Text("متن ساده یا [00:15.00] متن همگام...") },
                    modifier = Modifier.fillMaxWidth().height(200.dp)
                )
            },
            confirmButton = {
                Button(onClick = {
                    musicVm.saveLyricsForCurrentTrack(rawLrc)
                    showLyricsEditor = false
                }) { Text("ذخیره متن") }
            },
            dismissButton = { TextButton(onClick = { showLyricsEditor = false }) { Text("انصراف") } }
        )
    }

    // Add to Playlist Dialog
    showAddToPlaylistTrack?.let { targetTrack ->
        AlertDialog(
            onDismissRequest = { showAddToPlaylistTrack = null },
            title = { Text("📂 افزودن به پلی‌لیست") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (playlists.isEmpty()) {
                        Text("هنوز پلی‌لیستی نساخته‌اید.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        playlists.keys.forEach { name ->
                            FilledTonalButton(
                                onClick = {
                                    musicVm.addTrackToPlaylist(name, targetTrack)
                                    showAddToPlaylistTrack = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("🎵 $name") }
                        }
                    }
                    OutlinedButton(
                        onClick = { showAddToPlaylistTrack = null; showNewPlaylistDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("+ ساخت پلی‌لیست جدید") }
                }
            },
            confirmButton = { TextButton(onClick = { showAddToPlaylistTrack = null }) { Text("بستن") } }
        )
    }

    // Create Playlist Dialog
    if (showNewPlaylistDialog) {
        var plName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("📂 ساخت پلی‌لیست جدید") },
            text = {
                OutlinedTextField(value = plName, onValueChange = { plName = it }, label = { Text("نام پلی‌لیست (مثلاً: تمرکز عمیق)") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    musicVm.createPlaylist(plName)
                    showNewPlaylistDialog = false
                }) { Text("ایجاد") }
            },
            dismissButton = { TextButton(onClick = { showNewPlaylistDialog = false }) { Text("انصراف") } }
        )
    }
}

@Composable
private fun NowPlayingTab(
    playback: MusicPlaybackState,
    dsp: MusicDspState,
    bars: List<Float>,
    isFavorite: Boolean,
    musicVm: MusicViewModel,
    onOpenSleep: () -> Unit,
    onOpenInfo: () -> Unit,
    onOpenLibrary: () -> Unit,
    onPickFiles: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val track = playback.currentTrack
    val dur = playback.durationMs.coerceAtLeast(1L)
    val pos = playback.positionMs.coerceIn(0L, dur)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Album Art / Disc
                    Box(
                        modifier = Modifier
                            .size(210.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .background(Brush.linearGradient(listOf(TealDeep, Color(0xFF1E3A8A), Color(0xFF312E81)))),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playback.currentAlbumArt != null) {
                            Image(
                                bitmap = playback.currentAlbumArt.asImageBitmap(),
                                contentDescription = "کاور آلبوم",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(96.dp), tint = TealNeon.copy(alpha = 0.85f))
                        }
                        if (track != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Black.copy(alpha = 0.65f),
                                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                            ) {
                                Text(
                                    track.formatBadge,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    color = TealNeon,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Live 24-Bar Audio Spectrum Visualizer
                    Canvas(Modifier.fillMaxWidth().height(46.dp)) {
                        val count = bars.size.coerceAtLeast(1)
                        val gap = 6f
                        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(4f)
                        bars.forEachIndexed { idx, amp ->
                            val h = (size.height * amp).coerceAtLeast(6f)
                            val c = when {
                                idx < 8 -> TealNeon
                                idx < 16 -> IndigoAccent
                                else -> AmberWarm
                            }
                            drawRoundRect(
                                color = c,
                                topLeft = Offset(idx * (barW + gap), size.height - h),
                                size = Size(barW, h),
                                cornerRadius = CornerRadius(6f, 6f)
                            )
                        }
                    }

                    // Track Title, Artist & Favorite
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                track?.title ?: "موزیک‌پلیر حرفه‌ای SONIC",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                track?.let { "${it.artist} • ${it.album}" } ?: "از «کتابخانه» یا «انتخاب فایل» آهنگ باز کنید",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (track != null) {
                            IconButton(onClick = { musicVm.toggleFavorite(track) }) {
                                Icon(
                                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "علاقه‌مندی",
                                    tint = if (isFavorite) RoseAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (track == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = onOpenLibrary, modifier = Modifier.weight(1f)) {
                                Text("📚 کتابخانه گوشی", fontSize = 12.sp)
                            }
                            FilledTonalButton(onClick = onPickFiles, modifier = Modifier.weight(1f)) {
                                Text("+ انتخاب فایل", fontSize = 12.sp)
                            }
                        }
                    }

                    // Seekbar + Elapsed / Total + A-B Status
                    Column(Modifier.fillMaxWidth()) {
                        Slider(
                            value = pos.toFloat(),
                            onValueChange = { musicVm.seekTo(it.toLong()) },
                            valueRange = 0f..dur.toFloat(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatDurationMs(pos), style = MaterialTheme.typography.labelSmall, color = TealNeon)
                            if (playback.pointAMs != null) {
                                val abTxt = if (playback.pointBMs != null) {
                                    "🔁 A ${formatDurationMs(playback.pointAMs)} ↔ B ${formatDurationMs(playback.pointBMs)}"
                                } else {
                                    "🔁 A: ${formatDurationMs(playback.pointAMs)} (نقطه B را بزنید)"
                                }
                                Text(abTxt, style = MaterialTheme.typography.labelSmall, color = AmberWarm, fontWeight = FontWeight.Bold)
                            }
                            Text(formatDurationMs(dur), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    // Main Transport Controls (Prev / REW / Play-Pause / FF / Next)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { musicVm.toggleShuffle() }) {
                            Icon(Icons.Rounded.Shuffle, "پخش تصادفی", tint = if (playback.shuffleEnabled) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { musicVm.prevTrack() }) {
                            Icon(Icons.Rounded.SkipPrevious, "قبلی", Modifier.size(30.dp))
                        }
                        IconButton(onClick = { musicVm.skipBackward() }) {
                            Icon(Icons.Rounded.Replay10, "عقب", Modifier.size(26.dp))
                        }
                        FilledIconButton(
                            onClick = { musicVm.togglePlayPause() },
                            modifier = Modifier.size(62.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TealDeep, contentColor = Color.White)
                        ) {
                            Icon(
                                if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "پخش/توقف",
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        IconButton(onClick = { musicVm.skipForward() }) {
                            Icon(Icons.Rounded.Forward10, "جلو", Modifier.size(26.dp))
                        }
                        IconButton(onClick = { musicVm.nextTrack() }) {
                            Icon(Icons.Rounded.SkipNext, "بعدی", Modifier.size(30.dp))
                        }
                        IconButton(onClick = { musicVm.cycleRepeatMode() }) {
                            Icon(
                                if (playback.repeatMode == MusicRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = playback.repeatMode.label,
                                tint = if (playback.repeatMode != MusicRepeatMode.OFF) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Active DSP & Speed Quick Strip
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "🎛️ ${if (dsp.masterEnabled) JetAudioPresets.all32[dsp.presetIndex].name else "DSP خاموش"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TealNeon,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "سرعت ${JalaliDate.toPersianDigits((dsp.speed * 100).roundToInt())}٪ • گام ${if (dsp.pitchSemitones >= 0) "+" else ""}${JalaliDate.toPersianDigits(dsp.pitchSemitones)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }

        // Pro Feature Quick Actions (A-B Repeat, Sleep Timer, Shake-to-Next, Playlist, Info)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = playback.pointAMs != null,
                        onClick = { musicVm.toggleABRepeat() },
                        label = { Text("🔁 تکرار A↔B", fontSize = 11.sp) }
                    )
                }
                item {
                    val sleepLabel = if (playback.sleepRemainingSec > 0) {
                        "🌙 ${JalaliDate.toPersianDigits(playback.sleepRemainingSec / 60)}:${JalaliDate.toPersianDigits((playback.sleepRemainingSec % 60).toString().padStart(2, '0'))}"
                    } else "🌙 تایمر خواب"
                    FilterChip(
                        selected = playback.sleepRemainingSec > 0,
                        onClick = onOpenSleep,
                        label = { Text(sleepLabel, fontSize = 11.sp) }
                    )
                }
                item {
                    FilterChip(
                        selected = playback.shakeToNext,
                        onClick = { musicVm.setShakeToNext(!playback.shakeToNext) },
                        label = { Text("📳 تکان = بعدی", fontSize = 11.sp) }
                    )
                }
                item {
                    AssistChip(onClick = onAddToPlaylist, label = { Text("📂 پلی‌لیست", fontSize = 11.sp) })
                }
                item {
                    AssistChip(onClick = onOpenInfo, label = { Text("ℹ️ تگ و اطلاعات", fontSize = 11.sp) })
                }
            }
        }
    }
}

@Composable
private fun EqualizerDspTab(dsp: MusicDspState, musicVm: MusicViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        // Master Switch + 32 Presets + 20-Band Graphic Equalizer
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("🎛️ اکولایزر گرافیکی ۲۰ بانده (jetAudio Pro)", style = MaterialTheme.typography.titleMedium)
                            Text("۳۲ پریست حرفه‌ای + کنترل دقیق ۳۱Hz تا ۱۶KHz (رایگان و کامل)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = dsp.masterEnabled, onCheckedChange = { musicVm.setMasterDspEnabled(it) })
                    }

                    // 32 Presets Horizontal Selector
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(JetAudioPresets.all32) { idx, preset ->
                            FilterChip(
                                selected = dsp.presetIndex == idx,
                                onClick = { musicVm.applyEqPreset(idx) },
                                label = { Text(preset.name, fontSize = 11.sp) }
                            )
                        }
                    }

                    // 20-Band Vertical Sliders Row (Scrollable)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dsp.bandGainsDb.forEachIndexed { idx, gain ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.width(38.dp)
                            ) {
                                Text(
                                    "${if (gain > 0f) "+" else ""}${gain.roundToInt()}",
                                    fontSize = 10.sp,
                                    color = if (gain > 0f) TealNeon else if (gain < 0f) AmberWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                Box(
                                    modifier = Modifier.height(140.dp).width(34.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Slider(
                                        value = gain,
                                        onValueChange = { musicVm.setBandGain(idx, it) },
                                        valueRange = -12f..12f,
                                        enabled = dsp.masterEnabled,
                                        modifier = Modifier
                                            .graphicsLayer {
                                                rotationZ = 270f
                                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                                            }
                                            .layout { measurable, constraints ->
                                                val placeable = measurable.measure(
                                                    Constraints(
                                                        minWidth = constraints.minHeight,
                                                        maxWidth = constraints.maxHeight,
                                                        minHeight = constraints.minWidth,
                                                        maxHeight = constraints.maxWidth
                                                    )
                                                )
                                                layout(placeable.height, placeable.width) {
                                                    placeable.place(-placeable.width / 2 + placeable.height / 2, -placeable.height / 2 + placeable.width / 2)
                                                }
                                            }
                                            .width(136.dp)
                                    )
                                }
                                Text(
                                    JetAudioPresets.frequencyLabels[idx],
                                    fontSize = 9.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        // jetAudio Signature Sound Effects (X-Bass, X-Wide, Crystalizer, AGC, Loudness, Reverb, Stereo Balance)
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("🔊 افکت‌های صوتی حرفه‌ای (X-Bass / X-Wide / Crystalizer / AGC)", style = MaterialTheme.typography.titleMedium)

                    DspSliderRow("🔥 X-Bass (تقویت بیس عمیق)", "${JalaliDate.toPersianDigits(dsp.xBass / 10)}٪", dsp.xBass.toFloat(), 0f..1000f, dsp.masterEnabled) {
                        musicVm.setXBass(it.toInt())
                    }
                    DspSliderRow("🌐 X-Wide (فضاسازی سه‌بعدی 3D)", "${JalaliDate.toPersianDigits(dsp.xWide / 10)}٪", dsp.xWide.toFloat(), 0f..1000f, dsp.masterEnabled) {
                        musicVm.setXWide(it.toInt())
                    }
                    DspSliderRow("💎 Crystalizer (شفافیت و تفکیک Hi-Res)", "${JalaliDate.toPersianDigits(dsp.crystalizer)}٪", dsp.crystalizer.toFloat(), 0f..100f, dsp.masterEnabled) {
                        musicVm.setCrystalizer(it.toInt())
                    }
                    DspSliderRow("📢 تقویت بلندی صدا (Loudness)", "+${JalaliDate.toPersianDigits(dsp.loudnessMb / 100)} dB", dsp.loudnessMb.toFloat(), 0f..1200f, dsp.masterEnabled) {
                        musicVm.setLoudnessBoost(it.toInt())
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("🎚️ AGC (کنترل خودکار بهره + لیمیتر ضد دیستورشن)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("جلوگیری از افت و خیز ناگهانی صدا بین آهنگ‌ها", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = dsp.agcEnabled, onCheckedChange = { musicVm.setAgcEnabled(it) }, enabled = dsp.masterEnabled)
                    }

                    Text("🏛️ افکت محیطی Reverb (۷ سالن):", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ReverbRoom.entries) { room ->
                            FilterChip(
                                selected = dsp.reverb == room,
                                onClick = { musicVm.setReverb(room) },
                                label = { Text(room.label, fontSize = 11.sp) }
                            )
                        }
                    }

                    val balLabel = when {
                        dsp.stereoBalance < -0.08f -> "چپ ${JalaliDate.toPersianDigits((-dsp.stereoBalance * 100).roundToInt())}٪"
                        dsp.stereoBalance > 0.08f -> "راست ${JalaliDate.toPersianDigits((dsp.stereoBalance * 100).roundToInt())}٪"
                        else -> "متعادل (مرکز)"
                    }
                    DspSliderRow("⚖️ تعادل استریو چپ / راست (Balance)", balLabel, dsp.stereoBalance, -1f..1f, dsp.masterEnabled) {
                        musicVm.setStereoBalance(if (kotlin.math.abs(it) < 0.06f) 0f else it)
                    }
                }
            }
        }

        // Speed (50%-200%), Independent Pitch Shifter (-12..+12), Crossfade & FF/REW Interval
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("⚡ سرعت، تغییر گام (Pitch) و Crossfade", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { musicVm.setPlaybackSpeed(1.0f); musicVm.setPitchSemitones(0) }) {
                            Text("بازنشانی", fontSize = 11.sp)
                        }
                    }
                    DspSliderRow("⏩ سرعت پخش (۵۰٪ تا ۲۰۰٪)", "${JalaliDate.toPersianDigits((dsp.speed * 100).roundToInt())}٪", dsp.speed, 0.5f..2.0f, true) {
                        musicVm.setPlaybackSpeed((it * 20).roundToInt() / 20f)
                    }
                    DspSliderRow("🎼 تغییر گام صدا (Pitch Shifter)", "${if (dsp.pitchSemitones >= 0) "+" else ""}${JalaliDate.toPersianDigits(dsp.pitchSemitones)} نیم‌پرده", dsp.pitchSemitones.toFloat(), -12f..12f, true) {
                        musicVm.setPitchSemitones(it.roundToInt())
                    }
                    DspSliderRow("🌊 محو تدریجی و Crossfade", "${JalaliDate.toPersianDigits(dsp.crossfadeSec)} ثانیه", dsp.crossfadeSec.toFloat(), 0f..10f, true) {
                        musicVm.setCrossfadeSec(it.roundToInt())
                    }
                    Text("⏱️ گام جلو و عقب بردن (FF / REW):", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 30).forEach { sec ->
                            FilterChip(
                                selected = dsp.skipIntervalSec == sec,
                                onClick = { musicVm.setSkipIntervalSec(sec) },
                                label = { Text("${JalaliDate.toPersianDigits(sec)} ثانیه", fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DspSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = TealNeon, fontWeight = FontWeight.Bold)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled)
    }
}

@Composable
private fun MusicLibraryTab(
    library: List<AudioTrackItem>,
    favorites: Set<String>,
    playlists: Map<String, List<String>>,
    isScanning: Boolean,
    currentTrackUri: String?,
    onRequestScan: () -> Unit,
    onPickDirectFiles: () -> Unit,
    onPlayTrack: (AudioTrackItem, List<AudioTrackItem>) -> Unit,
    onToggleFav: (AudioTrackItem) -> Unit,
    onAddToPlaylist: (AudioTrackItem) -> Unit,
    onCreatePlaylist: () -> Unit,
    onDeletePlaylist: (String) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var category by remember { mutableIntStateOf(0) } // 0=Songs, 1=Folders, 2=Albums, 3=Artists, 4=Playlists, 5=Favs
    var selectedGroup by remember { mutableStateOf<String?>(null) }

    val baseList = remember(library, search) {
        if (search.isBlank()) library
        else library.filter {
            it.title.contains(search, true) || it.artist.contains(search, true) ||
                it.album.contains(search, true) || it.folderName.contains(search, true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                label = { Text("جستجوی آهنگ، هنرمند، آلبوم یا پوشه...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(18.dp)
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onRequestScan, modifier = Modifier.weight(1f), enabled = !isScanning) {
                    Text(if (isScanning) "در حال اسکن..." else "🔄 اسکن موزیک گوشی", fontSize = 12.sp)
                }
                FilledTonalButton(onClick = onPickDirectFiles, modifier = Modifier.weight(1f)) {
                    Text("+ انتخاب فایل مستقیم", fontSize = 12.sp)
                }
            }
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(
                    listOf(
                        0 to "🎵 آهنگ‌ها",
                        1 to "📁 پوشه‌ها",
                        2 to "💿 آلبوم‌ها",
                        3 to "🎤 هنرمندان",
                        4 to "📂 پلی‌لیست‌ها",
                        5 to "❤️ علاقه‌مندی‌ها"
                    )
                ) { (idx, lbl) ->
                    FilterChip(
                        selected = category == idx,
                        onClick = { category = idx; selectedGroup = null },
                        label = { Text(lbl, fontSize = 11.sp) }
                    )
                }
            }
        }

        if (selectedGroup != null) {
            item {
                FilledTonalButton(onClick = { selectedGroup = null }) {
                    Text("← بازگشت از «$selectedGroup»", fontSize = 12.sp)
                }
            }
        }

        when {
            category == 0 || selectedGroup != null -> {
                val tracksToShow = when {
                    selectedGroup == null -> baseList
                    category == 1 -> baseList.filter { it.folderName == selectedGroup }
                    category == 2 -> baseList.filter { it.album == selectedGroup }
                    category == 3 -> baseList.filter { it.artist == selectedGroup }
                    category == 4 -> {
                        val uris = playlists[selectedGroup].orEmpty().toSet()
                        baseList.filter { uris.contains(it.uri.toString()) }
                    }
                    else -> baseList
                }
                if (tracksToShow.isEmpty()) {
                    item {
                        Text("آهنگی در این بخش نیست. روی «اسکن موزیک گوشی» یا «+ انتخاب فایل مستقیم» بزنید.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    items(tracksToShow, key = { it.uri.toString() }) { t ->
                        val active = t.uri.toString() == currentTrackUri
                        Card(
                            onClick = { onPlayTrack(t, tracksToShow) },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = if (active) TealDeep.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (active) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = if (active) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (active) TealNeon else MaterialTheme.colorScheme.onSurface)
                                    Text("${t.artist} • ${formatDurationMs(t.durationMs)} • ${t.formatBadge}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                IconButton(onClick = { onToggleFav(t) }, modifier = Modifier.size(32.dp)) {
                                    Icon(
                                        if (favorites.contains(t.uri.toString())) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        null, Modifier.size(18.dp),
                                        tint = if (favorites.contains(t.uri.toString())) RoseAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onAddToPlaylist(t) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.PlaylistAdd, null, Modifier.size(18.dp), tint = TealNeon)
                                }
                            }
                        }
                    }
                }
            }
            category == 1 -> {
                val folders = baseList.groupBy { it.folderName }.entries.sortedBy { it.key }
                items(folders, key = { it.key }) { (folder, list) ->
                    GroupRowCard("📁 $folder", "${JalaliDate.toPersianDigits(list.size)} آهنگ") { selectedGroup = folder }
                }
            }
            category == 2 -> {
                val albums = baseList.groupBy { it.album }.entries.sortedBy { it.key }
                items(albums, key = { it.key }) { (album, list) ->
                    GroupRowCard("💿 $album", "${JalaliDate.toPersianDigits(list.size)} آهنگ") { selectedGroup = album }
                }
            }
            category == 3 -> {
                val artists = baseList.groupBy { it.artist }.entries.sortedBy { it.key }
                items(artists, key = { it.key }) { (artist, list) ->
                    GroupRowCard("🎤 $artist", "${JalaliDate.toPersianDigits(list.size)} آهنگ") { selectedGroup = artist }
                }
            }
            category == 4 -> {
                item {
                    OutlinedButton(onClick = onCreatePlaylist, modifier = Modifier.fillMaxWidth()) {
                        Text("+ ساخت پلی‌لیست جدید")
                    }
                }
                items(playlists.entries.toList(), key = { it.key }) { (name, uris) ->
                    Card(
                        onClick = { selectedGroup = name },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("📂 $name", fontWeight = FontWeight.Bold)
                                Text("${JalaliDate.toPersianDigits(uris.size)} آهنگ", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                            }
                            IconButton(onClick = { onDeletePlaylist(name) }) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = RoseAlert)
                            }
                        }
                    }
                }
            }
            category == 5 -> {
                val favTracks = baseList.filter { favorites.contains(it.uri.toString()) }
                if (favTracks.isEmpty()) {
                    item { Text("هنوز آهنگی را به علاقه‌مندی‌ها اضافه نکرده‌اید.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    items(favTracks, key = { "fav_${it.uri}" }) { t ->
                        GroupRowCard("❤️ ${t.title}", "${t.artist} • ${formatDurationMs(t.durationMs)}") {
                            onPlayTrack(t, favTracks)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupRowCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronLeft, null, tint = TealNeon)
        }
    }
}

@Composable
private fun LyricsAndQueueTab(
    playback: MusicPlaybackState,
    lyrics: List<LrcLine>,
    queue: List<AudioTrackItem>,
    onImportLrc: () -> Unit,
    onEditLyrics: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit
) {
    val activeLyricIdx = remember(lyrics, playback.positionMs) {
        if (lyrics.isEmpty() || lyrics.first().timeMs < 0L) -1
        else lyrics.indexOfLast { it.timeMs <= playback.positionMs }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📝 متن آهنگ (پشتیبانی از LRC همگام)", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(onClick = onImportLrc, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                Text("+ LRC", fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = onEditLyrics, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                Text("ویرایش", fontSize = 11.sp)
                            }
                        }
                    }
                    if (lyrics.isEmpty()) {
                        Text("برای این آهنگ متنی ثبت نشده. می‌توانید فایل .lrc وارد کنید یا متن را دستی بچسبانید.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            lyrics.forEachIndexed { idx, line ->
                                val isCurrent = idx == activeLyricIdx
                                Text(
                                    line.text,
                                    style = if (isCurrent) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Normal,
                                    color = if (isCurrent) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Text("🎶 صف پخش فعلی (${JalaliDate.toPersianDigits(queue.size)} آهنگ)", style = MaterialTheme.typography.titleMedium) }
        itemsIndexed(queue, key = { i, t -> "q_${i}_${t.uri}" }) { idx, t ->
            val active = t.uri == playback.currentTrack?.uri
            Card(
                onClick = { onPlayQueueIndex(idx) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = if (active) TealDeep.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${JalaliDate.toPersianDigits(idx + 1)}.", fontWeight = FontWeight.Bold, color = TealNeon, modifier = Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(formatDurationMs(t.durationMs), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
