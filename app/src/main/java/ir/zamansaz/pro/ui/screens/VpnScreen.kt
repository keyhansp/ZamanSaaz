package ir.zamansaz.pro.ui.screens

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.EmeraldOk
import ir.zamansaz.pro.ui.theme.RoseAlert
import ir.zamansaz.pro.ui.theme.TealDeep
import ir.zamansaz.pro.ui.theme.TealNeon
import ir.zamansaz.pro.vpn.*
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZurvanVpnFullScreen(
    vpnVm: VpnViewModel,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val servers by vpnVm.servers.collectAsState()
    val subscriptions by vpnVm.subscriptions.collectAsState()
    val selectedId by vpnVm.selectedServerId.collectAsState()
    val settings by vpnVm.settings.collectAsState()
    val runtime by vpnVm.runtime.collectAsState()
    val isPinging by vpnVm.isPinging.collectAsState()
    val isTesting204 by vpnVm.isTesting204.collectAsState()
    val toastMsg by vpnVm.toastMsg.collectAsState()
    val installedApps by vpnVm.installedApps.collectAsState()

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showAddDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showSplitTunnelDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<VpnServerConfig?>(null) }
    var qrServer by remember { mutableStateOf<VpnServerConfig?>(null) }

    val qrImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) vpnVm.importFromQrImage(uri)
    }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    var vpnSectionTab by remember { mutableIntStateOf(0) } // 0=sing-box VPN, 1=SlipNet, 2=DNS Scanner
    var slipNetQrPayload by remember { mutableStateOf<Pair<String, String>?>(null) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        vpnVm.onVpnPermissionResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            snackbarHostState.showSnackbar(it, duration = SnackbarDuration.Short)
            vpnVm.clearToast()
        }
    }

    LaunchedEffect(runtime.status, runtime.connectedSinceMs) {
        if (runtime.status == VpnStatus.CONNECTED && runtime.connectedSinceMs > 0L) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - runtime.connectedSinceMs) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val isConnected = runtime.status == VpnStatus.CONNECTED
    val isBusy = runtime.status == VpnStatus.CONNECTING || runtime.status == VpnStatus.TESTING
    val accentColor = when (runtime.status) {
        VpnStatus.CONNECTED -> EmeraldOk
        VpnStatus.CONNECTING, VpnStatus.TESTING -> AmberWarm
        VpnStatus.ERROR -> RoseAlert
        VpnStatus.DISCONNECTED -> TealNeon
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color(0xFF070C14),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("فیلترشکن زوروان پرو", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Color.White)
                        Text(
                            "sing-box 1.13.14 Ultra • SlipNet DNS Tunnel • DNS Scanner",
                            fontSize = 10.sp,
                            color = TealNeon.copy(alpha = 0.85f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.ArrowForward, contentDescription = "بازگشت", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = { showLogsDialog = true }) {
                        Icon(Icons.Rounded.Terminal, contentDescription = "لاگ و عیب‌یابی", tint = Color(0xFFB8C7DC))
                    }
                    IconButton(onClick = {
                        vpnVm.loadInstalledApps()
                        showSplitTunnelDialog = true
                    }) {
                        Icon(Icons.Rounded.CallSplit, contentDescription = "استثنا کردن برنامه‌ها", tint = Color(0xFFB8C7DC))
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Rounded.Tune, contentDescription = "تنظیمات پرو", tint = Color(0xFFB8C7DC))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0A111D))
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(
                selectedTabIndex = vpnSectionTab,
                containerColor = Color(0xFF0A111D),
                contentColor = TealNeon
            ) {
                Tab(
                    selected = vpnSectionTab == 0,
                    onClick = { vpnSectionTab = 0 },
                    text = { Text("فیلترشکن", fontSize = 12.sp, fontWeight = if (vpnSectionTab == 0) FontWeight.Bold else FontWeight.Normal) }
                )
                Tab(
                    selected = vpnSectionTab == 1,
                    onClick = { vpnSectionTab = 1 },
                    text = { Text("اسلیپ‌نت", fontSize = 12.sp, fontWeight = if (vpnSectionTab == 1) FontWeight.Bold else FontWeight.Normal) }
                )
                Tab(
                    selected = vpnSectionTab == 2,
                    onClick = { vpnSectionTab = 2 },
                    text = { Text("اسکنر DNS", fontSize = 12.sp, fontWeight = if (vpnSectionTab == 2) FontWeight.Bold else FontWeight.Normal) }
                )
            }

            when (vpnSectionTab) {
                1 -> SlipNetProfilesTab(
                    vpnVm = vpnVm,
                    runtime = runtime,
                    onRequestVpnPermission = { prep -> vpnPermissionLauncher.launch(prep) },
                    onShowQrText = { title, uri -> slipNetQrPayload = title to uri }
                )
                2 -> SlipNetDnsScannerTab(vpnVm = vpnVm)
                else -> LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp)
        ) {
            // 1. Main Power Card + Live Speed & Real 204 Probe
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xFF0F1827),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(accentColor.copy(alpha = 0.14f), Color.Transparent)
                                )
                            )
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.16f))
                                .clickable {
                                    if (isConnected || isBusy) {
                                        vpnVm.disconnect()
                                    } else {
                                        val prep = vpnVm.prepareConnectSelected()
                                        if (prep != null) vpnPermissionLauncher.launch(prep)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(accentColor.copy(alpha = 0.28f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(34.dp),
                                        color = accentColor,
                                        strokeWidth = 3.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.PowerSettingsNew,
                                        contentDescription = "اتصال / قطع",
                                        tint = Color.White,
                                        modifier = Modifier.size(38.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Text(
                            text = runtime.status.persianLabel,
                            color = accentColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )

                        val subtitleText = when {
                            isConnected -> {
                                val h = elapsedSeconds / 3600
                                val m = (elapsedSeconds % 3600) / 60
                                val s = elapsedSeconds % 60
                                val dur = String.format("%02d:%02d:%02d", h, m, s)
                                val poolTag = if (runtime.failoverPoolSize >= 2) " • Auto-Failover (${runtime.failoverPoolSize})" else ""
                                "${runtime.activeServerName}$poolTag • $dur"
                            }
                            !runtime.errorMessage.isNullOrBlank() -> runtime.errorMessage!!
                            else -> {
                                val selected = servers.firstOrNull { it.id == selectedId }
                                if (settings.dnsttEnabled && settings.dnsttDomain.isNotBlank()) {
                                    "حالت DNSTT فعال: 127.0.0.1:10808"
                                } else if (selected != null) {
                                    "سرور انتخابی: ${selected.name}"
                                } else {
                                    "سروری انتخاب نشده — لینک اضافه کنید"
                                }
                            }
                        }
                        Text(
                            text = subtitleText,
                            color = Color(0xFFB5C4D8),
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        // Active Feature Badges
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (settings.autoFailoverEnabled) MiniBadge("Failover", TealNeon)
                            if (settings.enableGeoIrRuleSets && settings.bypassIrDomains) MiniBadge("Geo-IR", EmeraldOk)
                            if (settings.enableTlsFragment) MiniBadge("Fragment", AmberWarm)
                            if (settings.enableMux) MiniBadge("Mux", Color(0xFF90CAF9))
                            if (settings.enableAdBlock) MiniBadge("AdBlock", RoseAlert)
                        }

                        // Live Speed, Total Traffic & Real HTTP 204 Probe Strip (visible when connected)
                        if (isConnected) {
                            Spacer(Modifier.height(12.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF0A1220),
                                border = BorderStroke(1.dp, EmeraldOk.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        SpeedMetric("↓ دانلود", formatSpeedHuman(runtime.downloadSpeedBps), EmeraldOk)
                                        SpeedMetric("↑ آپلود", formatSpeedHuman(runtime.uploadSpeedBps), TealNeon)
                                        SpeedMetric(
                                            if (runtime.usingCoreStats) "اتصالات (${runtime.activeConnections})" else "مصرف جلسه",
                                            formatBytesHuman(runtime.totalDownloadBytes + runtime.totalUploadBytes),
                                            Color(0xFFB8C7DC)
                                        )
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        val delayText = when {
                                            isTesting204 -> "در حال تست واقعی 204..."
                                            runtime.realDelayMs in 1 until Int.MAX_VALUE -> "تاخیر واقعی تونل (204): ${runtime.realDelayMs} ms"
                                            runtime.realDelayMs == Int.MAX_VALUE -> "تست 204 ناموفق (سرور پاسخ نداد)"
                                            else -> "تست واقعی عبور اینترنت (HTTP 204)"
                                        }
                                        Text(
                                            delayText,
                                            fontSize = 11.sp,
                                            color = if (runtime.realDelayMs in 1 until Int.MAX_VALUE) EmeraldOk else Color(0xFF9AAEC8),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (runtime.failoverPoolSize >= 2) {
                                                OutlinedButton(
                                                    onClick = { vpnVm.triggerCoreUrlTest() },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.height(30.dp)
                                                ) {
                                                    Text("CoreTest", fontSize = 10.sp, color = TealNeon)
                                                }
                                            }
                                            FilledTonalButton(
                                                onClick = { vpnVm.testActiveTunnel204() },
                                                enabled = !isTesting204,
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.height(30.dp)
                                            ) {
                                                Text("تست 204", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Quick Action Row: Auto-Connect Online + Smart TLS/TCP Ping
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val prep = vpnVm.prepareAutoConnectOnline()
                                    if (prep != null) vpnPermissionLauncher.launch(prep)
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = TealDeep)
                            ) {
                                Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("اتصال خودکار", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { vpnVm.pingAllAndSelectFastest() },
                                enabled = !isPinging && servers.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.5f))
                            ) {
                                if (isPinging) {
                                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = TealNeon)
                                } else {
                                    Icon(Icons.Rounded.Speed, null, tint = TealNeon, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(5.dp))
                                Text("تست TLS/TCP", fontSize = 12.sp, color = TealNeon)
                            }
                        }
                    }
                }
            }

            // 2. Import Row (Clipboard + Manual/Subscription)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clipText = clipboard.getText()?.text.orEmpty().trim()
                            if (clipText.startsWith("http", ignoreCase = true)) {
                                vpnVm.importFromSubscriptionUrl(clipText)
                            } else if (clipText.isNotBlank()) {
                                vpnVm.importFromText(clipText)
                            } else {
                                showAddDialog = true
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("افزودن از کلیپ‌بورد", fontSize = 12.sp)
                    }
                    FilledTonalButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AddLink, null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("لینک / ساب", fontSize = 11.5.sp)
                    }
                    FilledTonalButton(
                        onClick = { qrImageLauncher.launch("image/*") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, "اسکن QR از گالری", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // 3. Subscription Quota & Expiry Cards (if any subscriptions exist)
            if (subscriptions.isNotEmpty()) {
                item {
                    Text(
                        "سابسکریپشن‌ها (${subscriptions.size})",
                        color = TealNeon,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                items(subscriptions, key = { it.id }) { sub ->
                    SubscriptionCard(
                        sub = sub,
                        onRefresh = { vpnVm.refreshSubscription(sub.id) },
                        onDelete = { vpnVm.deleteSubscription(sub.id) }
                    )
                }
            }

            // 4. Server List Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "سرورها (${servers.size})",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    if (servers.isNotEmpty()) {
                        TextButton(onClick = { vpnVm.clearAllServers() }) {
                            Text("پاک کردن همه", color = RoseAlert, fontSize = 11.sp)
                        }
                    }
                }
            }

            if (servers.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF0E1624),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Shield, null, tint = TealNeon.copy(alpha = 0.6f), modifier = Modifier.size(36.dp))
                            Text("هنوز سروری اضافه نشده است", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(
                                "پشتیبانی کامل از VLESS (Reality/TLS/WS/gRPC)، VMess، Trojan، Shadowsocks، Hysteria2، TUIC، WireGuard و سابسکریپشن.",
                                color = Color(0xFF9AAEC8),
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            } else {
                items(servers, key = { it.id }) { srv ->
                    val isSelected = srv.id == selectedId
                    val isActiveRunning = isConnected && runtime.activeServerId == srv.id
                    val pingColor = when {
                        srv.pingMs in 1..250 -> EmeraldOk
                        srv.pingMs in 251..650 -> AmberWarm
                        srv.pingMs == Int.MAX_VALUE -> RoseAlert
                        else -> Color(0xFF8C9EB5)
                    }
                    val pingLabel = when {
                        srv.pingMs in 1 until Int.MAX_VALUE -> "${srv.pingMs} ms"
                        srv.pingMs == Int.MAX_VALUE -> "تایم‌اوت"
                        else -> "تست‌نشده"
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) TealDeep.copy(alpha = 0.34f) else Color(0xFF0F1827),
                        border = BorderStroke(
                            1.dp,
                            when {
                                isActiveRunning -> EmeraldOk
                                isSelected -> TealNeon.copy(alpha = 0.7f)
                                else -> Color.White.copy(alpha = 0.08f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vpnVm.selectServer(srv.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    srv.name,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "${srv.protocol.label} • ${srv.security.uppercase()} • ${srv.network.uppercase()} • ${srv.server}:${srv.port}",
                                    color = Color(0xFF93A6BE),
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                pingLabel,
                                color = pingColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(
                                onClick = { editingServer = srv },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, "ویرایش", tint = TealNeon, modifier = Modifier.size(16.dp))
                            }
                            if (srv.rawUri.isNotBlank()) {
                                IconButton(
                                    onClick = { qrServer = srv },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.QrCode, "QR کد", tint = Color(0xFFB5C4D8), modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(
                                onClick = { vpnVm.deleteServer(srv.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, "حذف", tint = Color(0xFF8C9EB5), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
            }
        }
    }

    // SlipNet QR Code Export Dialog
    slipNetQrPayload?.let { (qrTitle, qrUri) ->
        val bmp = remember(qrUri) { VpnQrHelper.generateQrBitmap(qrUri, 640) }
        AlertDialog(
            onDismissRequest = { slipNetQrPayload = null },
            title = { Text("QR کد اسلیپ‌نت • $qrTitle", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (bmp != null) {
                        androidx.compose.foundation.Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "SlipNet QR",
                            modifier = Modifier.size(230.dp)
                        )
                    }
                    Text(qrUri, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 10.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { slipNetQrPayload = null }) { Text("بستن") }
            }
        )
    }

    // Add Link / Subscription Dialog
    if (showAddDialog) {
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("افزودن کانفیگ یا سابسکریپشن") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "لینک‌های vless://، vmess://، trojan://، ss://، hy2://، tuic://، wg://، متن Base64 یا آدرس https:// سابسکریپشن را وارد کنید:",
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        minLines = 4,
                        maxLines = 8,
                        placeholder = { Text("vless://... یا hy2://... یا https://...", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = input.trim()
                    if (trimmed.startsWith("http", ignoreCase = true) && !trimmed.contains("\n")) {
                        vpnVm.importFromSubscriptionUrl(trimmed)
                    } else {
                        vpnVm.importFromText(trimmed)
                    }
                    showAddDialog = false
                }) { Text("افزودن") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("انصراف") }
            }
        )
    }

    // Pro Settings Dialog (Auto-Connect URL, Failover, TLS Fragment, Mux, Geo-IR, AdBlock, DNSTT)
    if (showSettingsDialog) {
        var autoUrl by remember { mutableStateOf(settings.autoConnectUrl) }
        var bypassIran by remember { mutableStateOf(settings.bypassIranApps) }
        var bypassIrDomains by remember { mutableStateOf(settings.bypassIrDomains) }
        var autoFailover by remember { mutableStateOf(settings.autoFailoverEnabled) }
        var tlsFragment by remember { mutableStateOf(settings.enableTlsFragment) }
        var enableMux by remember { mutableStateOf(settings.enableMux) }
        var enableGeoIr by remember { mutableStateOf(settings.enableGeoIrRuleSets) }
        var enableAdBlock by remember { mutableStateOf(settings.enableAdBlock) }
        var autoBoot by remember { mutableStateOf(settings.autoConnectOnBoot) }
        var dnsttEnabled by remember { mutableStateOf(settings.dnsttEnabled) }
        var dnsttResolver by remember { mutableStateOf(settings.dnsttResolver) }
        var dnsttDomain by remember { mutableStateOf(settings.dnsttDomain) }
        var dnsttPubKey by remember { mutableStateOf(settings.dnsttPubKey) }

        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("تنظیمات حرفه‌ای فیلترشکن") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("لینک اتصال خودکار آنلاین (Gist / jsDelivr / ساب)", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealNeon)
                    OutlinedTextField(
                        value = autoUrl,
                        onValueChange = { autoUrl = it },
                        singleLine = true,
                        placeholder = { Text("https://gist.githubusercontent.com/...", fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("ضدفیلترینگ و پایداری (sing-box 1.13.14)", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealNeon)
                    SettingSwitchRow("سوییچ خودکار هنگام افت سرور (urltest Failover)", autoFailover) { autoFailover = it }
                    SettingSwitchRow("فعال‌سازی TLS Fragment (عبور از فیلتر SNI)", tlsFragment) { tlsFragment = it }
                    SettingSwitchRow("فعال‌سازی Multiplex (h2mux برای کاهش تاخیر)", enableMux) { enableMux = it }

                    Text("مسیریابی هوشمند و Split Tunneling", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TealNeon)
                    SettingSwitchRow("استثنا کردن برنامه‌های ایرانی", bypassIran) { bypassIran = it }
                    SettingSwitchRow("عبور مستقیم دامنه‌های .ir و بانک‌ها", bypassIrDomains) { bypassIrDomains = it }
                    SettingSwitchRow("قوانین هوشمند GeoSite-IR و GeoIP-IR (.srs)", enableGeoIr) { enableGeoIr = it }
                    SettingSwitchRow("مسدودساز تبلیغات داخلی (Ad-Block .srs)", enableAdBlock) { enableAdBlock = it }
                    SettingSwitchRow("اتصال خودکار پس از ری‌استارت گوشی", autoBoot) { autoBoot = it }
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Security, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تنظیمات Always-On و Kill Switch اندروید", fontSize = 11.sp)
                    }

                    Text("حالت اضطراری SlipNet / dnstt-client (اختیاری)", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = AmberWarm)
                    SettingSwitchRow("اجرای libdnstt.so روی 127.0.0.1:10808", dnsttEnabled) { dnsttEnabled = it }
                    if (dnsttEnabled) {
                        OutlinedTextField(value = dnsttResolver, onValueChange = { dnsttResolver = it }, label = { Text("DNS Resolver (UDP)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = dnsttDomain, onValueChange = { dnsttDomain = it }, label = { Text("Tunnel Domain") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = dnsttPubKey, onValueChange = { dnsttPubKey = it }, label = { Text("Server Public Key (Hex)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vpnVm.updateSettings {
                        it.copy(
                            autoConnectUrl = autoUrl.trim(),
                            bypassIranApps = bypassIran,
                            bypassIrDomains = bypassIrDomains,
                            autoFailoverEnabled = autoFailover,
                            enableTlsFragment = tlsFragment,
                            enableMux = enableMux,
                            enableGeoIrRuleSets = enableGeoIr,
                            enableAdBlock = enableAdBlock,
                            autoConnectOnBoot = autoBoot,
                            dnsttEnabled = dnsttEnabled,
                            dnsttResolver = dnsttResolver.trim().ifBlank { "8.8.8.8:53" },
                            dnsttDomain = dnsttDomain.trim(),
                            dnsttPubKey = dnsttPubKey.trim()
                        )
                    }
                    showSettingsDialog = false
                }) { Text("ذخیره") }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("بستن") }
            }
        )
    }

    // Split Tunneling (Per-App Bypass) Dialog
    if (showSplitTunnelDialog) {
        var search by remember { mutableStateOf("") }
        val filtered = remember(installedApps, search) {
            val q = search.trim()
            if (q.isEmpty()) installedApps
            else installedApps.filter { it.label.contains(q, true) || it.packageName.contains(q, true) }
        }
        AlertDialog(
            onDismissRequest = { showSplitTunnelDialog = false },
            title = { Text("استثنا کردن برنامه‌ها (Split Tunneling)") },
            text = {
                Column(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("جستجوی برنامه...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "تیک‌خورده‌ها مستقیم و بدون فیلترشکن وصل می‌شوند (${settings.bypassedPackages.size} برنامه):",
                        fontSize = 11.sp,
                        color = TealNeon
                    )
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(filtered, key = { it.packageName }) { app ->
                            val checked = settings.bypassedPackages.contains(app.packageName)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { vpnVm.toggleBypassPackage(app.packageName) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = { vpnVm.toggleBypassPackage(app.packageName) })
                                Column(Modifier.weight(1f)) {
                                    Text(app.label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(app.packageName, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSplitTunnelDialog = false }) { Text("تایید") }
            },
            dismissButton = {
                TextButton(onClick = { vpnVm.resetIranBypassDefaults() }) { Text("پیش‌فرض ایران") }
            }
        )
    }

    // Live Logs & Persian Diagnostics Dialog
    if (showLogsDialog) {
        val lastErrorLine = runtime.logs.lastOrNull { it.contains("error", true) || it.contains("✗") || it.contains("timeout", true) }
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            title = { Text("لاگ و عیب‌یابی هسته sing-box") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!runtime.errorMessage.isNullOrBlank() || lastErrorLine != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = RoseAlert.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, RoseAlert.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "💡 تشخیص سریع: " + (runtime.errorMessage ?: diagnoseVpnErrorPersian(lastErrorLine.orEmpty())),
                                fontSize = 11.5.sp,
                                color = Color(0xFFFFCDD2),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    if (runtime.logs.isEmpty()) {
                        Text("هنوز لاگی ثبت نشده است.", fontSize = 12.sp)
                    } else {
                        runtime.logs.forEach { line ->
                            Text(
                                text = line,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = when {
                                    line.startsWith("✗") || line.contains("error", true) -> RoseAlert
                                    line.startsWith("✓") || line.startsWith("★") -> EmeraldOk
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogsDialog = false }) { Text("بستن") }
            }
        )
    }

    // Per-Server Manual Editor Dialog (Clean Cloudflare IP / SNI / Port / Path / Reality / Copy / Duplicate)
    editingServer?.let { srv ->
        var name by remember(srv.id) { mutableStateOf(srv.name) }
        var host by remember(srv.id) { mutableStateOf(srv.server) }
        var port by remember(srv.id) { mutableStateOf(srv.port.toString()) }
        var secret by remember(srv.id) { mutableStateOf(srv.uuidOrPassword) }
        var sni by remember(srv.id) { mutableStateOf(srv.sni) }
        var wsHost by remember(srv.id) { mutableStateOf(srv.host) }
        var path by remember(srv.id) { mutableStateOf(srv.path) }
        var pbk by remember(srv.id) { mutableStateOf(srv.realityPublicKey) }
        var sid by remember(srv.id) { mutableStateOf(srv.realityShortId) }
        var insecure by remember(srv.id) { mutableStateOf(srv.insecure) }

        AlertDialog(
            onDismissRequest = { editingServer = null },
            title = { Text("ویرایش سرور (${srv.protocol.label})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("نام سرور") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("آدرس سرور / IP تمیز کلودفلر") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = port, onValueChange = { port = it.filter { ch -> ch.isDigit() } }, label = { Text("پورت") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = secret, onValueChange = { secret = it }, label = { Text("UUID / Password / Key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sni, onValueChange = { sni = it }, label = { Text("SNI") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = wsHost, onValueChange = { wsHost = it }, label = { Text("WS / HTTP Host") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Path / ServiceName") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (srv.security.equals("reality", ignoreCase = true) || pbk.isNotBlank()) {
                        OutlinedTextField(value = pbk, onValueChange = { pbk = it }, label = { Text("Reality Public Key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = sid, onValueChange = { sid = it }, label = { Text("Reality Short ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    SettingSwitchRow("Allow Insecure (رد کردن خطای گواهی TLS)", insecure) { insecure = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (srv.rawUri.isNotBlank()) {
                            OutlinedButton(
                                onClick = { clipboard.setText(AnnotatedString(srv.rawUri)) },
                                modifier = Modifier.weight(1f)
                            ) { Text("کپی لینک", fontSize = 11.sp) }
                        }
                        OutlinedButton(
                            onClick = {
                                vpnVm.duplicateServer(srv.id)
                                editingServer = null
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("کپی سرور", fontSize = 11.sp) }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsedPort = port.toIntOrNull()?.coerceIn(1, 65535) ?: srv.port
                    vpnVm.updateServer(
                        srv.copy(
                            name = name.trim().ifBlank { srv.name },
                            server = host.trim().ifBlank { srv.server },
                            port = parsedPort,
                            uuidOrPassword = secret.trim(),
                            sni = sni.trim(),
                            host = wsHost.trim(),
                            path = path.trim(),
                            realityPublicKey = pbk.trim(),
                            realityShortId = sid.trim(),
                            insecure = insecure
                        )
                    )
                    editingServer = null
                }) { Text("ذخیره تغییرات") }
            },
            dismissButton = {
                TextButton(onClick = { editingServer = null }) { Text("انصراف") }
            }
        )
    }

    // QR Code Share Dialog
    qrServer?.let { srv ->
        val bmp = remember(srv.rawUri) { VpnQrHelper.generateQrBitmap(srv.rawUri, 640) }
        AlertDialog(
            onDismissRequest = { qrServer = null },
            title = { Text("QR کد: ${srv.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (bmp != null) {
                        Surface(shape = RoundedCornerShape(12.dp), color = Color.White, modifier = Modifier.padding(4.dp)) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "QR Code",
                                modifier = Modifier.size(230.dp).padding(8.dp)
                            )
                        }
                    } else {
                        Text("ساخت QR کد برای این سرور ممکن نیست.", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { clipboard.setText(AnnotatedString(srv.rawUri)) }) {
                        Text("کپی لینک سرور در کلیپ‌بورد", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { qrServer = null }) { Text("بستن") }
            }
        )
    }
}

@Composable
private fun MiniBadge(label: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SpeedMetric(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 10.sp, color = Color(0xFF8EA3BC))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
    ) {
        Text(label, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SubscriptionCard(
    sub: VpnSubscription,
    onRefresh: () -> Unit,
    onDelete: () -> Unit
) {
    val progress = if (sub.totalBytes > 0L) {
        (sub.usedBytes.toFloat() / sub.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val daysLeft = if (sub.expireEpochSec > 0L) {
        ((sub.expireEpochSec - (System.currentTimeMillis() / 1000L)) / 86400L)
    } else null

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF0F1A2B),
        border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(sub.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = buildList {
                        add("${sub.serverCount} سرور")
                        if (sub.totalBytes > 0L) {
                            add("باقی‌مانده: ${formatBytesHuman(sub.remainingBytes)} از ${formatBytesHuman(sub.totalBytes)}")
                        }
                        if (daysLeft != null) {
                            add(if (daysLeft >= 0) "$daysLeft روز مانده" else "منقضی شده")
                        }
                    }.joinToString(" • ")
                    Text(meta, color = Color(0xFF9BB0C9), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Refresh, "بروزرسانی", tint = TealNeon, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, "حذف", tint = RoseAlert, modifier = Modifier.size(18.dp))
                }
            }
            if (sub.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = if (progress > 0.85f) RoseAlert else TealNeon,
                    trackColor = Color.White.copy(alpha = 0.1f)
                )
            }
        }
    }
}
