package ir.zamansaz.pro.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.TealDeep
import ir.zamansaz.pro.ui.theme.TealNeon
import ir.zamansaz.pro.video.VideoItem
import ir.zamansaz.pro.video.VideoLibraryScanner
import ir.zamansaz.pro.video.VideoPlayerActivity
import ir.zamansaz.pro.video.VideoSortOrder
import ir.zamansaz.pro.video.VideoViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoLibraryScreen(videoVm: VideoViewModel) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current

        val allVideos by videoVm.videos.collectAsState()
        val sortOrder by videoVm.sortOrder.collectAsState()
        val sortAsc by videoVm.sortAscending.collectAsState()
        val isScanning by videoVm.isScanning.collectAsState()
        val resumeMap by videoVm.resumePositions.collectAsState()

        var subTab by remember { mutableIntStateOf(0) } // 0: All, 1: Folders, 2: Continue
        var selectedFolder by remember { mutableStateOf<String?>(null) }
        var searchQuery by remember { mutableStateOf("") }
        var showSortMenu by remember { mutableStateOf(false) }
        var showStreamDialog by remember { mutableStateOf(false) }
        var streamUrlInput by remember { mutableStateOf("") }
        var streamTitleInput by remember { mutableStateOf("") }

        val videoPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        var hasPerm by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(context, videoPerm) == PackageManager.PERMISSION_GRANTED)
        }

        val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasPerm = granted
            if (granted) videoVm.scanVideos(silent = false)
        }

        val directVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val item = videoVm.importDirectVideoUri(uri)
                VideoPlayerActivity.launch(context, item.uri, item.title)
            }
        }

        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    videoVm.refreshResumePositions()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        val filtered = remember(allVideos, searchQuery, sortOrder, sortAsc, selectedFolder, subTab, resumeMap) {
            val base = when {
                subTab == 2 -> allVideos.filter { (resumeMap[it.uri.toString().hashCode().toString()] ?: 0L) > 2000L }
                selectedFolder != null -> allVideos.filter { it.folderName == selectedFolder }
                else -> allVideos
            }
            val searched = if (searchQuery.isBlank()) base else {
                val q = searchQuery.trim().lowercase()
                base.filter { it.title.lowercase().contains(q) || it.folderName.lowercase().contains(q) }
            }
            videoVm.sortedVideos(searched)
        }

        val folders = remember(allVideos) {
            allVideos.groupBy { it.folderName }
                .map { (name, items) -> name to items }
                .sortedByDescending { it.second.size }
        }

        val continueWatching = remember(allVideos, resumeMap) {
            allVideos.filter { item ->
                val pos = resumeMap[item.uri.toString().hashCode().toString()] ?: 0L
                pos > 2000L && (item.durationMs <= 0L || pos < item.durationMs - 5000L)
            }.take(6)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp)
        ) {
            // Cinema Pro Header Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = TealDeep.copy(alpha = 0.22f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "🎬 Cinema Pro (PotPlayer + FFmpeg)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = TealNeon
                            )
                            Text(
                                "MKV • AVI • HEVC • AC3/DTS • Dual Subtitles • HW+/SW",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalIconButton(
                                onClick = { showStreamDialog = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Link, contentDescription = "Open Network Stream", modifier = Modifier.size(18.dp))
                            }
                            FilledTonalIconButton(
                                onClick = { directVideoPicker.launch(arrayOf("video/*", "*/*")) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = "Open Video File", modifier = Modifier.size(18.dp))
                            }
                            FilledTonalIconButton(
                                onClick = {
                                    if (hasPerm) videoVm.scanVideos(silent = false)
                                    else permLauncher.launch(videoPerm)
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Library", modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    // Search & Sort row
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search movies, series, folders...", fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, null, modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        )

                        Box {
                            FilterChip(
                                selected = true,
                                onClick = { showSortMenu = true },
                                label = { Text(sortOrder.label, fontSize = 11.sp, maxLines = 1) },
                                leadingIcon = { Icon(Icons.Rounded.Sort, null, modifier = Modifier.size(16.dp)) }
                            )
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                VideoSortOrder.entries.forEach { ord ->
                                    DropdownMenuItem(
                                        text = { Text(ord.label) },
                                        onClick = {
                                            videoVm.setSortOrder(ord)
                                            showSortMenu = false
                                        },
                                        leadingIcon = {
                                            if (ord == sortOrder) Icon(Icons.Rounded.Check, null, tint = TealNeon)
                                        }
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { videoVm.toggleSortDirection() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                if (sortAsc) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                contentDescription = "Toggle Sort Direction",
                                tint = TealNeon,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Sub-tabs (All / Folders / Resume)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to "All (${allVideos.size})",
                    1 to "Folders (${folders.size})",
                    2 to "Resume (${continueWatching.size})"
                ).forEach { (idx, label) ->
                    FilterChip(
                        selected = subTab == idx && selectedFolder == null,
                        onClick = {
                            subTab = idx
                            selectedFolder = null
                        },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }

            if (selectedFolder != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { selectedFolder = null }) {
                        Icon(Icons.Rounded.ArrowBack, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Back to Folders — $selectedFolder", fontSize = 12.sp)
                    }
                }
            }

            if (isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    color = TealNeon
                )
            }

            if (!hasPerm && allVideos.isEmpty()) {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.VideoLibrary, null, tint = TealNeon, modifier = Modifier.size(44.dp))
                        Text("Video Library Permission", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(
                            "Grant access once — your videos and folders will stay cached and auto-sync without manual rescans.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { permLauncher.launch(videoPerm) }) {
                                Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Grant Access")
                            }
                            OutlinedButton(onClick = { directVideoPicker.launch(arrayOf("video/*", "*/*")) }) {
                                Text("Open File")
                            }
                        }
                    }
                }
            } else if (subTab == 1 && selectedFolder == null) {
                // Folders View
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(folders, key = { it.first }) { (folderName, itemsInFolder) ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedFolder = folderName }
                        ) {
                            Row(
                                Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.Folder, null, tint = AmberWarm, modifier = Modifier.size(34.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(folderName, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val totalSizeMb = itemsInFolder.sumOf { it.sizeBytes } / (1024 * 1024)
                                    Text(
                                        "${itemsInFolder.size} videos • $totalSizeMb MB",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    if (subTab == 0 && selectedFolder == null && searchQuery.isBlank() && continueWatching.isNotEmpty()) {
                        item(key = "continue_strip") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("▶ Continue Watching", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AmberWarm)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(continueWatching, key = { "cw_${it.uri}" }) { item ->
                                        val savedPos = resumeMap[item.uri.toString().hashCode().toString()] ?: 0L
                                        ContinueWatchingCard(item = item, resumePosMs = savedPos) {
                                            VideoPlayerActivity.launch(context, item.uri, item.title)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                    }

                    if (filtered.isEmpty()) {
                        item(key = "empty_videos") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("No videos found. Use the folder or stream icon above to open one.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        items(filtered, key = { it.uri.toString() }) { item ->
                            val savedPos = resumeMap[item.uri.toString().hashCode().toString()] ?: 0L
                            VideoListRow(item = item, resumePosMs = savedPos) {
                                VideoPlayerActivity.launch(context, item.uri, item.title)
                            }
                        }
                    }
                }
            }
        }

        // Network Stream Dialog (HTTP / HTTPS / HLS .m3u8 / DASH .mpd)
        if (showStreamDialog) {
            AlertDialog(
                onDismissRequest = { showStreamDialog = false },
                title = { Text("🌐 Open Network Stream") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Enter a direct video or stream URL (MP4 / MKV / HLS .m3u8 / DASH .mpd):",
                            fontSize = 12.sp
                        )
                        OutlinedTextField(
                            value = streamUrlInput,
                            onValueChange = { streamUrlInput = it },
                            label = { Text("Stream URL") },
                            placeholder = { Text("https://example.com/movie.m3u8") },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = streamTitleInput,
                            onValueChange = { streamTitleInput = it },
                            label = { Text("Title (optional)") },
                            singleLine = true
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val url = streamUrlInput.trim()
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            val title = streamTitleInput.trim().ifBlank { "Network Stream" }
                            showStreamDialog = false
                            VideoPlayerActivity.launch(context, Uri.parse(url), title)
                        }
                    }) { Text("Play") }
                },
                dismissButton = {
                    TextButton(onClick = { showStreamDialog = false }) { Text("Cancel") }
                }
            )
        }
    }
}

@Composable
private fun ContinueWatchingCard(item: VideoItem, resumePosMs: Long, onClick: () -> Unit) {
    val context = LocalContext.current
    var thumb by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.uri) {
        thumb = withContext(Dispatchers.IO) { VideoLibraryScanner.loadThumbnail(context, item.uri, item.durationMs) }
    }
    val progress = if (item.durationMs > 0L) (resumePosMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .width(176.dp)
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(98.dp)
                    .background(Color(0xFF101820))
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Rounded.Movie,
                        null,
                        tint = TealNeon.copy(alpha = 0.6f),
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.Center)
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(formatVideoDuration(item.durationMs), color = Color.White, fontSize = 9.sp)
                }
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = TealNeon
            )
            Text(
                item.title,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun VideoListRow(item: VideoItem, resumePosMs: Long, onClick: () -> Unit) {
    val context = LocalContext.current
    var thumb by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.uri) {
        thumb = withContext(Dispatchers.IO) { VideoLibraryScanner.loadThumbnail(context, item.uri, item.durationMs) }
    }
    val progress = if (item.durationMs > 0L && resumePosMs > 2000L) {
        (resumePosMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .width(124.dp)
                    .height(70.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF101820))
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Rounded.PlayCircleOutline,
                        null,
                        tint = TealNeon,
                        modifier = Modifier
                            .size(28.dp)
                            .align(Alignment.Center)
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(formatVideoDuration(item.durationMs), color = Color.White, fontSize = 9.sp)
                }
                if (progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp),
                        color = AmberWarm
                    )
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    item.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SmallBadge(item.formatBadge, TealNeon)
                    SmallBadge(item.resolutionBadge, AmberWarm)
                    val mb = (item.sizeBytes / (1024 * 1024)).coerceAtLeast(1L)
                    Text(
                        "$mb MB",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    item.folderName,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SmallBadge(text: String, tint: Color) {
    Box(
        Modifier
            .background(tint.copy(alpha = 0.16f), RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(text, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = tint)
    }
}

private fun formatVideoDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
