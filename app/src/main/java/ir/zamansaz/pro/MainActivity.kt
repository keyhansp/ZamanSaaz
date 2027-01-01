package ir.zamansaz.pro

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.zamansaz.pro.music.MusicViewModel
import ir.zamansaz.pro.navigation.NavigationViewModel
import ir.zamansaz.pro.service.BiometricLockHelper
import ir.zamansaz.pro.ui.screens.*
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.EmeraldOk
import ir.zamansaz.pro.ui.theme.TealDeep
import ir.zamansaz.pro.ui.theme.TealNeon
import ir.zamansaz.pro.ui.theme.ZamanSazTheme
import ir.zamansaz.pro.util.JalaliDate
import ir.zamansaz.pro.video.VideoViewModel
import ir.zamansaz.pro.office.*
import ir.zamansaz.pro.vpn.*
import ir.zamansaz.pro.viewmodel.FocusMode
import ir.zamansaz.pro.viewmodel.PlannerViewModel

class MainActivity : FragmentActivity() {

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
    }

    private var pendingSharedTextState = mutableStateOf<String?>(null)
    private var pendingAudioUriState = mutableStateOf<Uri?>(null)
    private var pendingOfficeUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialTab = intent?.getIntExtra(EXTRA_OPEN_TAB, 0)?.coerceIn(0, 5) ?: 0
        extractSharedText(intent)?.let { pendingSharedTextState.value = it }
        extractAudioViewUri(intent)?.let { pendingAudioUriState.value = it }
        extractOfficeViewUri(intent)?.let { pendingOfficeUriState.value = it }

        setContent {
            val vm: PlannerViewModel = viewModel()
            val musicVm: MusicViewModel = viewModel()
            val videoVm: VideoViewModel = viewModel()
            val vpnVm: VpnViewModel = viewModel()
            val officeVm: OfficeViewModel = viewModel()
            val navVm: NavigationViewModel = viewModel()
            val dark by vm.darkTheme.collectAsState()
            val dynamic by vm.dynamicColor.collectAsState()
            val biometricEnabled by vm.biometricEnabled.collectAsState()
            var unlocked by remember { mutableStateOf(!biometricEnabled) }
            val sharedIncoming by pendingSharedTextState
            val audioIncoming by pendingAudioUriState
            val officeIncoming by pendingOfficeUriState

            LaunchedEffect(sharedIncoming) {
                sharedIncoming?.let { txt ->
                    vm.captureSharedText(txt)
                    pendingSharedTextState.value = null
                }
            }

            LaunchedEffect(biometricEnabled) {
                if (biometricEnabled && !unlocked && BiometricLockHelper.canAuthenticate(this@MainActivity)) {
                    BiometricLockHelper.authenticate(
                        activity = this@MainActivity,
                        onSuccess = { unlocked = true },
                        onFailure = { unlocked = false }
                    )
                } else if (!biometricEnabled) {
                    unlocked = true
                }
            }

            ZamanSazTheme(darkTheme = dark, dynamicColor = dynamic) {
                if (!unlocked) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(16.dp))
                            Text("Zurvan قفل است", style = MaterialTheme.typography.titleLarge)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = {
                                BiometricLockHelper.authenticate(this@MainActivity, onSuccess = { unlocked = true }, onFailure = {})
                            }) { Text("باز کردن با اثرانگشت / چهره") }
                        }
                    }
                } else {
                    ZamanSazRoot(vm = vm, musicVm = musicVm, videoVm = videoVm, vpnVm = vpnVm, officeVm = officeVm, navVm = navVm, initialTab = initialTab, incomingAudioUri = audioIncoming, onConsumedIncomingAudio = { pendingAudioUriState.value = null }, incomingOfficeUri = officeIncoming, onConsumedIncomingOffice = { pendingOfficeUriState.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractSharedText(intent)?.let { pendingSharedTextState.value = it }
        extractAudioViewUri(intent)?.let { pendingAudioUriState.value = it }
        extractOfficeViewUri(intent)?.let { pendingOfficeUriState.value = it }
    }

    private fun extractAudioViewUri(intent: Intent?): Uri? {
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            val type = intent.type.orEmpty()
            if (type.startsWith("audio/") || intent.data.toString().lowercase().let {
                    it.endsWith(".mp3") || it.endsWith(".flac") || it.endsWith(".m4a") || it.endsWith(".wav") || it.endsWith(".ogg") || it.endsWith(".opus")
                }) {
                return intent.data
            }
        }
        return null
    }

    private fun extractOfficeViewUri(intent: Intent?): Uri? {
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            val type = intent.type.orEmpty().lowercase()
            val u = intent.data.toString().lowercase()
            val isOfficeMime = type == "application/pdf" ||
                type.contains("wordprocessingml") ||
                type.contains("spreadsheetml") ||
                type.contains("presentationml") ||
                type == "text/csv" ||
                type == "text/markdown"
            val isOfficeExt = u.endsWith(".pdf") || u.endsWith(".docx") ||
                u.endsWith(".xlsx") || u.endsWith(".pptx") ||
                u.endsWith(".csv") || u.endsWith(".md")
            if (isOfficeMime || isOfficeExt) {
                return intent.data
            }
        }
        return null
    }

    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            return intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotBlank() }
        }
        return null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZamanSazRoot(
    vm: PlannerViewModel,
    musicVm: MusicViewModel,
    videoVm: VideoViewModel,
    vpnVm: VpnViewModel,
    officeVm: OfficeViewModel,
    navVm: NavigationViewModel,
    initialTab: Int = 0,
    incomingAudioUri: Uri? = null,
    onConsumedIncomingAudio: () -> Unit = {},
    incomingOfficeUri: Uri? = null,
    onConsumedIncomingOffice: () -> Unit = {}
) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(initialTab) }
    var mediaSubTab by remember { mutableIntStateOf(0) } // 0: Music (Sonic Ultra), 1: Video (Cinema Pro)
    var showFullScreenMusicPlayer by remember { mutableStateOf(false) }
    var showVpnScreen by remember { mutableStateOf(false) }
    var showOfficeScreen by remember { mutableStateOf(false) }
    var showNavScreen by remember { mutableStateOf(false) }
    val vpnRuntime by vpnVm.runtime.collectAsState()
    var showShutdown by remember { mutableStateOf(false) }
    var showGlobalSearch by remember { mutableStateOf(false) }
    val undoTask by vm.undoTask.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    val musicToast by musicVm.toastMsg.collectAsState()
    val musicPlayback by musicVm.playback.collectAsState()
    val miniPlayerDismissed by musicVm.miniPlayerDismissed.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    // Persian Voice-to-Task Capture (fa-IR)
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                vm.quickAddNaturalLanguage(spoken)
            }
        }
    }

    // SAF JSON Backup Export & Restore
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(vm.buildBackupJson().toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!raw.isNullOrBlank()) {
                    vm.restoreFromBackupJson(raw)
                }
            } catch (_: Exception) {
            }
        }
    }

    fun launchPersianVoiceCapture() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "کار خود را به فارسی بگویید (مثلاً: فردا ۱۷:۳۰ تماس با دکتر #شخصی)")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(incomingAudioUri) {
        incomingAudioUri?.let { uri ->
            musicVm.importDirectAudioUris(listOf(uri))
            tab = 4
            mediaSubTab = 0
            showFullScreenMusicPlayer = true
            onConsumedIncomingAudio()
        }
    }

    LaunchedEffect(incomingOfficeUri) {
        incomingOfficeUri?.let { uri ->
            officeVm.openUri(uri)
            showOfficeScreen = true
            onConsumedIncomingOffice()
        }
    }

    LaunchedEffect(statusMsg) {
        statusMsg?.let {
            val res = snackbarHostState.showSnackbar(
                message = it,
                actionLabel = if (undoTask != null) "بازگردانی" else null,
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                vm.undoLastTask()
            } else {
                vm.clearUndo()
            }
            vm.clearStatusMessage()
        }
    }

    LaunchedEffect(musicToast) {
        musicToast?.let {
            snackbarHostState.showSnackbar(it)
            musicVm.clearToast()
        }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Zurvan", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = {
                        tab = 4
                        mediaSubTab = 1
                    }) {
                        Icon(
                            Icons.Rounded.Movie,
                            contentDescription = "ویدیوپلیر سینمایی",
                            tint = if (tab == 4 && mediaSubTab == 1) TealNeon else MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showNavScreen = true }) {
                        Icon(
                            Icons.Rounded.Navigation,
                            contentDescription = "مسیریاب نشان زروان",
                            tint = if (showNavScreen) TealNeon else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { showOfficeScreen = true }) {
                        Icon(
                            Icons.Rounded.Description,
                            contentDescription = "آفیس زوروان",
                            tint = if (showOfficeScreen) TealNeon else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { showVpnScreen = true }) {
                        Icon(
                            Icons.Rounded.Shield,
                            contentDescription = "فیلترشکن زوروان",
                            tint = when (vpnRuntime.status) {
                                VpnStatus.CONNECTED -> EmeraldOk
                                VpnStatus.CONNECTING, VpnStatus.TESTING -> AmberWarm
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    IconButton(onClick = { showGlobalSearch = true }) {
                        Icon(Icons.Rounded.Search, contentDescription = "جستجوی سراسری")
                    }
                    IconButton(onClick = { launchPersianVoiceCapture() }) {
                        Icon(Icons.Rounded.Mic, contentDescription = "ثبت صوتی فارسی")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        bottomBar = {
            Column {
                val activeTrack = musicPlayback.currentTrack
                if (activeTrack != null && !miniPlayerDismissed && !showFullScreenMusicPlayer) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Surface(
                            color = TealDeep.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(activeTrack.uri) {
                                    var dragTotal = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { dragTotal = 0f },
                                        onDragEnd = {
                                            if (dragTotal < -90f) musicVm.nextTrack()
                                            else if (dragTotal > 90f) musicVm.prevTrack()
                                        },
                                        onHorizontalDrag = { _, dragAmount -> dragTotal += dragAmount }
                                    )
                                }
                                .clickable {
                                    tab = 4
                                    mediaSubTab = 0
                                    showFullScreenMusicPlayer = true
                                }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.GraphicEq, null, tint = TealNeon, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(activeTrack.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(activeTrack.artist, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { musicVm.togglePlayPause() }, modifier = Modifier.size(32.dp)) {
                                    Icon(if (musicPlayback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = TealNeon, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { musicVm.nextTrack() }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.SkipNext, "Next", tint = TealNeon, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { musicVm.dismissMiniPlayer() }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Close, "Close Mini Player", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }

                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    val items = listOf(
                        Triple("امروز", Icons.Rounded.WbSunny, 0),
                        Triple("تقویم", Icons.Rounded.CalendarMonth, 1),
                        Triple("ماتریس", Icons.Rounded.GridView, 2),
                        Triple("تمرکز", Icons.Rounded.Timer, 3),
                        Triple("رسانه", Icons.Rounded.PlayCircle, 4),
                        Triple("تعادل", Icons.Rounded.Tune, 5)
                    )
                    items.forEach { (label, icon, idx) ->
                        NavigationBarItem(
                            selected = tab == idx,
                            onClick = { tab = idx },
                            icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp)) },
                            label = { Text(label, fontSize = 10.sp, maxLines = 1) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> ClarityTodayScreen(
                    vm = vm,
                    onStartMicroFocus = { id -> vm.selectFocusMode(FocusMode.MICRO, id, autoStart = true); tab = 3 },
                    onStartFocus = { id -> vm.selectFocusMode(FocusMode.POMODORO, id, autoStart = false); tab = 3 },
                    onOpenShutdown = { showShutdown = true }
                )
                1 -> CalendarScreen(vm = vm)
                2 -> MatrixWoopScreen(
                    vm = vm,
                    onVoiceCapture = { launchPersianVoiceCapture() }
                )
                3 -> FocusScreen(vm)
                4 -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(Modifier.fillMaxSize()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                                .height(32.dp)
                        ) {
                            Row(Modifier.fillMaxSize().padding(2.dp)) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (mediaSubTab == 0) TealDeep.copy(alpha = 0.65f) else androidx.compose.ui.graphics.Color.Transparent)
                                        .clickable { mediaSubTab = 0 },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "🎧 Music",
                                        fontSize = 12.sp,
                                        fontWeight = if (mediaSubTab == 0) FontWeight.Bold else FontWeight.Medium,
                                        color = if (mediaSubTab == 0) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (mediaSubTab == 1) TealDeep.copy(alpha = 0.65f) else androidx.compose.ui.graphics.Color.Transparent)
                                        .clickable { mediaSubTab = 1 },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "🎬 Video",
                                        fontSize = 12.sp,
                                        fontWeight = if (mediaSubTab == 1) FontWeight.Bold else FontWeight.Medium,
                                        color = if (mediaSubTab == 1) TealNeon else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            if (mediaSubTab == 0) {
                                MusicScreen(musicVm = musicVm, onOpenFullScreenPlayer = { showFullScreenMusicPlayer = true })
                            } else {
                                VideoLibraryScreen(videoVm = videoVm)
                            }
                        }
                    }
                }
                5 -> AnalyticsAndSettingsScreen(
                    vm = vm,
                    onExportBackup = { exportBackupLauncher.launch("zurvan_backup.json") },
                    onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "text/plain")) }
                )
            }
        }
    }

    if (showFullScreenMusicPlayer) {
        ZurvanFullScreenMusicPlayer(
            musicVm = musicVm,
            onCloseToLibrary = {
                showFullScreenMusicPlayer = false
                tab = 4
                mediaSubTab = 0
            },
            onJumpToMusicSubTab = { targetTab ->
                showFullScreenMusicPlayer = false
                tab = 4
                mediaSubTab = 0
                musicVm.requestSubTab(targetTab)
            }
        )
    }

    if (showVpnScreen) {
        ZurvanVpnFullScreen(
            vpnVm = vpnVm,
            onClose = { showVpnScreen = false }
        )
    }

    if (showOfficeScreen) {
        ZurvanOfficeFullScreen(
            officeVm = officeVm,
            onClose = { showOfficeScreen = false }
        )
    }

    if (showNavScreen) {
        ZurvanNavigationFullScreen(
            navVm = navVm,
            onClose = { showNavScreen = false }
        )
    }
    }

    // ═══ ENHANCED EVENING SHUTDOWN RITUAL (Today Stats + Rollover + Tomorrow Top 3 MIT Picker) ═══
    if (showShutdown) {
        val allTasks by vm.tasks.collectAsState()
        val todayKey = remember { JalaliDate.today().key() }
        val todayList = allTasks.filter { !it.isInbox && (it.scheduledDateJalali == todayKey || it.scheduledDateJalali.isBlank()) }
        val doneToday = todayList.count { it.completed }
        val unfinishedToday = todayList.filter { !it.completed }
        val pctToday = if (todayList.isNotEmpty()) (doneToday * 100) / todayList.size else 0

        var win by remember { mutableStateOf("") }
        var forgiveness by remember { mutableStateOf("") }
        var lesson by remember { mutableStateOf("") }
        var rating by remember { mutableFloatStateOf(4f) }
        var rollover by remember { mutableStateOf(true) }
        var tomorrowMits by remember { mutableStateOf<Set<Long>>(emptySet()) }

        AlertDialog(
            onDismissRequest = { showShutdown = false },
            title = { Text("🌙 مراسم پایان روز و آماده‌سازی فردا") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(12.dp), color = TealDeep.copy(alpha = 0.22f), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "📊 خلاصه امروز: ${JalaliDate.toPersianDigits(doneToday)} از ${JalaliDate.toPersianDigits(todayList.size)} کار (${JalaliDate.toPersianDigits(pctToday)}٪)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = EmeraldOk
                            )
                            Text(
                                "${JalaliDate.toPersianDigits(unfinishedToday.size)} کار ناتمام باقی مانده است.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (unfinishedToday.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(checked = rollover, onCheckedChange = { rollover = it })
                            Text("انتقال خودکار کارهای ناتمام امروز به فردا", fontSize = 12.sp)
                        }
                        Text("🎯 قفل کردن حداکثر ۳ کار اصلی فردا (MIT):", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AmberWarm)
                        unfinishedToday.take(6).forEach { ut ->
                            val picked = tomorrowMits.contains(ut.id)
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    tomorrowMits = if (picked) tomorrowMits - ut.id
                                    else if (tomorrowMits.size < 3) tomorrowMits + ut.id else tomorrowMits
                                }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (picked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    null,
                                    tint = if (picked) AmberWarm else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(ut.title, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    OutlinedTextField(value = win, onValueChange = { win = it }, label = { Text("پیروزی امروز") }, singleLine = true)
                    OutlinedTextField(value = forgiveness, onValueChange = { forgiveness = it }, label = { Text("جمله خودبخشودگی (Wohl 2010)") }, singleLine = true)
                    OutlinedTextField(value = lesson, onValueChange = { lesson = it }, label = { Text("یک اصلاح کوچک برای فردا") }, singleLine = true)
                    Text("امتیاز روز: ${JalaliDate.toPersianDigits(rating.toInt())} از ۵", fontSize = 11.sp)
                    Slider(value = rating, onValueChange = { rating = it }, valueRange = 1f..5f, steps = 3)
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.completeShutdownRitual(
                        rating = rating.toInt(),
                        win = win.ifBlank { "پایان منظم روز" },
                        forgiveness = forgiveness,
                        lesson = lesson,
                        rolloverUnfinished = rollover,
                        tomorrowMitIds = tomorrowMits
                    )
                    showShutdown = false
                }) { Text("ثبت و بستن روز") }
            },
            dismissButton = {
                TextButton(onClick = { showShutdown = false }) { Text("انصراف") }
            }
        )
    }

    if (showGlobalSearch) {
        var q by remember { mutableStateOf("") }
        val allTasks by vm.tasks.collectAsState()
        val allProjects by vm.projects.collectAsState()
        val allHabits by vm.habits.collectAsState()
        val trimmed = q.trim()
        val matchedTasks = if (trimmed.isBlank()) allTasks.take(6) else allTasks.filter {
            it.title.contains(trimmed, true) || it.notes.contains(trimmed, true) || it.tags.contains(trimmed, true)
        }.take(12)
        val matchedProjects = if (trimmed.isBlank()) emptyList() else allProjects.filter {
            it.name.contains(trimmed, true) || it.notes.contains(trimmed, true)
        }
        val matchedHabits = if (trimmed.isBlank()) emptyList() else allHabits.filter {
            it.title.contains(trimmed, true)
        }
        AlertDialog(
            onDismissRequest = { showGlobalSearch = false },
            title = { Text("🔍 جستجوی سراسری Zurvan") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = { Text("جستجو در کارها، یادداشت‌ها، #تگ‌ها، پروژه‌ها...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (matchedProjects.isNotEmpty()) {
                        Text("📁 پروژه‌ها:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealNeon)
                        matchedProjects.forEach { p ->
                            Text("• ${p.name}", fontSize = 12.sp)
                        }
                    }
                    if (matchedTasks.isNotEmpty()) {
                        Text("✅ کارها:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealNeon)
                        matchedTasks.forEach { t ->
                            Row(
                                Modifier.fillMaxWidth().clickable { vm.toggleTaskComplete(t) }.padding(vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(if (t.completed) "☑ " else "○ ", color = TealNeon, fontWeight = FontWeight.Bold)
                                Column(Modifier.weight(1f)) {
                                    Text(t.title, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (t.tags.isNotBlank()) Text(t.tags, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (matchedHabits.isNotEmpty()) {
                        Text("🔥 عادت‌ها:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealNeon)
                        matchedHabits.forEach { h -> Text("• ${h.title}", fontSize = 12.sp) }
                    }
                    if (trimmed.isNotBlank() && matchedTasks.isEmpty() && matchedProjects.isEmpty() && matchedHabits.isEmpty()) {
                        Text("موردی یافت نشد.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGlobalSearch = false }) { Text("بستن") } }
        )
    }
}
