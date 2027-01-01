package ir.zamansaz.pro.ui.screens

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.app.Activity
import android.content.Intent
import android.provider.MediaStore
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}

@Composable
fun MusicScreen(
    musicVm: MusicViewModel,
    onOpenFullScreenPlayer: () -> Unit = {}
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        MusicScreenContent(musicVm, onOpenFullScreenPlayer)
    }
}

@Composable
private fun MusicScreenContent(
    musicVm: MusicViewModel,
    onOpenFullScreenPlayer: () -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current

    val library by musicVm.library.collectAsState()
    val sortOrder by musicVm.sortOrder.collectAsState()
    val sortAsc by musicVm.sortAscending.collectAsState()
    val queue by musicVm.queue.collectAsState()
    val currentTrackUri by remember(musicVm) {
        musicVm.playback.map { it.currentTrack?.uri?.toString() }.distinctUntilChanged()
    }.collectAsState(initial = null)
    val keepScreenOnActive by remember(musicVm) {
        musicVm.playback.map { it.keepScreenOn && it.isPlaying }.distinctUntilChanged()
    }.collectAsState(initial = false)
    val dsp by musicVm.dsp.collectAsState()
    val customPresets by musicVm.customPresets.collectAsState()
    val favorites by musicVm.favorites.collectAsState()
    val playlists by musicVm.playlists.collectAsState()
    val playCounts by musicVm.playCounts.collectAsState()
    val recentlyPlayed by musicVm.recentlyPlayed.collectAsState()
    val bookmarks by musicVm.bookmarks.collectAsState()
    val lyrics by musicVm.lyrics.collectAsState()
    val isScanning by musicVm.isScanning.collectAsState()
    val blacklistedFolders by musicVm.blacklistedFolders.collectAsState()
    val minDurationSec by musicVm.minDurationSec.collectAsState()
    val activeOutputRoute by musicVm.activeOutputRoute.collectAsState()
    val autoEqByRoute by musicVm.autoEqByRoute.collectAsState()
    val autoPlayOnConnect by musicVm.autoPlayOnConnect.collectAsState()
    val activeReplayGainDb by musicVm.activeReplayGainDb.collectAsState()
    val visibleLibrary = remember(library, blacklistedFolders, minDurationSec) {
        musicVm.filteredLibrary(library)
    }

    var showCarMode by remember { mutableStateOf(false) }
    var pendingDeleteTrack by remember { mutableStateOf<AudioTrackItem?>(null) }
    var pendingTagWrite by remember { mutableStateOf<Pair<AudioTrackItem, Triple<String, String, String>>?>(null) }

    // Keep Screen On while playing (jetAudio option) or in Car / Driving Mode
    DisposableEffect(keepScreenOnActive, showCarMode) {
        view.keepScreenOn = showCarMode || keepScreenOnActive
        onDispose { view.keepScreenOn = false }
    }

    var subTab by remember { mutableIntStateOf(2) }
    val requestedSubTab by musicVm.requestedSubTab.collectAsState()
    LaunchedEffect(requestedSubTab) {
        requestedSubTab?.let { target ->
            subTab = target
            musicVm.clearRequestedSubTab()
        }
    }

    // Hardware Back button in Music section: exit Car Mode or jump straight back to Library (Songs)
    BackHandler(enabled = showCarMode || subTab != 2) {
        if (showCarMode) {
            showCarMode = false
        } else if (subTab != 2) {
            subTab = 2
        }
    } // 0=Player, 1=EQ/DSP, 2=Library, 3=Lyrics/Queue
    var showSleepDialog by remember { mutableStateOf(false) }
    var showTagInfoDialog by remember { mutableStateOf(false) }
    var showBookmarkDialog by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showSaveCustomPresetDialog by remember { mutableStateOf(false) }
    var tracksToAddToPlaylist by remember { mutableStateOf<List<AudioTrackItem>>(emptyList()) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var showLibraryFilterDialog by remember { mutableStateOf(false) }
    var m3uExportPlaylistName by remember { mutableStateOf<String?>(null) }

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
            onOpenFullScreenPlayer()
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

    val writeTagLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val pending = pendingTagWrite
        if (res.resultCode == Activity.RESULT_OK && pending != null) {
            val (trk, vals) = pending
            musicVm.updateTrackTags(trk, vals.first, vals.second, vals.third)
        }
        pendingTagWrite = null
    }

    fun saveTagsWithRealFileWrite(track: AudioTrackItem, t: String, a: String, al: String) {
        musicVm.updateTrackTags(track, t, a, al) { status ->
            if (status == TagWriteStatus.NEEDS_WRITE_PERMISSION && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    pendingTagWrite = track to Triple(t, a, al)
                    val pi = MediaStore.createWriteRequest(context.contentResolver, listOf(track.uri))
                    writeTagLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                } catch (_: Exception) {
                    pendingTagWrite = null
                }
            }
        }
    }

    val deleteAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        val target = pendingDeleteTrack
        if (res.resultCode == Activity.RESULT_OK && target != null) {
            musicVm.removeDeletedTrack(target)
        }
        pendingDeleteTrack = null
    }

    fun requestSafeDelete(track: AudioTrackItem) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pendingDeleteTrack = track
                val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(track.uri))
                deleteAudioLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } else {
                val rows = context.contentResolver.delete(track.uri, null, null)
                if (rows > 0) musicVm.removeDeletedTrack(track)
            }
        } catch (_: Exception) {
            pendingDeleteTrack = null
        }
    }

    fun shareAudioTrack(track: AudioTrackItem) {
        try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = track.mimeType.ifBlank { "audio/*" }
                putExtra(Intent.EXTRA_STREAM, track.uri)
                putExtra(Intent.EXTRA_SUBJECT, "${track.artist} - ${track.title}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share Audio"))
        } catch (_: Exception) {
        }
    }

    val exportM3uLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        val plName = m3uExportPlaylistName
        if (uri != null && plName != null) {
            try {
                val content = musicVm.exportPlaylistToM3u(plName)
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            } catch (_: Exception) {}
        }
        m3uExportPlaylistName = null
    }

    val importM3uLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!raw.isNullOrBlank()) {
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Imported M3U"
                    musicVm.importM3uPlaylist(name, raw)
                }
            } catch (_: Exception) {}
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(
                listOf(
                    0 to "🎧 Player",
                    4 to "🔀 Random",
                    1 to "🎛️ EQ",
                    2 to "📚 Library (${visibleLibrary.size})",
                    3 to "🎶 Queue"
                )
            ) { (idx, title) ->
                FilterChip(
                    selected = subTab == idx,
                    onClick = {
                        if (idx == 0) onOpenFullScreenPlayer()
                        else subTab = idx
                    },
                    modifier = Modifier.height(30.dp),
                    label = { Text(title, fontSize = 11.sp, maxLines = 1, fontWeight = if (subTab == idx) FontWeight.Bold else FontWeight.Normal) }
                )
            }
        }

        when (subTab) {
            0 -> {
                val playback by musicVm.playback.collectAsState()
                val bars by musicVm.visualizerBars.collectAsState()
                NowPlayingTab(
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
                    onAddToPlaylist = { playback.currentTrack?.let { tracksToAddToPlaylist = listOf(it) } },
                    queue = queue,
                    activeReplayGainDb = activeReplayGainDb,
                    onOpenEq = { subTab = 1 },
                    onOpenQueue = { subTab = 3 },
                    onOpenCarMode = { showCarMode = true }
                )
            }
            1 -> EqualizerDspTab(
                dsp = dsp,
                customPresets = customPresets,
                hasCurrentTrack = currentTrackUri != null,
                activeOutputRoute = activeOutputRoute,
                autoEqByRoute = autoEqByRoute,
                autoPlayOnConnect = autoPlayOnConnect,
                activeReplayGainDb = activeReplayGainDb,
                musicVm = musicVm,
                onOpenSaveCustom = { showSaveCustomPresetDialog = true }
            )
            2 -> MusicLibraryTab(
                library = visibleLibrary,
                sortOrder = sortOrder,
                sortAsc = sortAsc,
                hasAudioPerm = hasPerm,
                favorites = favorites,
                playlists = playlists,
                playCounts = playCounts,
                recentlyPlayed = recentlyPlayed,
                isScanning = isScanning,
                currentTrackUri = currentTrackUri,
                musicVm = musicVm,
                onRequestPermissionOrScan = {
                    if (hasPerm) musicVm.scanLibrary() else permLauncher.launch(audioPerm)
                },
                onPickDirectFiles = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                onPlayTrack = { track, list ->
                    musicVm.playTrackFromLibrary(track, list)
                    onOpenFullScreenPlayer()
                },
                onAddTracksToPlaylist = { tracksToAddToPlaylist = it },
                onCreatePlaylist = { showNewPlaylistDialog = true },
                onOpenFilterDialog = { showLibraryFilterDialog = true },
                onExportM3u = { plName -> m3uExportPlaylistName = plName; exportM3uLauncher.launch("${plName}.m3u") },
                onImportM3u = { importM3uLauncher.launch(arrayOf("*/*")) }
            )
            3 -> {
                val playback by musicVm.playback.collectAsState()
                LyricsAndQueueTab(
                    playback = playback,
                    lyrics = lyrics,
                    queue = queue,
                    musicVm = musicVm,
                    onImportLrc = { pickLrcLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                    onEditLyrics = { showLyricsEditor = true }
                )
            }
            4 -> {
                val playback by musicVm.playback.collectAsState()
                RandomPlayTab(
                    library = visibleLibrary,
                    favorites = favorites,
                    playCounts = playCounts,
                    queue = queue,
                    playback = playback,
                    musicVm = musicVm,
                    onJumpToPlayer = { onOpenFullScreenPlayer() }
                )
            }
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
        val playback by musicVm.playback.collectAsState()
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
        val playback by musicVm.playback.collectAsState()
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
                                Text("Bitrate: ${t.bitrateKbps} kbps • Sample Rate: ${if (t.sampleRateHz > 0) "${t.sampleRateHz} Hz" else "Auto"} • Size: $mb MB", style = MaterialTheme.typography.labelSmall)
                                activeReplayGainDb?.let { rg ->
                                    Text("ReplayGain Tag: ${String.format("%+.2f dB", rg)}", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                                }
                                Text("Folder: ${t.folderPath}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { shareAudioTrack(t) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("📤 Share", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    showTagInfoDialog = false
                                    requestSafeDelete(t)
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseAlert)
                            ) {
                                Text("🗑 Delete", fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (t != null) {
                    Button(onClick = {
                        saveTagsWithRealFileWrite(t, editTitle, editArtist, editAlbum)
                        showTagInfoDialog = false
                    }) { Text("Save Tags") }
                }
            },
            dismissButton = { TextButton(onClick = { showTagInfoDialog = false }) { Text("Close") } }
        )
    }

    // Car / Driving Mode Full-Screen OLED Safe UI
    if (showCarMode) {
        val playback by musicVm.playback.collectAsState()
        ZurvanCarModeDialog(
            playback = playback,
            favorites = favorites,
            musicVm = musicVm,
            onDismiss = { showCarMode = false }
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

    if (showLibraryFilterDialog) {
        val allFolders = remember(library) { musicVm.allLibraryFolders() }
        AlertDialog(
            onDismissRequest = { showLibraryFilterDialog = false },
            title = { Text("🛡️ Library Filter & Folder Blacklist") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Hide short clips (voice notes / ringtones):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "60s").forEach { (sec, lbl) ->
                            FilterChip(
                                selected = minDurationSec == sec,
                                onClick = { musicVm.setMinDurationSec(sec) },
                                label = { Text(lbl, fontSize = 11.sp) }
                            )
                        }
                    }
                    HorizontalDivider()
                    Text("Mute / Blacklist folders (checked = hidden):", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    if (allFolders.isEmpty()) {
                        Text("No folders scanned yet.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        allFolders.forEach { folder ->
                            val isBlocked = blacklistedFolders.contains(folder)
                            Row(
                                Modifier.fillMaxWidth().clickable { musicVm.toggleFolderBlacklist(folder) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = isBlocked, onCheckedChange = { musicVm.toggleFolderBlacklist(folder) })
                                Text("📁 $folder", fontSize = 12.sp, color = if (isBlocked) RoseAlert else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLibraryFilterDialog = false }) { Text("Done") } }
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
private fun ZurvanCarModeDialog(
    playback: MusicPlaybackState,
    favorites: Set<String>,
    musicVm: MusicViewModel,
    onDismiss: () -> Unit
) {
    val carTrack = playback.currentTrack
    val isCarFav = carTrack?.uri?.toString()?.let { favorites.contains(it) } == true
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("🚗 DRIVING MODE", color = TealNeon, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        FilledTonalButton(onClick = onDismiss) {
                            Text("✕ Exit", fontWeight = FontWeight.Bold)
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(210.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(Color(0xFF14181F)),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = playback.currentAlbumArt
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Album Art",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(Icons.Rounded.Album, null, tint = TealNeon, modifier = Modifier.size(84.dp))
                            }
                        }
                        Text(
                            text = carTrack?.title ?: "No Track Playing",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = carTrack?.artist ?: "Zurvan Sonic Ultra",
                            color = Color(0xFFB0BEC5),
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { musicVm.prevTrack() },
                            modifier = Modifier.size(74.dp)
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(42.dp))
                        }
                        FilledIconButton(
                            onClick = { musicVm.togglePlayPause() },
                            modifier = Modifier.size(96.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = TealDeep, contentColor = Color.White)
                        ) {
                            Icon(
                                if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "Play/Pause",
                                Modifier.size(54.dp)
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { musicVm.nextTrack() },
                            modifier = Modifier.size(74.dp)
                        ) {
                            Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(42.dp))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        FilledTonalButton(
                            onClick = { carTrack?.let { musicVm.toggleFavorite(it) } },
                            modifier = Modifier.height(54.dp).weight(1f)
                        ) {
                            Text(if (isCarFav) "❤️ Favorited" else "🤍 Favorite", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        FilledTonalButton(
                            onClick = { musicVm.toggleShuffle() },
                            modifier = Modifier.height(54.dp).weight(1f)
                        ) {
                            Text(if (playback.shuffleEnabled) "🔀 Shuffle ON" else "🔀 Shuffle OFF", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZurvanFullScreenMusicPlayer(
    musicVm: MusicViewModel,
    onCloseToLibrary: () -> Unit,
    onJumpToMusicSubTab: (Int) -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val playback by musicVm.playback.collectAsState()
        val dsp by musicVm.dsp.collectAsState()
        val queue by musicVm.queue.collectAsState()
        val favorites by musicVm.favorites.collectAsState()
        val playlists by musicVm.playlists.collectAsState()
        val bookmarks by musicVm.bookmarks.collectAsState()
        val activeReplayGainDb by musicVm.activeReplayGainDb.collectAsState()

        val track = playback.currentTrack
        val isFavorite = track?.uri?.toString()?.let { favorites.contains(it) } == true
        val dur = playback.durationMs.coerceAtLeast(1L)
        val pos = playback.positionMs.coerceIn(0L, dur)
        val remaining = (dur - pos).coerceAtLeast(0L)

        var showTopTools by remember { mutableStateOf(true) }
        var showBottomTools by remember { mutableStateOf(false) }
        var showSleepDialog by remember { mutableStateOf(false) }
        var showBookmarkDialog by remember { mutableStateOf(false) }
        var showInfoDialog by remember { mutableStateOf(false) }
        var showPlaylistDialog by remember { mutableStateOf(false) }
        var showCarMode by remember { mutableStateOf(false) }
        var dragAccum by remember { mutableFloatStateOf(0f) }
        val context = LocalContext.current
        val view = LocalView.current
        var pendingTagWrite by remember { mutableStateOf<Pair<AudioTrackItem, Triple<String, String, String>>?>(null) }
        var pendingDeleteTrack by remember { mutableStateOf<AudioTrackItem?>(null) }

        val pickDirectAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) musicVm.importDirectAudioUris(uris)
        }
        val writeTagLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            val pending = pendingTagWrite
            if (res.resultCode == Activity.RESULT_OK && pending != null) {
                val (trk, vals) = pending
                musicVm.updateTrackTags(trk, vals.first, vals.second, vals.third)
            }
            pendingTagWrite = null
        }
        val deleteAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            val target = pendingDeleteTrack
            if (res.resultCode == Activity.RESULT_OK && target != null) {
                musicVm.removeDeletedTrack(target)
            }
            pendingDeleteTrack = null
        }

        fun saveTagsInPlayer(t: AudioTrackItem, title: String, artist: String, album: String) {
            musicVm.updateTrackTags(t, title, artist, album) { status ->
                if (status == TagWriteStatus.NEEDS_WRITE_PERMISSION && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        pendingTagWrite = t to Triple(title, artist, album)
                        val pi = MediaStore.createWriteRequest(context.contentResolver, listOf(t.uri))
                        writeTagLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    } catch (_: Exception) {
                        pendingTagWrite = null
                    }
                }
            }
        }

        fun shareTrackInPlayer(t: AudioTrackItem) {
            try {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = t.mimeType.ifBlank { "audio/*" }
                    putExtra(Intent.EXTRA_STREAM, t.uri)
                    putExtra(Intent.EXTRA_SUBJECT, "${t.artist} - ${t.title}")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Share Audio"))
            } catch (_: Exception) {}
        }

        fun deleteTrackInPlayer(t: AudioTrackItem) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pendingDeleteTrack = t
                    val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(t.uri))
                    deleteAudioLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                } else {
                    val rows = context.contentResolver.delete(t.uri, null, null)
                    if (rows > 0) musicVm.removeDeletedTrack(t)
                }
            } catch (_: Exception) {
                pendingDeleteTrack = null
            }
        }

        DisposableEffect(playback.keepScreenOn, playback.isPlaying, showCarMode) {
            view.keepScreenOn = showCarMode || (playback.keepScreenOn && playback.isPlaying)
            onDispose { view.keepScreenOn = false }
        }

        val accentColor = remember(playback.currentAlbumArt) {
            playback.currentAlbumArt?.let { extractDominantColor(it) } ?: TealDeep
        }
        val currentQueueIndex = remember(queue, track) {
            if (track == null || queue.isEmpty()) 0
            else (queue.indexOfFirst { it.uri == track.uri } + 1).coerceAtLeast(1)
        }

        BackHandler(enabled = true) {
            if (showCarMode) showCarMode = false else onCloseToLibrary()
        }

        // True Edge-to-Edge Fullscreen Zurvan Canvas (Hides TopAppBar, Tabs & Bottom NavigationBar)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF05080E))
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.42f),
                            TealDeep.copy(alpha = 0.16f),
                            Color(0xFF05080E)
                        ),
                        radius = 1100f
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // ─── 1. Zurvan Minimal Fullscreen Header (Tap toggles Top Tools Capsule) ───
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { showTopTools = !showTopTools },
                                onDoubleTap = { musicVm.togglePlayPause() }
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        onClick = onCloseToLibrary,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Back to Library", tint = TealNeon, modifier = Modifier.size(26.dp))
                        }
                    }

                    Surface(
                        onClick = { showTopTools = !showTopTools },
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(0.8.dp, TealNeon.copy(alpha = 0.28f))
                    ) {
                        val counter = if (queue.isNotEmpty()) "  •  $currentQueueIndex / ${queue.size}" else ""
                        Text(
                            text = "ZURVAN$counter",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = TealNeon,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }

                    Surface(
                        onClick = { onJumpToMusicSubTab(3) },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.08f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.QueueMusic, "Queue & Lyrics", tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(21.dp))
                        }
                    }
                }

                // ─── 2. Tap-to-Toggle Zurvan Frosted Top Tools Capsule (Zero Overlap!) ───
                AnimatedVisibility(
                    visible = showTopTools,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White.copy(alpha = 0.07f),
                        border = BorderStroke(0.6.dp, TealNeon.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { showPlaylistDialog = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.PlaylistAdd, "Playlist", tint = Color.White.copy(alpha = 0.88f), modifier = Modifier.size(21.dp))
                            }
                            IconButton(onClick = { onJumpToMusicSubTab(1) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Equalizer, "EQ & DSP", tint = if (dsp.masterEnabled) TealNeon else Color.White.copy(alpha = 0.88f), modifier = Modifier.size(21.dp))
                            }
                            IconButton(onClick = { showSleepDialog = true }, modifier = Modifier.size(36.dp)) {
                                val sleepActive = playback.sleepRemainingSec > 0 || playback.sleepSongsRemaining > 0
                                Icon(Icons.Rounded.Timer, "Sleep Timer", tint = if (sleepActive) AmberWarm else Color.White.copy(alpha = 0.88f), modifier = Modifier.size(21.dp))
                            }
                            IconButton(onClick = { showBookmarkDialog = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.BookmarkAdd, "Bookmark", tint = if (bookmarks.isNotEmpty()) TealNeon else Color.White.copy(alpha = 0.88f), modifier = Modifier.size(21.dp))
                            }
                            IconButton(onClick = { showCarMode = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.DirectionsCar, "Driving Mode", tint = TealNeon, modifier = Modifier.size(21.dp))
                            }
                            IconButton(onClick = { showInfoDialog = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Info, "Audio Info", tint = Color.White.copy(alpha = 0.88f), modifier = Modifier.size(21.dp))
                            }
                        }
                    }
                }

                // ─── 3. Pure Framed Album Art (BoxWithConstraints -> Guaranteed ZERO Overlap!) ───
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val artSize = minOf(maxWidth * 0.90f, maxHeight * 0.94f).coerceAtLeast(140.dp)
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = Color(0xFF101822),
                        border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.25f)),
                        shadowElevation = 18.dp,
                        modifier = Modifier
                            .size(artSize)
                            .pointerInput(track?.uri) {
                                detectTapGestures(
                                    onTap = { offset ->
                                        if (offset.y < size.height / 2f) {
                                            showTopTools = !showTopTools
                                        } else {
                                            showBottomTools = !showBottomTools
                                        }
                                    },
                                    onDoubleTap = {
                                        musicVm.togglePlayPause()
                                    }
                                )
                            }
                            .pointerInput(track?.uri) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        if (dragAccum > 80f) musicVm.prevTrack()
                                        else if (dragAccum < -80f) musicVm.nextTrack()
                                        dragAccum = 0f
                                    },
                                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount }
                                )
                            }
                    ) {
                        if (playback.currentAlbumArt != null) {
                            Image(
                                bitmap = playback.currentAlbumArt!!.asImageBitmap(),
                                contentDescription = "Album Art",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(Brush.linearGradient(listOf(TealDeep.copy(alpha = 0.55f), Color(0xFF0D141D)))),
                                contentAlignment = Alignment.Center
                            ) {
                                if (track == null) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.padding(16.dp)
                                    ) {
                                        Icon(Icons.Rounded.Album, null, tint = TealNeon.copy(alpha = 0.85f), modifier = Modifier.size(76.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = onCloseToLibrary) { Text("Library", fontSize = 12.sp) }
                                            FilledTonalButton(onClick = { pickDirectAudioLauncher.launch(arrayOf("audio/*")) }) {
                                                Text("Open File", fontSize = 12.sp)
                                            }
                                        }
                                    }
                                } else {
                                    Icon(Icons.Rounded.Album, null, tint = TealNeon.copy(alpha = 0.85f), modifier = Modifier.size(92.dp))
                                }
                            }
                        }
                    }
                }

                // ─── 4. Zurvan Editorial Left-Aligned Title + Favorite Heart ───
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { showBottomTools = !showBottomTools },
                                onDoubleTap = { musicVm.togglePlayPause() }
                            )
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = track?.title ?: "No Track Playing",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        val sub = remember(track) {
                            if (track == null) "Select a song from Library"
                            else if (track.album.isNotBlank() && !track.album.equals("Unknown Album", true) && track.album != track.artist) {
                                "${track.artist}  •  ${track.album}"
                            } else track.artist
                        }
                        Text(
                            text = sub,
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (track != null) {
                        IconButton(onClick = { musicVm.toggleFavorite(track) }) {
                            Icon(
                                if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                "Favorite",
                                tint = if (isFavorite) RoseAlert else Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                // ─── 5. Tap-to-Toggle Zurvan Pro Bottom Capsule (Clean "A-B", Zero Overlap!) ───
                AnimatedVisibility(
                    visible = showBottomTools,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.07f),
                        border = BorderStroke(0.6.dp, TealNeon.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { musicVm.skipBackward() }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.FastRewind, "-10s", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            TextButton(
                                onClick = {
                                    val nextSpeed = when {
                                        dsp.speed < 0.9f -> 1.0f
                                        dsp.speed < 1.15f -> 1.25f
                                        dsp.speed < 1.4f -> 1.5f
                                        else -> 0.75f
                                    }
                                    musicVm.setPlaybackSpeed(nextSpeed)
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("${(dsp.speed * 100).roundToInt()}%", color = TealNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                onClick = { musicVm.toggleABRepeat() },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    if (playback.pointAMs != null && playback.pointBMs != null) "A-B ON"
                                    else if (playback.pointAMs != null) "A-..."
                                    else "A-B",
                                    color = if (playback.pointAMs != null) AmberWarm else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(
                                onClick = { onJumpToMusicSubTab(1) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    if (dsp.pitchSemitones == 0) "Pitch 0" else "Pitch ${if (dsp.pitchSemitones > 0) "+" else ""}${dsp.pitchSemitones}",
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontSize = 12.sp
                                )
                            }
                            IconButton(onClick = { musicVm.skipForward() }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.FastForward, "+10s", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // ─── 6. Seekbar + Elapsed / Remaining ───
                Slider(
                    value = pos.toFloat(),
                    onValueChange = { musicVm.seekTo(it.toLong()) },
                    valueRange = 0f..dur.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = TealNeon,
                        activeTrackColor = TealNeon,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                    ),
                    modifier = Modifier.fillMaxWidth().height(26.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatDurationMs(pos), fontSize = 11.sp, color = TealNeon, fontWeight = FontWeight.Medium)
                    Text("-${formatDurationMs(remaining)}", fontSize = 11.sp, color = Color.White.copy(alpha = 0.65f))
                }

                Spacer(Modifier.height(10.dp))

                // ─── 7. Zurvan Signature Transport Deck (Glowing Teal Orb Play/Pause) ───
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { musicVm.toggleShuffle() }) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            "Shuffle",
                            tint = if (playback.shuffleEnabled) TealNeon else Color.White.copy(alpha = 0.52f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = { musicVm.prevTrack() }, modifier = Modifier.size(46.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(TealDeep, TealNeon)))
                            .clickable { musicVm.togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Play/Pause",
                            tint = Color(0xFF041014),
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = { musicVm.nextTrack() }, modifier = Modifier.size(46.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { musicVm.cycleRepeatMode() }) {
                        Icon(
                            if (playback.repeatMode == MusicRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            playback.repeatMode.label,
                            tint = if (playback.repeatMode != MusicRepeatMode.OFF) TealNeon else Color.White.copy(alpha = 0.52f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        if (showCarMode) {
            ZurvanCarModeDialog(
                playback = playback,
                favorites = favorites,
                musicVm = musicVm,
                onDismiss = { showCarMode = false }
            )
        }

        // ─── Full Dual Sleep Timer (Time + Custom up to 1440m + Stop After N Songs) ───
        if (showSleepDialog) {
            var customMin by remember { mutableStateOf("45") }
            AlertDialog(
                onDismissRequest = { showSleepDialog = false },
                title = { Text("🌙 Dual Sleep Timer") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (playback.sleepRemainingSec > 0) {
                            Text(
                                "Active: ${playback.sleepRemainingSec / 60}m ${playback.sleepRemainingSec % 60}s remaining",
                                fontSize = 12.sp,
                                color = AmberWarm,
                                fontWeight = FontWeight.Bold
                            )
                        } else if (playback.sleepSongsRemaining > 0) {
                            Text(
                                "Active: Stop after ${playback.sleepSongsRemaining} song(s)",
                                fontSize = 12.sp,
                                color = AmberWarm,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text("Mode 1 — Stop by Time (with fade-out):", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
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
                                label = { Text("Custom minutes (1–1440)") },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            Button(onClick = {
                                musicVm.setSleepTimerMinutes(customMin.toIntOrNull() ?: 30)
                                showSleepDialog = false
                            }) { Text("Set") }
                        }
                        Text("Mode 2 — Stop after N songs:", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(1, 2, 3, 5, 10).forEach { n ->
                                OutlinedButton(
                                    onClick = { musicVm.setSleepAfterSongs(n); showSleepDialog = false },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 6.dp)
                                ) { Text("${n}x", fontSize = 10.sp, maxLines = 1) }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showSleepDialog = false }) { Text("Close") } }
            )
        }

        // ─── Full Bookmarks Manager (Add + Jump to Saved + Delete) ───
        if (showBookmarkDialog) {
            var bmNote by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showBookmarkDialog = false },
                title = { Text("🔖 Bookmarks (${formatDurationMs(pos)})") },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        OutlinedTextField(
                            value = bmNote,
                            onValueChange = { bmNote = it },
                            label = { Text("New bookmark note (e.g. Guitar solo)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (bookmarks.isNotEmpty()) {
                            Text("Saved on this track:", style = MaterialTheme.typography.labelMedium, color = TealNeon)
                            bookmarks.forEach { bm ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                musicVm.seekTo(bm.positionMs)
                                                showBookmarkDialog = false
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            formatDurationMs(bm.positionMs),
                                            color = TealNeon,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            bm.note.ifBlank { "Bookmark" },
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { musicVm.deleteBookmark(bm) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, "Delete", tint = RoseAlert, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { musicVm.addBookmarkAtCurrentPosition(bmNote); showBookmarkDialog = false }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { showBookmarkDialog = false }) { Text("Close") } }
            )
        }

        // ─── Add to Playlist Dialog ───
        if (showPlaylistDialog && track != null) {
            var newPlName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showPlaylistDialog = false },
                title = { Text("Add to Playlist") },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        playlists.keys.forEach { pl ->
                            FilledTonalButton(
                                onClick = { musicVm.addTracksToPlaylist(pl, listOf(track)); showPlaylistDialog = false },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(pl) }
                        }
                        OutlinedTextField(value = newPlName, onValueChange = { newPlName = it }, label = { Text("New playlist name") }, singleLine = true)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (newPlName.isNotBlank()) {
                            musicVm.createPlaylist(newPlName)
                            musicVm.addTracksToPlaylist(newPlName, listOf(track))
                        }
                        showPlaylistDialog = false
                    }) { Text("Create & Add") }
                },
                dismissButton = { TextButton(onClick = { showPlaylistDialog = false }) { Text("Close") } }
            )
        }

        // ─── Full ID3 Tag Editor + Audio Info + Share + Safe Delete + Player Toggles ───
        if (showInfoDialog) {
            var editTitle by remember(track) { mutableStateOf(track?.title ?: "") }
            var editArtist by remember(track) { mutableStateOf(track?.artist ?: "") }
            var editAlbum by remember(track) { mutableStateOf(track?.album ?: "") }
            AlertDialog(
                onDismissRequest = { showInfoDialog = false },
                title = { Text("🏷️ Tag Editor, Info & Settings") },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        if (track != null) {
                            val mb = String.format("%.2f", track.sizeBytes / (1024f * 1024f))
                            OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Track Title") }, singleLine = true)
                            OutlinedTextField(value = editArtist, onValueChange = { editArtist = it }, label = { Text("Artist") }, singleLine = true)
                            OutlinedTextField(value = editAlbum, onValueChange = { editAlbum = it }, label = { Text("Album") }, singleLine = true)
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("Format: ${track.formatBadge} (${track.mimeType})", style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        "Bitrate: ${track.bitrateKbps} kbps • Sample Rate: ${if (track.sampleRateHz > 0) "${track.sampleRateHz} Hz" else "Auto"} • Size: $mb MB",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    activeReplayGainDb?.let { rg ->
                                        Text("ReplayGain: ${String.format("%+.2f dB", rg)}", style = MaterialTheme.typography.labelSmall, color = TealNeon)
                                    }
                                    Text("Folder: ${track.folderPath}", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { shareTrackInPlayer(track) }, modifier = Modifier.weight(1f)) {
                                    Text("📤 Share", fontSize = 11.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        showInfoDialog = false
                                        deleteTrackInPlayer(track)
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseAlert)
                                ) {
                                    Text("🗑 Delete", fontSize = 11.sp)
                                }
                            }
                        } else {
                            Text("No track currently playing.", fontSize = 12.sp)
                        }

                        HorizontalDivider()
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Keep Screen On", fontSize = 12.sp)
                            Switch(checked = playback.keepScreenOn, onCheckedChange = { musicVm.setKeepScreenOn(it) })
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Shake Phone for Next Track", fontSize = 12.sp)
                            Switch(checked = playback.shakeToNext, onCheckedChange = { musicVm.setShakeToNext(it) })
                        }
                    }
                },
                confirmButton = {
                    if (track != null) {
                        Button(onClick = {
                            saveTagsInPlayer(track, editTitle, editArtist, editAlbum)
                            showInfoDialog = false
                        }) { Text("Save Tags") }
                    }
                },
                dismissButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close") } }
            )
        }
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
    onAddToPlaylist: () -> Unit,
    queue: List<AudioTrackItem> = emptyList(),
    activeReplayGainDb: Float? = null,
    onOpenEq: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onOpenCarMode: () -> Unit = {}
) {
    val track = playback.currentTrack
    val dur = playback.durationMs.coerceAtLeast(1L)
    val pos = playback.positionMs.coerceIn(0L, dur)
    val remaining = (dur - pos).coerceAtLeast(0L)

    var showTopBar by remember { mutableStateOf(true) }
    var showBottomExtras by remember { mutableStateOf(false) }
    var dragAccum by remember { mutableFloatStateOf(0f) }

    val accentColor = remember(playback.currentAlbumArt) {
        playback.currentAlbumArt?.let { extractDominantColor(it) } ?: TealDeep
    }
    val currentQueueIndex = remember(queue, track) {
        if (track == null || queue.isEmpty()) 0
        else (queue.indexOfFirst { it.uri == track.uri } + 1).coerceAtLeast(1)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        accentColor.copy(alpha = 0.42f),
                        accentColor.copy(alpha = 0.16f),
                        Color(0xFF0A0F14)
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // ─── Top Header (Tap toggles Top Action Bar like jetAudio) ───
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { showTopBar = !showTopBar },
                            onDoubleTap = { musicVm.togglePlayPause() }
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onOpenLibrary, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.ChevronLeft, "Library", tint = TealNeon, modifier = Modifier.size(28.dp))
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = track?.artist ?: "Zurvan",
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track?.title ?: "No Track Playing",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val albumTxt = track?.album?.takeIf { it.isNotBlank() && !it.equals("Unknown Album", true) } ?: ""
                        if (albumTxt.isNotBlank()) {
                            Text(
                                text = albumTxt,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.65f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onOpenQueue, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.QueueMusic, "Queue", tint = TealNeon, modifier = Modifier.size(24.dp))
                    }
                }

                // ─── Tap-to-Hide Top Icon Strip (jetAudio style) ───
                AnimatedVisibility(
                    visible = showTopBar,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.PlaylistAdd, "Playlist", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(21.dp))
                        }
                        IconButton(onClick = { track?.let { musicVm.toggleFavorite(it) } }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                "Favorite",
                                tint = if (isFavorite) RoseAlert else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(onClick = onOpenEq, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.Equalizer,
                                "EQ",
                                tint = if (dsp.masterEnabled) TealNeon else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(onClick = onOpenTagInfo, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Info, "Tags & Info", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(21.dp))
                        }
                        IconButton(onClick = onOpenSleep, modifier = Modifier.size(34.dp)) {
                            val sleepActive = playback.sleepRemainingSec > 0 || playback.sleepSongsRemaining > 0
                            Icon(
                                Icons.Rounded.Timer,
                                "Sleep Timer",
                                tint = if (sleepActive) AmberWarm else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(onClick = onOpenBookmark, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.BookmarkAdd,
                                "Bookmark",
                                tint = if (bookmarks.isNotEmpty()) TealNeon else Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(onClick = onOpenCarMode, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.DirectionsCar, "Car Mode", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(21.dp))
                        }
                    }
                }
            }

            // ─── Pure Clean Album Art (Zero Overlay Text! Swipe=Next/Prev, DoubleTap=Play/Pause, Top/Bottom Tap=Toggle Bars) ───
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(TealDeep.copy(alpha = 0.7f), Color(0xFF141D26))))
                        .pointerInput(track?.uri) {
                            detectTapGestures(
                                onTap = { offset ->
                                    if (offset.y < size.height / 2f) {
                                        showTopBar = !showTopBar
                                    } else {
                                        showBottomExtras = !showBottomExtras
                                    }
                                },
                                onDoubleTap = {
                                    musicVm.togglePlayPause()
                                }
                            )
                        }
                        .pointerInput(track?.uri) {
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
                    } else if (track == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(Icons.Rounded.Album, null, modifier = Modifier.size(72.dp), tint = TealNeon.copy(alpha = 0.8f))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onOpenLibrary) { Text("Library", fontSize = 12.sp) }
                                FilledTonalButton(onClick = onPickFiles) { Text("Open File", fontSize = 12.sp) }
                            }
                        }
                    } else {
                        Icon(Icons.Rounded.Album, contentDescription = null, modifier = Modifier.size(96.dp), tint = TealNeon.copy(alpha = 0.85f))
                    }
                }
            }

            // ─── Bottom Area: Optional Extra Bar (Tap bottom to toggle) + Clean Seekbar & Transport ───
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { showBottomExtras = !showBottomExtras },
                            onDoubleTap = { musicVm.togglePlayPause() }
                        )
                    },
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Tap-to-Hide jetAudio Extra Controls Strip (-10s | Speed | A↔B | Pitch | +10s)
                AnimatedVisibility(
                    visible = showBottomExtras,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.34f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { musicVm.skipBackward() }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.FastRewind, "Rewind", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            TextButton(
                                onClick = {
                                    val nextSpeed = when {
                                        dsp.speed < 0.9f -> 1.0f
                                        dsp.speed < 1.15f -> 1.25f
                                        dsp.speed < 1.4f -> 1.5f
                                        else -> 0.75f
                                    }
                                    musicVm.setPlaybackSpeed(nextSpeed)
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("${(dsp.speed * 100).roundToInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = { musicVm.toggleABRepeat() },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    "A ↔ B",
                                    color = if (playback.pointAMs != null) AmberWarm else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(
                                onClick = onOpenEq,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    if (dsp.pitchSemitones == 0) "Pitch 0" else "Pitch ${if (dsp.pitchSemitones > 0) "+" else ""}${dsp.pitchSemitones}",
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                            }
                            IconButton(onClick = { musicVm.skipForward() }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.FastForward, "Forward", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                // Time + Queue Index (28/68) + Remaining Time
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(formatDurationMs(pos), fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
                    if (queue.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                .clickable { onOpenQueue() }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("$currentQueueIndex/${queue.size}", fontSize = 10.sp, color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                    Text("-${formatDurationMs(remaining)}", fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
                }

                // Slim Seekbar
                Slider(
                    value = pos.toFloat(),
                    onValueChange = { musicVm.seekTo(it.toLong()) },
                    valueRange = 0f..dur.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = TealNeon,
                        activeTrackColor = TealNeon,
                        inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                    ),
                    modifier = Modifier.fillMaxWidth().height(28.dp)
                )

                // Clean 5-Button Transport Row (Shuffle | Prev | Play/Pause | Next | Repeat)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { musicVm.toggleShuffle() }) {
                        Icon(
                            Icons.Rounded.Shuffle,
                            "Shuffle",
                            tint = if (playback.shuffleEnabled) TealNeon else Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = { musicVm.prevTrack() }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { musicVm.togglePlayPause() }, modifier = Modifier.size(58.dp)) {
                        Icon(
                            if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Play/Pause",
                            tint = Color.White,
                            modifier = Modifier.size(46.dp)
                        )
                    }
                    IconButton(onClick = { musicVm.nextTrack() }, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    IconButton(onClick = { musicVm.cycleRepeatMode() }) {
                        Icon(
                            if (playback.repeatMode == MusicRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            playback.repeatMode.label,
                            tint = if (playback.repeatMode != MusicRepeatMode.OFF) TealNeon else Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(22.dp)
                        )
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
    activeOutputRoute: AudioOutputRoute,
    autoEqByRoute: Boolean,
    autoPlayOnConnect: Boolean,
    activeReplayGainDb: Float?,
    musicVm: MusicViewModel,
    onOpenSaveCustom: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("🎧 Auto-EQ by Audio Output", style = MaterialTheme.typography.titleMedium)
                            Text("Active Output: ${activeOutputRoute.label}", fontSize = 11.sp, color = TealNeon, fontWeight = FontWeight.Bold)
                        }
                        Switch(checked = autoEqByRoute, onCheckedChange = { musicVm.setAutoEqByRoute(it) })
                    }
                    FilledTonalButton(onClick = { musicVm.bindCurrentPresetToActiveRoute() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Bind Current Preset to ${activeOutputRoute.label}", fontSize = 11.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("🔌 Auto-Play on Bluetooth / Headset", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Text("Resume playback when headphones or car audio connects", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = autoPlayOnConnect, onCheckedChange = { musicVm.setAutoPlayOnConnect(it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val rgSub = activeReplayGainDb?.let { "Active track tag: ${String.format("%+.2f dB", it)}" } ?: "Normalize volume across loud & quiet tracks"
                            Text("⚖️ ReplayGain Normalization", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Text(rgSub, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = dsp.replayGainEnabled, onCheckedChange = { musicVm.setReplayGainEnabled(it) })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("⏩ Skip Silence (Podcasts & Gaps)", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            Text("Automatically fast-forward dead air in speech & tracks", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = dsp.skipSilence, onCheckedChange = { musicVm.setSkipSilence(it) })
                    }
                }
            }
        }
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
    onCreatePlaylist: () -> Unit,
    onOpenFilterDialog: () -> Unit,
    onExportM3u: (String) -> Unit,
    onImportM3u: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var category by remember { mutableIntStateOf(0) } // 0=Songs, 1=Folders, 2=Albums, 3=Artists, 4=Playlists, 5=MostPlayed, 6=Recent, 7=Favs, 8=Newest, 9=NeverPlayed
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var currentFolderPrefix by remember { mutableStateOf("") }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var actionMenuTrack by remember { mutableStateOf<AudioTrackItem?>(null) }

    val baseList = remember(library, search, sortOrder, sortAsc, playCounts) {
        val filtered = if (search.isBlank()) library
        else library.filter {
            it.title.contains(search, true) || it.artist.contains(search, true) ||
                it.album.contains(search, true) || it.folderName.contains(search, true)
        }
        musicVm.sortedTracks(filtered)
    }

    val tracksToShow = remember(baseList, library, category, selectedGroup, playlists, playCounts, recentlyPlayed, favorites) {
        when {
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
            category == 8 -> library.sortedByDescending { it.dateAddedSec }.take(40)
            category == 9 -> library.filter { (playCounts[it.uri.toString()] ?: 0) == 0 }
            else -> baseList
        }
    }

    val categoryLabels = remember {
        listOf(
            0 to "Songs",
            1 to "Folders",
            2 to "Albums",
            3 to "Artists",
            4 to "Playlists",
            5 to "Most Played",
            6 to "Recent",
            7 to "Favorites",
            8 to "Newest",
            9 to "Unplayed"
        )
    }
    val currentTitle = selectedGroup ?: (categoryLabels.find { it.first == category }?.second ?: "Songs")
    val showAzRail = category == 0 && selectedGroup == null && baseList.size >= 8

    val listState = rememberLazyListState()
    val listScope = rememberCoroutineScope()
    val azLetters = remember { listOf("#") + ('A'..'Z').map { it.toString() } }

    // Inside Library: Back steps out of Search -> Group -> Parent Folder -> All Songs
    BackHandler(enabled = showSearch || selectedGroup != null || currentFolderPrefix.isNotEmpty() || category != 0) {
        when {
            showSearch -> { showSearch = false; search = "" }
            selectedGroup != null -> selectedGroup = null
            currentFolderPrefix.isNotEmpty() -> {
                currentFolderPrefix = if (currentFolderPrefix.contains('/')) currentFolderPrefix.substringBeforeLast('/') else ""
            }
            category != 0 -> category = 0
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // ─── Slim 1-Line Musicolet-Style Header Bar ───
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedGroup != null) {
                IconButton(onClick = { selectedGroup = null }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.ArrowBack, "Back", Modifier.size(18.dp), tint = TealNeon)
                }
                Spacer(Modifier.width(4.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        currentTitle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = TealNeon,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "[${tracksToShow.size}]",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            IconButton(
                onClick = {
                    showSearch = !showSearch
                    if (!showSearch) search = ""
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    if (showSearch) Icons.Rounded.SearchOff else Icons.Rounded.Search,
                    "Search",
                    Modifier.size(19.dp),
                    tint = if (showSearch || search.isNotEmpty()) TealNeon else MaterialTheme.colorScheme.onSurface
                )
            }
            Box {
                IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Sort, "Sort", Modifier.size(19.dp))
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (sortAsc) "Order: Ascending (↑)" else "Order: Descending (↓)", fontWeight = FontWeight.Bold, color = TealNeon) },
                        onClick = { musicVm.toggleSortDirection(); showSortMenu = false }
                    )
                    HorizontalDivider()
                    MusicSortOrder.entries.forEach { ord ->
                        DropdownMenuItem(
                            text = { Text(ord.label) },
                            onClick = { musicVm.setSortOrder(ord); showSortMenu = false },
                            leadingIcon = { if (ord == sortOrder) Icon(Icons.Rounded.Check, null, tint = TealNeon, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }
            IconButton(
                onClick = {
                    multiSelectMode = !multiSelectMode
                    if (!multiSelectMode) selectedUris = emptySet()
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    Icons.Rounded.Checklist,
                    "Multi-Select",
                    Modifier.size(19.dp),
                    tint = if (multiSelectMode) TealNeon else MaterialTheme.colorScheme.onSurface
                )
            }
            Box {
                IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.MoreVert, "More", Modifier.size(19.dp))
                }
                DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Open Audio File") },
                        leadingIcon = { Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp)) },
                        onClick = { showMoreMenu = false; onPickDirectFiles() }
                    )
                    DropdownMenuItem(
                        text = { Text("Folder & Duration Filters") },
                        leadingIcon = { Icon(Icons.Rounded.FilterList, null, Modifier.size(18.dp)) },
                        onClick = { showMoreMenu = false; onOpenFilterDialog() }
                    )
                    DropdownMenuItem(
                        text = { Text("Refresh Library") },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)) },
                        onClick = { showMoreMenu = false; onRequestPermissionOrScan() }
                    )
                }
            }
        }

        // ─── Collapsible Search Field ───
        if (showSearch) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)) },
                trailingIcon = {
                    if (search.isNotEmpty()) {
                        IconButton(onClick = { search = "" }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, "Clear", Modifier.size(16.dp))
                        }
                    }
                },
                placeholder = { Text("Search songs, artists, albums...", fontSize = 12.sp) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
        }

        // ─── Compact 1-Line Category Strip ───
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            items(categoryLabels) { (idx, lbl) ->
                FilterChip(
                    selected = category == idx && selectedGroup == null,
                    onClick = { category = idx; selectedGroup = null },
                    modifier = Modifier.height(28.dp),
                    label = { Text(lbl, fontSize = 10.sp, maxLines = 1) }
                )
            }
        }

        if (isScanning) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = TealNeon)
        }

        if (multiSelectMode && selectedUris.isNotEmpty()) {
            val chosen = library.filter { selectedUris.contains(it.uri.toString()) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(TealDeep.copy(alpha = 0.28f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${chosen.size} selected", fontWeight = FontWeight.Bold, color = TealNeon, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { musicVm.addToQueueEnd(chosen); multiSelectMode = false; selectedUris = emptySet() },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) { Text("+ Queue", fontSize = 11.sp) }
                Button(
                    onClick = { onAddTracksToPlaylist(chosen); multiSelectMode = false; selectedUris = emptySet() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) { Text("+ Playlist", fontSize = 11.sp) }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

        // ─── Edge-to-Edge Dense Song List + Full Non-Clipping #..Z Rail ───
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(0.dp),
                contentPadding = PaddingValues(top = 0.dp, bottom = 76.dp)
            ) {
                if (!hasAudioPerm) {
                    item(key = "audio_perm_banner") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Grant audio permission to load your music library.", modifier = Modifier.weight(1f), fontSize = 12.sp)
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = onRequestPermissionOrScan, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                Text("Grant", fontSize = 12.sp)
                            }
                        }
                    }
                }

                when {
                    category == 0 || category == 5 || category == 6 || category == 7 || category == 8 || category == 9 || selectedGroup != null -> {
                        if (tracksToShow.isEmpty()) {
                            item(key = "empty_tracks") {
                                Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                                    Text("No tracks in this section.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = tracksToShow,
                                key = { _, it -> "${category}_${it.uri}" },
                                contentType = { _, _ -> "track" }
                            ) { idx, t ->
                                val uriStr = t.uri.toString()
                                val active = uriStr == currentTrackUri
                                val isChecked = if (multiSelectMode) selectedUris.contains(uriStr) else false

                                Column(Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(if (active) TealDeep.copy(alpha = 0.24f) else Color.Transparent)
                                            .clickable {
                                                if (multiSelectMode) {
                                                    val k = t.uri.toString()
                                                    selectedUris = if (selectedUris.contains(k)) selectedUris - k else selectedUris + k
                                                } else {
                                                    onPlayTrack(t, tracksToShow)
                                                }
                                            }
                                            .padding(start = 10.dp, end = if (showAzRail) 20.dp else 4.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (multiSelectMode) {
                                            Checkbox(
                                                checked = isChecked,
                                                onCheckedChange = {
                                                    val k = t.uri.toString()
                                                    selectedUris = if (selectedUris.contains(k)) selectedUris - k else selectedUris + k
                                                },
                                                modifier = Modifier.size(38.dp)
                                            )
                                        } else {
                                            TrackCoverThumbnail(uri = t.uri, isActive = active, sizeDp = 44)
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                t.title,
                                                fontSize = 14.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = if (active) TealNeon else MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(Modifier.height(1.dp))
                                            val subLine = remember(t.artist, t.album) {
                                                if (t.album.isNotBlank() && !t.album.equals("Unknown Album", ignoreCase = true) && t.album != t.artist) {
                                                    "${t.artist}  •  ${t.album}"
                                                } else {
                                                    t.artist
                                                }
                                            }
                                            Text(
                                                subLine,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Column(horizontalAlignment = Alignment.End) {
                                            Box(
                                                Modifier
                                                    .background(
                                                        if (active) TealNeon.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                                        RoundedCornerShape(4.dp)
                                                    )
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    "${idx + 1}",
                                                    fontSize = 9.sp,
                                                    color = if (active) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                formatDurationMs(t.durationMs),
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { actionMenuTrack = t }, modifier = Modifier.size(30.dp)) {
                                            Icon(
                                                Icons.Rounded.MoreVert,
                                                "Track Actions",
                                                Modifier.size(17.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f)
                                    )
                                }
                            }
                        }
                    }
                    category == 1 -> {
                        val normPrefix = currentFolderPrefix.trim('/')
                        val matchingTracks = if (normPrefix.isEmpty()) baseList else baseList.filter { tr ->
                            val p = tr.folderPath.trim('/').ifBlank { tr.folderName }
                            p == normPrefix || p.startsWith("$normPrefix/")
                        }
                        val directTracks = matchingTracks.filter { tr ->
                            val p = tr.folderPath.trim('/').ifBlank { tr.folderName }
                            p == normPrefix
                        }
                        val childFolders = matchingTracks.mapNotNull { tr ->
                            val p = tr.folderPath.trim('/').ifBlank { tr.folderName }
                            if (normPrefix.isEmpty()) {
                                p.substringBefore('/').takeIf { it.isNotBlank() }?.let { seg -> seg to tr }
                            } else if (p.startsWith("$normPrefix/")) {
                                val rem = p.removePrefix("$normPrefix/")
                                rem.substringBefore('/').takeIf { it.isNotBlank() }?.let { seg -> "$normPrefix/$seg" to tr }
                            } else null
                        }.groupBy({ it.first }, { it.second }).entries.sortedBy { it.key.lowercase() }

                        if (normPrefix.isNotEmpty()) {
                            item(key = "folder_nav") {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("/$normPrefix", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealNeon, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${matchingTracks.size} tracks", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(
                                            onClick = {
                                                currentFolderPrefix = if (normPrefix.contains('/')) normPrefix.substringBeforeLast('/') else ""
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) { Text("⬆️ Up", fontSize = 11.sp) }
                                        Button(
                                            onClick = { musicVm.playShuffledMix(matchingTracks, normPrefix.substringAfterLast('/')) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) { Text("🔀 Shuffle", fontSize = 11.sp) }
                                    }
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            }
                        }

                        items(childFolders, key = { "dir_${it.key}" }) { (fullPath, list) ->
                            val label = fullPath.substringAfterLast('/')
                            GroupRowCard("📁 $label", "${list.size} tracks • /$fullPath") { currentFolderPrefix = fullPath }
                        }

                        if (directTracks.isNotEmpty()) {
                            itemsIndexed(directTracks, key = { _, it -> "ftrack_${it.uri}" }) { idx, t ->
                                val active = t.uri.toString() == currentTrackUri
                                Column(Modifier.fillMaxWidth()) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(if (active) TealDeep.copy(alpha = 0.24f) else Color.Transparent)
                                            .clickable { onPlayTrack(t, directTracks) }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TrackCoverThumbnail(uri = t.uri, isActive = active, sizeDp = 44)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(t.title, fontSize = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (active) TealNeon else MaterialTheme.colorScheme.onSurface)
                                            Text("${t.artist} • ${formatDurationMs(t.durationMs)}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        IconButton(onClick = { musicVm.playNextInQueue(t) }, modifier = Modifier.size(30.dp)) {
                                            Icon(Icons.Rounded.QueuePlayNext, "Play Next", Modifier.size(18.dp), tint = AmberWarm)
                                        }
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f))
                                }
                            }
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
                        item(key = "playlist_actions") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                OutlinedButton(onClick = onCreatePlaylist, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("+ New Playlist", fontSize = 11.sp)
                                }
                                FilledTonalButton(onClick = onImportM3u, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text("📥 Import .m3u", fontSize = 11.sp)
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        }
                        items(playlists.entries.toList(), key = { it.key }) { (name, uris) ->
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedGroup = name }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("📂 $name", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text("${uris.size} tracks", fontSize = 11.sp, color = TealNeon)
                                    }
                                    IconButton(onClick = { onExportM3u(name) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.IosShare, "Export M3U", Modifier.size(18.dp), tint = TealNeon)
                                    }
                                    IconButton(onClick = { musicVm.deletePlaylist(name) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, "Delete", Modifier.size(18.dp), tint = RoseAlert)
                                    }
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f))
                            }
                        }
                    }
                }
            }

            // ─── Instant 0ms #..Z Fast Scroller (Tap OR Drag, Precomputed Map, Zero Lag) ───
            if (showAzRail) {
                val azIndexMap = remember(baseList) {
                    val map = HashMap<String, Int>(28)
                    map["#"] = 0
                    baseList.forEachIndexed { idx, item ->
                        val ch = item.title.trimStart().firstOrNull()?.uppercaseChar()
                        if (ch != null && ch in 'A'..'Z') {
                            val key = ch.toString()
                            if (!map.containsKey(key)) map[key] = idx
                        }
                    }
                    map
                }
                var activeLetter by remember { mutableStateOf<String?>(null) }

                fun jumpToLetter(letter: String) {
                    val targetIdx = azIndexMap[letter] ?: return
                    val headerOffset = if (!hasAudioPerm) 1 else 0
                    listScope.launch { listState.scrollToItem(headerOffset + targetIdx) }
                }

                if (activeLetter != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(activeLetter!!, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = TealNeon)
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(end = 1.dp, top = 2.dp, bottom = 72.dp)
                        .width(20.dp)
                        .pointerInput(azIndexMap) {
                            detectVerticalDragGestures(
                                onDragEnd = { activeLetter = null },
                                onDragCancel = { activeLetter = null },
                                onVerticalDrag = { change, _ ->
                                    val h = size.height.coerceAtLeast(1)
                                    val frac = (change.position.y / h.toFloat()).coerceIn(0f, 0.999f)
                                    val idx = (frac * azLetters.size).toInt().coerceIn(0, azLetters.lastIndex)
                                    val letter = azLetters[idx]
                                    if (activeLetter != letter) {
                                        activeLetter = letter
                                        jumpToLetter(letter)
                                    }
                                }
                            )
                        },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    azLetters.forEach { letter ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clickable { jumpToLetter(letter) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = letter,
                                fontSize = 8.sp,
                                lineHeight = 8.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (azIndexMap.containsKey(letter)) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                    }
                }
            }
        }
    }

    actionMenuTrack?.let { t ->
        val isFav = favorites.contains(t.uri.toString())
        AlertDialog(
            onDismissRequest = { actionMenuTrack = null },
            title = {
                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    DropdownMenuItem(
                        text = { Text("Play Next") },
                        leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, null, Modifier.size(18.dp), tint = AmberWarm) },
                        onClick = { actionMenuTrack = null; musicVm.playNextInQueue(t) }
                    )
                    DropdownMenuItem(
                        text = { Text(if (isFav) "Remove Favorite" else "Add to Favorites") },
                        leadingIcon = {
                            Icon(
                                if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                null, Modifier.size(18.dp),
                                tint = if (isFav) RoseAlert else MaterialTheme.colorScheme.onSurface
                            )
                        },
                        onClick = { actionMenuTrack = null; musicVm.toggleFavorite(t) }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Playlist") },
                        leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null, Modifier.size(18.dp), tint = TealNeon) },
                        onClick = { actionMenuTrack = null; onAddTracksToPlaylist(listOf(t)) }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Queue End") },
                        leadingIcon = { Icon(Icons.Rounded.AddToQueue, null, Modifier.size(18.dp)) },
                        onClick = { actionMenuTrack = null; musicVm.addToQueueEnd(listOf(t)) }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { actionMenuTrack = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun GroupRowCard(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = TealNeon, modifier = Modifier.size(18.dp))
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.26f))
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
                                    color = if (isCurrent) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = line.timeMs >= 0L) { musicVm.seekTo(line.timeMs) }
                                        .padding(vertical = 2.dp, horizontal = 4.dp)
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
    var cover by remember(uri) { mutableStateOf(MusicLibraryScanner.peekTrackImageBitmap(uri)) }
    LaunchedEffect(uri) {
        if (cover == null && !MusicLibraryScanner.hasNoArtCached(uri)) {
            cover = withContext(MusicLibraryScanner.thumbDispatcher) {
                MusicLibraryScanner.loadTrackImageBitmap(context, uri)
            }
        }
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
                bitmap = cover!!,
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

private fun extractDominantColor(bitmap: Bitmap): Color {
    return try {
        val scaled = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        var rSum = 0L; var gSum = 0L; var bSum = 0L; var count = 0L
        for (x in 0 until scaled.width) {
            for (y in 0 until scaled.height) {
                val px = scaled.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val brightness = (r + g + b) / 3
                if (brightness in 35..225) {
                    rSum += r; gSum += g; bSum += b; count++
                }
            }
        }
        if (count == 0L) TealDeep
        else Color((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
    } catch (_: Exception) {
        TealDeep
    }
}


@Composable
private fun RandomPlayTab(
    library: List<AudioTrackItem>,
    favorites: Set<String>,
    playCounts: Map<String, Int>,
    queue: List<AudioTrackItem>,
    playback: MusicPlaybackState,
    musicVm: MusicViewModel,
    onJumpToPlayer: () -> Unit
) {
    val favTracks = remember(library, favorites) { library.filter { favorites.contains(it.uri.toString()) } }
    val unplayedTracks = remember(library, playCounts) { library.filter { (playCounts[it.uri.toString()] ?: 0) == 0 } }
    val newestTracks = remember(library) { library.sortedByDescending { it.dateAddedSec }.take(40) }
    val longTracks = remember(library) { library.filter { it.durationMs >= 10L * 60_000L } }
    val folders = remember(library) { library.groupBy { it.folderName }.entries.sortedByDescending { it.value.size }.take(12) }
    val artists = remember(library) { library.groupBy { it.artist }.entries.sortedByDescending { it.value.size }.take(12) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(TealDeep.copy(alpha = 0.45f), Color.Transparent)
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.Shuffle, null, tint = TealNeon, modifier = Modifier.size(44.dp))
                    Text("Random Play Studio", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Instantly shuffle all ${library.size} tracks in your library with true Fisher-Yates randomization.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = {
                            musicVm.playShuffledMix(library, "All Music")
                            onJumpToPlayer()
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TealDeep, contentColor = Color.White)
                    ) {
                        Icon(Icons.Rounded.Shuffle, null, Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Play All Music Randomly (${library.size})", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    if (queue.size >= 2) {
                        FilledTonalButton(
                            onClick = { musicVm.reshuffleActiveQueue() },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("🎲 Re-Shuffle Current Queue (${queue.size} tracks)", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item {
            Text("✨ Smart Random Mixes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(
                        onClick = { musicVm.playShuffledMix(favTracks, "Favorites"); onJumpToPlayer() },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("❤️ Favorites Mix", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${favTracks.size} tracks", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Card(
                        onClick = { musicVm.playShuffledMix(unplayedTracks, "Discovery"); onJumpToPlayer() },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("✨ Never Played", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${unplayedTracks.size} tracks", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(
                        onClick = { musicVm.playShuffledMix(newestTracks, "Newest"); onJumpToPlayer() },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("🆕 Newest Mix", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${newestTracks.size} tracks", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Card(
                        onClick = { musicVm.playShuffledMix(longTracks, "Long & Podcasts"); onJumpToPlayer() },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("🎙️ Long / Podcasts", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text("${longTracks.size} tracks", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        if (folders.isNotEmpty()) {
            item {
                Text("📁 Shuffle by Folder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(folders, key = { "rf_${it.key}" }) { (folder, list) ->
                        AssistChip(
                            onClick = { musicVm.playShuffledMix(list, folder); onJumpToPlayer() },
                            label = { Text("🔀 $folder (${list.size})", fontSize = 11.sp) }
                        )
                    }
                }
            }
        }

        if (artists.isNotEmpty()) {
            item {
                Text("🎤 Shuffle by Artist", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(artists, key = { "ra_${it.key}" }) { (artist, list) ->
                        AssistChip(
                            onClick = { musicVm.playShuffledMix(list, artist); onJumpToPlayer() },
                            label = { Text("🔀 $artist (${list.size})", fontSize = 11.sp) }
                        )
                    }
                }
            }
        }

        if (queue.isNotEmpty()) {
            item {
                Text("⏭️ Up Next in Active Queue", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            val curIdx = queue.indexOfFirst { it.uri == playback.currentTrack?.uri }.coerceAtLeast(0)
            val preview = queue.drop(curIdx).take(8)
            items(preview, key = { "rp_${it.uri}" }) { t ->
                val isCur = t.uri == playback.currentTrack?.uri
                Card(
                    onClick = {
                        val idx = queue.indexOf(t)
                        if (idx >= 0) musicVm.playQueue(queue, idx)
                        onJumpToPlayer()
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = if (isCur) TealDeep.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
                ) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        TrackCoverThumbnail(uri = t.uri, isActive = isCur, sizeDp = 40)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (isCur) TealNeon else MaterialTheme.colorScheme.onSurface)
                            Text(t.artist, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Text(formatDurationMs(t.durationMs), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
