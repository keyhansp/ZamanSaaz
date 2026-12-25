package ir.zamansaz.pro.ui.screens

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ir.zamansaz.pro.music.*
import ir.zamansaz.pro.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}

@Composable
fun MusicScreen(musicVm: MusicViewModel) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    MusicScreenContent(musicVm)
    }
}

@Composable
private fun MusicScreenContent(musicVm: MusicViewModel) {
    val context = LocalContext.current
    val view = LocalView.current

    val library by musicVm.library.collectAsState()
    val sortOrder by musicVm.sortOrder.collectAsState()
    val sortAsc by musicVm.sortAscending.collectAsState()
    val queue by musicVm.queue.collectAsState()
    val playback by musicVm.playback.collectAsState()
    val dsp by musicVm.dsp.collectAsState()
    val customPresets by musicVm.customPresets.collectAsState()
    val favorites by musicVm.favorites.collectAsState()
    val playlists by musicVm.playlists.collectAsState()
    val playCounts by musicVm.playCounts.collectAsState()
    val recentlyPlayed by musicVm.recentlyPlayed.collectAsState()
    val bookmarks by musicVm.bookmarks.collectAsState()
    val lyrics by musicVm.lyrics.collectAsState()
    val bars by musicVm.visualizerBars.collectAsState()
    val isScanning by musicVm.isScanning.collectAsState()

    // Keep Screen On while playing (jetAudio option)
    DisposableEffect(playback.keepScreenOn, playback.isPlaying) {
        view.keepScreenOn = playback.keepScreenOn && playback.isPlaying
        onDispose { view.keepScreenOn = false }
    }

    var subTab by remember { mutableIntStateOf(0) } // 0=Player, 1=EQ/DSP, 2=Library, 3=Lyrics/Queue
    var showSleepDialog by remember { mutableStateOf(false) }
    var showTagInfoDialog by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showSaveCustomPresetDialog by remember { mutableStateOf(false) }
    var tracksToAddToPlaylist by remember { mutableStateOf<List<AudioTrackItem>>(emptyList()) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }

    val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var hasPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, audioPerm) == PackageManager.PERMISSION_GRANTED)
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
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

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                listOf(
                    0 to "🎧 Player",
                    1 to "🎛️ EQ & DSP",
                    2 to "📚 Library (${library.size})",
                    3 to "🎶 Queues & Lyrics"
                )
            ) { (idx, title) ->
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
                bookmarks = bookmarks,
                isFavorite = playback.currentTrack?.uri?.toString()?.let { favorites.contains(it) } == true,
                musicVm = musicVm,
                onOpenSleep = { showSleepDialog = true },
                onOpenBookmark = { showBookmarkDialog = true },
                onOpenTagInfo = { showTagInfoDialog = true },
                onOpenLibrary = { subTab = 2 },
                onPickFiles = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                onAddToPlaylist = { playback.currentTrack?.let { tracksToAddToPlaylist = listOf(it) } }
            )
            1 -> EqualizerDspTab(
                dsp = dsp,
                customPresets = customPresets,
                hasCurrentTrack = playback.currentTrack != null,
                musicVm = musicVm,
                onOpenSaveCustom = { showSaveCustomPresetDialog = true }
            )
            2 -> MusicLibraryTab(
                library = library,
                sortOrder = sortOrder,
                sortAsc = sortAsc,
                hasAudioPerm = hasPerm,
                favorites = favorites,
                playlists = playlists,
                playCounts = playCounts,
                recentlyPlayed = recentlyPlayed,
                isScanning = isScanning,
                currentTrackUri = playback.currentTrack?.uri?.toString(),
                musicVm = musicVm,
                onRequestPermissionOrScan = {
                    if (hasPerm) musicVm.scanLibrary() else permLauncher.launch(audioPerm)
                },
                onPickDirectFiles = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                onPlayTrack = { track, list ->
                    musicVm.playTrackFromLibrary(track, list)
                    subTab = 0
                },
                onAddTracksToPlaylist = { tracksToAddToPlaylist = it },
                onCreatePlaylist = { showNewPlaylistDialog = true }
            )
            3 -> LyricsAndQueueTab(
                playback = playback,
                lyrics = lyrics,
                queue = queue,
                musicVm = musicVm,
                onImportLrc = { pickLrcLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                onEditLyrics = { showLyricsEditor = true }
            )
        }
    }

    // Dual Sleep Timer Dialog (Time up to 24h OR After N Songs)
    if (showSleepDialog) {
        var customMin by remember { mutableStateOf("45") }
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("🌙 Dual Sleep Timer (Time + Song Count)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Mode 1 — Stop by Time (with fade-out):", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(0 to "Off", 15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h").forEach { (m, lbl) ->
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
                            label = { Text("Custom minutes (up to 1440)") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(onClick = {
                            musicVm.setSleepTimerMinutes(customMin.toIntOrNull() ?: 30)
                            showSleepDialog = false
                        }) { Text("Set") }
                    }
                    Text("Mode 2 — Stop after N songs (Musicolet):", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(1, 2, 3, 5, 10).forEach { n ->
                            OutlinedButton(
                                onClick = { musicVm.setSleepAfterSongs(n); showSleepDialog = false },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)
                            ) { Text("$n songs", fontSize = 10.sp, maxLines = 1) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("Close") } }
        )
    }

    // Add Bookmark Dialog
    if (showBookmarkDialog) {
        var bmNote by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBookmarkDialog = false },
            title = { Text("🔖 Add Bookmark at ${formatDurationMs(playback.positionMs)}") },
            text = {
                OutlinedTextField(
                    value = bmNote,
                    onValueChange = { bmNote = it },
                    label = { Text("Note (e.g. Guitar solo / Key moment)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    musicVm.addBookmarkAtCurrentPosition(bmNote)
                    showBookmarkDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showBookmarkDialog = false }) { Text("Cancel") } }
        )
    }

    // In-App Tag Editor + Technical File Info Dialog
    if (showTagInfoDialog) {
        val t = playback.currentTrack
        var editTitle by remember(t) { mutableStateOf(t?.title ?: "") }
        var editArtist by remember(t) { mutableStateOf(t?.artist ?: "") }
        var editAlbum by remember(t) { mutableStateOf(t?.album ?: "") }
        AlertDialog(
            onDismissRequest = { showTagInfoDialog = false },
            title = { Text("🏷️ Tag Editor & Audio Info") },
            text = {
                if (t == null) {
                    Text("No track currently playing.")
                } else {
                    val mb = String.format("%.2f", t.sizeBytes / (1024f * 1024f))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                        OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Track Title") }, singleLine = true)
                        OutlinedTextField(value = editArtist, onValueChange = { editArtist = it }, label = { Text("Artist") }, singleLine = true)
                        OutlinedTextField(value = editAlbum, onValueChange = { editAlbum = it }, label = { Text("Album") }, singleLine = true)
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Format: ${t.formatBadge} (${t.mimeType})", style = MaterialTheme.typography.labelSmall)
                                Text("Bitrate: ${t.bitrateKbps} kbps • Size: $mb MB", style = MaterialTheme.typography.labelSmall)
                                Text("Folder: ${t.folderPath}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (t != null) {
                    Button(onClick = {
                        musicVm.updateTrackTags(t, editTitle, editArtist, editAlbum)
                        showTagInfoDialog = false
                    }) { Text("Save Tags") }
                }
            },
            dismissButton = { TextButton(onClick = { showTagInfoDialog = false }) { Text("Close") } }
        )
    }

    // Save Custom EQ Preset Dialog
    if (showSaveCustomPresetDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveCustomPresetDialog = false },
            title = { Text("💾 Save Custom EQ Preset") },
            text = {
                OutlinedTextField(value = presetName, onValueChange = { presetName = it }, label = { Text("Preset name (e.g. My Sony Headphones)") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    musicVm.saveCustomPreset(presetName)
                    showSaveCustomPresetDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveCustomPresetDialog = false }) { Text("Cancel") } }
        )
    }

    // Lyrics Editor Dialog
    if (showLyricsEditor) {
        var rawLrc by remember { mutableStateOf(lyrics.joinToString("\n") { it.text }) }
        AlertDialog(
            onDismissRequest = { showLyricsEditor = false },
            title = { Text("📝 Edit Lyrics (Synced LRC / Plain)") },
            text = {
                OutlinedTextField(
                    value = rawLrc,
                    onValueChange = { rawLrc = it },
                    label = { Text("Plain lyrics or [00:15.00] synced LRC...") },
                    modifier = Modifier.fillMaxWidth().height(200.dp)
                )
            },
            confirmButton = {
                Button(onClick = { musicVm.saveLyricsForCurrentTrack(rawLrc); showLyricsEditor = false }) { Text("Save Lyrics") }
            },
            dismissButton = { TextButton(onClick = { showLyricsEditor = false }) { Text("Cancel") } }
        )
    }

    // Add Track(s) to Playlist Dialog
    if (tracksToAddToPlaylist.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { tracksToAddToPlaylist = emptyList() },
            title = { Text("📂 Add ${tracksToAddToPlaylist.size} Track(s) to Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (playlists.isEmpty()) {
                        Text("No playlists created yet.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        playlists.keys.forEach { name ->
                            FilledTonalButton(
                                onClick = {
                                    musicVm.addTracksToPlaylist(name, tracksToAddToPlaylist)
                                    tracksToAddToPlaylist = emptyList()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("🎵 $name") }
                        }
                    }
                    OutlinedButton(
                        onClick = { tracksToAddToPlaylist = emptyList(); showNewPlaylistDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("+ New Playlist") }
                }
            },
            confirmButton = { TextButton(onClick = { tracksToAddToPlaylist = emptyList() }) { Text("Close") } }
        )
    }

    if (showNewPlaylistDialog) {
        var plName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("📂 Create New Playlist") },
            text = {
                OutlinedTextField(value = plName, onValueChange = { plName = it }, label = { Text("Playlist name (e.g. Deep Focus)") }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = { musicVm.createPlaylist(plName); showNewPlaylistDialog = false }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NowPlayingTab(
    playback: MusicPlaybackState,
    dsp: MusicDspState,
    bars: List<Float>,
    bookmarks: List<AudioBookmark>,
    isFavorite: Boolean,
    musicVm: MusicViewModel,
    onOpenSleep: () -> Unit,
    onOpenBookmark: () -> Unit,
    onOpenTagInfo: () -> Unit,
    onOpenLibrary: () -> Unit,
    onPickFiles: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val track = playback.currentTrack
    val dur = playback.durationMs.coerceAtLeast(1L)
    val pos = playback.positionMs.coerceIn(0L, dur)
    var dragAccum by remember { mutableFloatStateOf(0f) }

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
                    // Swipeable Album Art (Swipe Left/Right -> Next/Prev Track!)
                    Box(
                        modifier = Modifier
                            .size(210.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .background(Brush.linearGradient(listOf(TealDeep, Color(0xFF1E3A8A), Color(0xFF312E81))))
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        if (dragAccum > 80f) musicVm.prevTrack()
                                        else if (dragAccum < -80f) musicVm.nextTrack()
                                        dragAccum = 0f
                                    },
                                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (playback.currentAlbumArt != null) {
                            Image(
                                bitmap = playback.currentAlbumArt.asImageBitmap(),
                                contentDescription = "Album Art",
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
                                Text(track.formatBadge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp), color = TealNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.5f),
                            modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp)
                        ) {
                            Text("↔ Swipe cover = Next / Previous", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = Color.White.copy(alpha = 0.8f), fontSize = 9.sp)
                        }
                    }

                    // Live 24-Bar Audio Spectrum Visualizer
                    Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                        val count = bars.size.coerceAtLeast(1)
                        val gap = 6f
                        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(4f)
                        bars.forEachIndexed { idx, amp ->
                            val h = (size.height * amp).coerceAtLeast(6f)
                            val c = when { idx < 8 -> TealNeon; idx < 16 -> IndigoAccent; else -> AmberWarm }
                            drawRoundRect(color = c, topLeft = Offset(idx * (barW + gap), size.height - h), size = Size(barW, h), cornerRadius = CornerRadius(6f, 6f))
                        }
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(track?.title ?: "Zurvan Sonic Ultra", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                track?.let { "${it.artist} • ${it.album}" } ?: "Open tracks from Library or + Open File",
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
                                    contentDescription = "Favorite",
                                    tint = if (isFavorite) RoseAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (track == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = onOpenLibrary, modifier = Modifier.weight(1f)) { Text("📚 Library", fontSize = 12.sp) }
                            FilledTonalButton(onClick = onPickFiles, modifier = Modifier.weight(1f)) { Text("+ Open File", fontSize = 12.sp) }
                        }
                    }

                    Column(Modifier.fillMaxWidth()) {
                        Slider(value = pos.toFloat(), onValueChange = { musicVm.seekTo(it.toLong()) }, valueRange = 0f..dur.toFloat(), modifier = Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(formatDurationMs(pos), style = MaterialTheme.typography.labelSmall, color = TealNeon)
                            if (playback.pointAMs != null) {
                                val abTxt = if (playback.pointBMs != null) {
                                    "🔁 A ${formatDurationMs(playback.pointAMs)} ↔ B ${formatDurationMs(playback.pointBMs)}"
                                } else "🔁 A: ${formatDurationMs(playback.pointAMs)}"
                                Text(abTxt, style = MaterialTheme.typography.labelSmall, color = AmberWarm, fontWeight = FontWeight.Bold)
                            }
                            Text(formatDurationMs(dur), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { musicVm.toggleShuffle() }) {
                            Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (playback.shuffleEnabled) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { musicVm.prevTrack() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(30.dp)) }
                        IconButton(onClick = { musicVm.skipBackward() }) { Icon(Icons.Rounded.Replay10, "Rewind", Modifier.size(26.dp)) }
                        FilledIconButton(
                            onClick = { musicVm.togglePlayPause() },
                            modifier = Modifier.size(62.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TealDeep, contentColor = Color.White)
                        ) {
                            Icon(if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", Modifier.size(36.dp))
                        }
                        IconButton(onClick = { musicVm.skipForward() }) { Icon(Icons.Rounded.Forward10, "Forward", Modifier.size(26.dp)) }
                        IconButton(onClick = { musicVm.nextTrack() }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(30.dp)) }
                        IconButton(onClick = { musicVm.cycleRepeatMode() }) {
                            Icon(
                                if (playback.repeatMode == MusicRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                playback.repeatMode.label,
                                tint = if (playback.repeatMode != MusicRepeatMode.OFF) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("🎛️ ${if (dsp.masterEnabled) JetAudioPresets.all32[dsp.presetIndex].name else "DSP Off"}", style = MaterialTheme.typography.labelSmall, color = TealNeon, fontWeight = FontWeight.Bold)
                            Text("Speed ${(dsp.speed * 100).roundToInt()}% • Pitch ${if (dsp.pitchSemitones >= 0) "+" else ""}${dsp.pitchSemitones}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // Pro Feature Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(selected = playback.pointAMs != null, onClick = { musicVm.toggleABRepeat() }, label = { Text("🔁 A↔B", fontSize = 11.sp) }) }
                item {
                    val sleepLabel = when {
                        playback.sleepRemainingSec > 0 -> "🌙 ${playback.sleepRemainingSec / 60}:${(playback.sleepRemainingSec % 60.toString().padStart(2, '0'))}"
                        playback.sleepSongsRemaining > 0 -> "🌙 ${playback.sleepSongsRemaining} songs"
                        else -> "🌙 Sleep Timer"
                    }
                    FilterChip(selected = playback.sleepRemainingSec > 0 || playback.sleepSongsRemaining > 0, onClick = onOpenSleep, label = { Text(sleepLabel, fontSize = 11.sp) })
                }
                item { AssistChip(onClick = onOpenBookmark, label = { Text("🔖 Bookmark", fontSize = 11.sp) }) }
                item { FilterChip(selected = playback.shakeToNext, onClick = { musicVm.setShakeToNext(!playback.shakeToNext) }, label = { Text("📳 Shake=Next", fontSize = 11.sp) }) }
                item { FilterChip(selected = playback.keepScreenOn, onClick = { musicVm.setKeepScreenOn(!playback.keepScreenOn) }, label = { Text("☀️ Keep On", fontSize = 11.sp) }) }
                item { AssistChip(onClick = onAddToPlaylist, label = { Text("📂 Playlist", fontSize = 11.sp) }) }
                item { AssistChip(onClick = onOpenTagInfo, label = { Text("🏷️ Tags & Info", fontSize = 11.sp) }) }
            }
        }

        // Bookmarks List for Current Track (Musicolet / Poweramp)
        if (bookmarks.isNotEmpty()) {
            item {
                Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("🔖 Track Bookmarks", style = MaterialTheme.typography.titleMedium)
                        bookmarks.forEach { bm ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { musicVm.seekTo(bm.positionMs) }.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(formatDurationMs(bm.positionMs), color = TealNeon, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Spacer(Modifier.width(10.dp))
                                Text(bm.note, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                IconButton(onClick = { musicVm.deleteBookmark(bm) }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Rounded.Close, null, Modifier.size(14.dp), tint = RoseAlert)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EqualizerDspTab(
    dsp: MusicDspState,
    customPresets: Map<String, List<Float>>,
    hasCurrentTrack: Boolean,
    musicVm: MusicViewModel,
    onOpenSaveCustom: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("🎛️ 20-Band EQ + Preamp (jetAudio & Poweramp)", style = MaterialTheme.typography.titleMedium)
                            Text("32 Presets • Custom Presets • Per-Song EQ Lock", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = dsp.masterEnabled, onCheckedChange = { musicVm.setMasterDspEnabled(it) })
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(onClick = onOpenSaveCustom, modifier = Modifier.weight(1f)) {
                            Text("💾 Save Custom", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { musicVm.lockCurrentPresetForCurrentSong() },
                            enabled = hasCurrentTrack,
                            modifier = Modifier.weight(1f)
                        ) { Text("🔒 Lock to Song", fontSize = 11.sp) }
                    }

                    if (customPresets.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(customPresets.keys.toList()) { name ->
                                AssistChip(onClick = { musicVm.applyCustomPreset(name) }, label = { Text("⭐ $name", fontSize = 11.sp) })
                            }
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(JetAudioPresets.all32) { idx, preset ->
                            FilterChip(selected = dsp.presetIndex == idx, onClick = { musicVm.applyEqPreset(idx) }, label = { Text(preset.name, fontSize = 11.sp) })
                        }
                    }

                    // Poweramp Preamp + Independent Bass & Treble Tone Controls
                    DspSliderRow("⚡ Preamp", "${if (dsp.preampDb >= 0f) "+" else ""}${dsp.preampDb.roundToInt()} dB", dsp.preampDb, -12f..12f, dsp.masterEnabled) {
                        musicVm.setPreampDb(it)
                    }
                    DspSliderRow("🥁 Bass Tone (Poweramp)", "${if (dsp.toneBassDb >= 0f) "+" else ""}${dsp.toneBassDb.roundToInt()} dB", dsp.toneBassDb, -10f..10f, dsp.masterEnabled) {
                        musicVm.setToneBass(it)
                    }
                    DspSliderRow("✨ Treble Tone (Poweramp)", "${if (dsp.toneTrebleDb >= 0f) "+" else ""}${dsp.toneTrebleDb.roundToInt()} dB", dsp.toneTrebleDb, -10f..10f, dsp.masterEnabled) {
                        musicVm.setToneTreble(it)
                    }

                    // 20-Band Vertical Sliders Row
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        dsp.bandGainsDb.forEachIndexed { idx, gain ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(38.dp)) {
                                Text(
                                    "${if (gain > 0f) "+" else ""}${gain.roundToInt()}",
                                    fontSize = 10.sp,
                                    color = if (gain > 0f) TealNeon else if (gain < 0f) AmberWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                Box(modifier = Modifier.height(136.dp).width(34.dp), contentAlignment = Alignment.Center) {
                                    Slider(
                                        value = gain,
                                        onValueChange = { musicVm.setBandGain(idx, it) },
                                        valueRange = -12f..12f,
                                        enabled = dsp.masterEnabled,
                                        modifier = Modifier
                                            .graphicsLayer { rotationZ = 270f; transformOrigin = TransformOrigin(0.5f, 0.5f) }
                                            .layout { measurable, constraints ->
                                                val placeable = measurable.measure(
                                                    Constraints(constraints.minHeight, constraints.maxHeight, constraints.minWidth, constraints.maxWidth)
                                                )
                                                layout(placeable.height, placeable.width) {
                                                    placeable.place(-placeable.width / 2 + placeable.height / 2, -placeable.height / 2 + placeable.width / 2)
                                                }
                                            }
                                            .width(132.dp)
                                    )
                                }
                                Text(JetAudioPresets.frequencyLabels[idx], fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("🔊 Audio Effects (X-Bass / X-Wide / Crystalizer / AGC / Reverb)", style = MaterialTheme.typography.titleMedium)
                    DspSliderRow("🔥 X-Bass", "${dsp.xBass / 10}%", dsp.xBass.toFloat(), 0f..1000f, dsp.masterEnabled) { musicVm.setXBass(it.toInt()) }
                    DspSliderRow("🌐 X-Wide (3D Stereo)", "${dsp.xWide / 10}%", dsp.xWide.toFloat(), 0f..1000f, dsp.masterEnabled) { musicVm.setXWide(it.toInt()) }
                    DspSliderRow("💎 Crystalizer (Hi-Res)", "${dsp.crystalizer}%", dsp.crystalizer.toFloat(), 0f..100f, dsp.masterEnabled) { musicVm.setCrystalizer(it.toInt()) }
                    DspSliderRow("📢 Loudness Boost", "+${dsp.loudnessMb / 100} dB", dsp.loudnessMb.toFloat(), 0f..1200f, dsp.masterEnabled) { musicVm.setLoudnessBoost(it.toInt()) }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("🎚️ AGC + Limiter (Auto Gain)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Prevents volume jumps and clipping across tracks", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = dsp.agcEnabled, onCheckedChange = { musicVm.setAgcEnabled(it) }, enabled = dsp.masterEnabled)
                    }

                    Text("🏛️ Reverb (7 Rooms):", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ReverbRoom.entries) { room ->
                            FilterChip(selected = dsp.reverb == room, onClick = { musicVm.setReverb(room) }, label = { Text(room.label, fontSize = 11.sp) })
                        }
                    }

                    val balLabel = when {
                        dsp.stereoBalance < -0.08f -> "L ${(-dsp.stereoBalance * 100).roundToInt()}%"
                        dsp.stereoBalance > 0.08f -> "R ${(dsp.stereoBalance * 100).roundToInt()}%"
                        else -> "Center"
                    }
                    DspSliderRow("⚖️ L / R Balance", balLabel, dsp.stereoBalance, -1f..1f, dsp.masterEnabled) {
                        musicVm.setStereoBalance(if (kotlin.math.abs(it) < 0.06f) 0f else it)
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("⚡ Speed, Pitch Shifter & Crossfade", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { musicVm.setPlaybackSpeed(1.0f); musicVm.setPitchSemitones(0) }) { Text("Reset", fontSize = 11.sp) }
                    }
                    DspSliderRow("⏩ Playback Speed (50%–200%)", "${(dsp.speed * 100).roundToInt()}%", dsp.speed, 0.5f..2.0f, true) { musicVm.setPlaybackSpeed((it * 20).roundToInt() / 20f) }
                    DspSliderRow("🎼 Pitch Shifter", "${if (dsp.pitchSemitones >= 0) "+" else ""}${dsp.pitchSemitones} st", dsp.pitchSemitones.toFloat(), -12f..12f, true) { musicVm.setPitchSemitones(it.roundToInt()) }
                    DspSliderRow("🌊 Crossfade", "${dsp.crossfadeSec}s", dsp.crossfadeSec.toFloat(), 0f..10f, true) { musicVm.setCrossfadeSec(it.roundToInt()) }
                    Text("⏱️ Skip Interval (FF / REW):", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 15, 30).forEach { sec ->
                            FilterChip(selected = dsp.skipIntervalSec == sec, onClick = { musicVm.setSkipIntervalSec(sec) }, label = { Text("${sec}s", fontSize = 11.sp) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DspSliderRow(title: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, onChange: (Float) -> Unit) {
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
    sortOrder: MusicSortOrder,
    sortAsc: Boolean,
    hasAudioPerm: Boolean,
    favorites: Set<String>,
    playlists: Map<String, List<String>>,
    playCounts: Map<String, Int>,
    recentlyPlayed: List<String>,
    isScanning: Boolean,
    currentTrackUri: String?,
    musicVm: MusicViewModel,
    onRequestPermissionOrScan: () -> Unit,
    onPickDirectFiles: () -> Unit,
    onPlayTrack: (AudioTrackItem, List<AudioTrackItem>) -> Unit,
    onAddTracksToPlaylist: (List<AudioTrackItem>) -> Unit,
    onCreatePlaylist: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var category by remember { mutableIntStateOf(0) } // 0=Songs, 1=Folders, 2=Albums, 3=Artists, 4=Playlists, 5=MostPlayed, 6=Recent, 7=Favs
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }

    val baseList = remember(library, search, sortOrder, sortAsc, playCounts) {
        val filtered = if (search.isBlank()) library
        else library.filter {
            it.title.contains(search, true) || it.artist.contains(search, true) ||
                it.album.contains(search, true) || it.folderName.contains(search, true)
        }
        musicVm.sortedTracks(filtered)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        if (!hasAudioPerm) {
            item {
                Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Grant audio permission once to auto-load and sync your music library.", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onRequestPermissionOrScan) { Text("Grant", fontSize = 12.sp) }
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                label = { Text("Search songs, artists, albums, folders...") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(18.dp)
            )
        }

        // Action Bar: Direct Pick + Multi-Select + Refresh
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = onPickDirectFiles, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                    Text("+ Open File", fontSize = 11.sp)
                }
                FilterChip(
                    selected = multiSelectMode,
                    onClick = { multiSelectMode = !multiSelectMode; if (!multiSelectMode) selectedUris = emptySet() },
                    label = { Text("☑️ Select", fontSize = 11.sp) }
                )
                IconButton(onClick = onRequestPermissionOrScan, enabled = !isScanning) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Library", tint = TealNeon)
                }
            }
        }

        // Batch Action Bar when Multi-Select is active
        if (multiSelectMode && selectedUris.isNotEmpty()) {
            item {
                val chosen = library.filter { selectedUris.contains(it.uri.toString()) }
                Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = TealDeep.copy(alpha = 0.25f))) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${chosen.size} selected", fontWeight = FontWeight.Bold, color = TealNeon, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        FilledTonalButton(onClick = { musicVm.addToQueueEnd(chosen); multiSelectMode = false; selectedUris = emptySet() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("+ Queue", fontSize = 11.sp)
                        }
                        Button(onClick = { onAddTracksToPlaylist(chosen); multiSelectMode = false; selectedUris = emptySet() }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("+ Playlist", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Full 8-Mode Sort Selector + Asc/Desc Toggle
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                item {
                    FilledTonalButton(
                        onClick = { musicVm.toggleSortDirection() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(if (sortAsc) "↑ Asc" else "↓ Desc", fontSize = 11.sp, color = TealNeon, fontWeight = FontWeight.Bold)
                    }
                }
                items(MusicSortOrder.entries) { order ->
                    FilterChip(
                        selected = sortOrder == order,
                        onClick = { musicVm.setSortOrder(order) },
                        label = { Text(order.label, fontSize = 11.sp) }
                    )
                }
            }
        }

        // 8 Library & Smart Categories
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(
                    listOf(
                        0 to "🎵 Songs",
                        1 to "📁 Folders",
                        2 to "💿 Albums",
                        3 to "🎤 Artists",
                        4 to "📂 Playlists",
                        5 to "🔥 Most Played",
                        6 to "🕒 Recent",
                        7 to "❤️ Favorites"
                    )
                ) { (idx, lbl) ->
                    FilterChip(selected = category == idx, onClick = { category = idx; selectedGroup = null }, label = { Text(lbl, fontSize = 11.sp) })
                }
            }
        }

        if (selectedGroup != null) {
            item {
                FilledTonalButton(onClick = { selectedGroup = null }) { Text("← Back from $selectedGroup", fontSize = 12.sp) }
            }
        }

        when {
            category == 0 || category == 5 || category == 6 || category == 7 || selectedGroup != null -> {
                val tracksToShow = when {
                    selectedGroup != null && category == 1 -> baseList.filter { it.folderName == selectedGroup }
                    selectedGroup != null && category == 2 -> baseList.filter { it.album == selectedGroup }
                    selectedGroup != null && category == 3 -> baseList.filter { it.artist == selectedGroup }
                    selectedGroup != null && category == 4 -> {
                        val uris = playlists[selectedGroup].orEmpty().toSet()
                        baseList.filter { uris.contains(it.uri.toString()) }
                    }
                    category == 5 -> library.filter { (playCounts[it.uri.toString()] ?: 0) > 0 }.sortedByDescending { playCounts[it.uri.toString()] ?: 0 }
                    category == 6 -> recentlyPlayed.mapNotNull { u -> library.find { it.uri.toString() == u } }
                    category == 7 -> baseList.filter { favorites.contains(it.uri.toString()) }
                    else -> baseList
                }
                if (tracksToShow.isEmpty()) {
                    item { Text("No tracks in this section.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else {
                    items(tracksToShow, key = { "${category}_${it.uri}" }) { t ->
                        val active = t.uri.toString() == currentTrackUri
                        val isChecked = selectedUris.contains(t.uri.toString())
                        Card(
                            onClick = {
                                if (multiSelectMode) {
                                    val k = t.uri.toString()
                                    selectedUris = if (selectedUris.contains(k)) selectedUris - k else selectedUris + k
                                } else {
                                    onPlayTrack(t, tracksToShow)
                                }
                            },
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = if (active) TealDeep.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (multiSelectMode) {
                                    Checkbox(checked = isChecked, onCheckedChange = {
                                        val k = t.uri.toString()
                                        selectedUris = if (selectedUris.contains(k)) selectedUris - k else selectedUris + k
                                    })
                                } else {
                                    TrackCoverThumbnail(uri = t.uri, isActive = active)
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (active) TealNeon else MaterialTheme.colorScheme.onSurface)
                                    val plays = playCounts[t.uri.toString()] ?: 0
                                    val playTag = if (plays > 0) " • $plays plays" else ""
                                    Text("${t.artist} • ${formatDurationMs(t.durationMs)}$playTag", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                IconButton(onClick = { musicVm.playNextInQueue(t) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.QueuePlayNext, "Play Next", Modifier.size(18.dp), tint = AmberWarm)
                                }
                                IconButton(onClick = { musicVm.toggleFavorite(t) }, modifier = Modifier.size(30.dp)) {
                                    Icon(
                                        if (favorites.contains(t.uri.toString())) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        null, Modifier.size(17.dp),
                                        tint = if (favorites.contains(t.uri.toString())) RoseAlert else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onAddTracksToPlaylist(listOf(t)) }, modifier = Modifier.size(30.dp)) {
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
                    GroupRowCard("📁 $folder", "${list.size} tracks") { selectedGroup = folder }
                }
            }
            category == 2 -> {
                val albums = baseList.groupBy { it.album }.entries.sortedBy { it.key }
                items(albums, key = { it.key }) { (album, list) ->
                    GroupRowCard("💿 $album", "${list.size} tracks") { selectedGroup = album }
                }
            }
            category == 3 -> {
                val artists = baseList.groupBy { it.artist }.entries.sortedBy { it.key }
                items(artists, key = { it.key }) { (artist, list) ->
                    GroupRowCard("🎤 $artist", "${list.size} tracks") { selectedGroup = artist }
                }
            }
            category == 4 -> {
                item { OutlinedButton(onClick = onCreatePlaylist, modifier = Modifier.fillMaxWidth()) { Text("+ New Playlist") } }
                items(playlists.entries.toList(), key = { it.key }) { (name, uris) ->
                    Card(onClick = { selectedGroup = name }, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("📂 $name", fontWeight = FontWeight.Bold)
                                Text("${uris.size} tracks", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                            }
                            IconButton(onClick = { musicVm.deletePlaylist(name) }) { Icon(Icons.Rounded.DeleteOutline, null, tint = RoseAlert) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupRowCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(onClick = onClick, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = TealNeon)
        }
    }
}

@Composable
private fun LyricsAndQueueTab(
    playback: MusicPlaybackState,
    lyrics: List<LrcLine>,
    queue: List<AudioTrackItem>,
    musicVm: MusicViewModel,
    onImportLrc: () -> Unit,
    onEditLyrics: () -> Unit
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
        // 3 Independent Musicolet-Style Multi-Queues
        item {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🎶 Multiple Independent Queues (Musicolet)", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(0 to "Queue 1 (Main)", 1 to "Queue 2 (Focus)", 2 to "Queue 3 (Workout)").forEach { (slot, label) ->
                            FilterChip(
                                selected = playback.activeQueueSlot == slot,
                                onClick = { musicVm.switchQueueSlot(slot) },
                                label = { Text(label, fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📝 Synced Lyrics (LRC)", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalButton(onClick = onImportLrc, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) { Text("+ LRC", fontSize = 11.sp) }
                            OutlinedButton(onClick = onEditLyrics, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) { Text("Edit", fontSize = 11.sp) }
                        }
                    }
                    if (lyrics.isEmpty()) {
                        Text("No lyrics saved for this track yet. Tap Edit to paste LRC or plain lyrics.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        item { Text("📋 Active Queue (${queue.size} tracks — Reorderable)", style = MaterialTheme.typography.titleMedium) }
        itemsIndexed(queue, key = { i, t -> "q_${i}_${t.uri}" }) { idx, t ->
            val active = t.uri == playback.currentTrack?.uri
            Card(
                onClick = { musicVm.playQueue(queue, idx) },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = if (active) TealDeep.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${idx + 1}.", fontWeight = FontWeight.Bold, color = TealNeon, modifier = Modifier.width(24.dp))
                    TrackCoverThumbnail(uri = t.uri, isActive = active, sizeDp = 40)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    IconButton(onClick = { musicVm.moveQueueItem(idx, idx - 1) }, enabled = idx > 0, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "Move Up", Modifier.size(18.dp))
                    }
                    IconButton(onClick = { musicVm.moveQueueItem(idx, idx + 1) }, enabled = idx < queue.lastIndex, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Move Down", Modifier.size(18.dp))
                    }
                    IconButton(onClick = { musicVm.removeQueueItem(idx) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, "Remove", Modifier.size(16.dp), tint = RoseAlert)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackCoverThumbnail(uri: Uri, isActive: Boolean, sizeDp: Int = 48) {
    val context = LocalContext.current
    var cover by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        cover = withContext(Dispatchers.IO) { MusicLibraryScanner.loadTrackThumbnail(context, uri) }
    }
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) TealDeep.copy(alpha = 0.45f) else Color(0xFF131B24)),
        contentAlignment = Alignment.Center
    ) {
        if (cover != null) {
            Image(
                bitmap = cover!!.asImageBitmap(),
                contentDescription = "Album Cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isActive) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = TealNeon, modifier = Modifier.size(22.dp))
                }
            }
        } else {
            Icon(
                if (isActive) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                null,
                tint = if (isActive) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
