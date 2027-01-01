package ir.zamansaz.pro.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.EmeraldOk
import ir.zamansaz.pro.ui.theme.RoseAlert
import ir.zamansaz.pro.ui.theme.TealNeon
import ir.zamansaz.pro.vpn.VpnRuntimeSnapshot
import ir.zamansaz.pro.vpn.VpnStatus
import ir.zamansaz.pro.vpn.VpnViewModel
import ir.zamansaz.pro.vpn.slipnet.*

@Composable
fun SlipNetProfilesTab(
    vpnVm: VpnViewModel,
    runtime: VpnRuntimeSnapshot,
    onRequestVpnPermission: (Intent) -> Unit,
    onShowQrText: (String, String) -> Unit
) {
    val profiles by vpnVm.slipNetProfiles.collectAsState()
    val selectedId by vpnVm.selectedSlipNetId.collectAsState()
    val chains by vpnVm.slipNetChains.collectAsState()
    val settings by vpnVm.settings.collectAsState()
    val slipSettings by vpnVm.slipNetSettings.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val engines = remember { vpnVm.getBundledSlipNetEngines() }
    val lanIp = remember(settings.allowLanProxy) { vpnVm.getLocalLanIpAddress() }

    var showImportDialog by remember { mutableStateOf(false) }
    var showLiveQrScanner by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<SlipNetProfile?>(null) }
    var encryptExportProfile by remember { mutableStateOf<SlipNetProfile?>(null) }
    var showCreateNew by remember { mutableStateOf(false) }
    var showChainDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    val isConnected = runtime.status == VpnStatus.CONNECTED
    val isBusy = runtime.status == VpnStatus.CONNECTING || runtime.status == VpnStatus.TESTING

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp)
    ) {
        // ─── Engine Status + Quick Actions Header ───
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0F1827),
                border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("اسلیپ‌نت مکس (کامل‌ترین نسخه ضدقطعی)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "۱۶ پروتکل • نگهبان خودکار • هات‌اسپات LAN • دوربین QR",
                                color = TealNeon.copy(alpha = 0.85f),
                                fontSize = 10.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = { showSettingsDialog = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Settings, contentDescription = "تنظیمات کامل اسلیپ‌نت", tint = EmeraldOk, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = { showLiveQrScanner = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.QrCodeScanner, contentDescription = "اسکن دوربین QR", tint = AmberWarm, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = { vpnVm.shareZurvanApkOffline(context) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.Bluetooth, contentDescription = "ارسال آفلاین APK", tint = TealNeon, modifier = Modifier.size(20.dp))
                            }
                        }
                    }

                    // 5 Bundled Native Engine Status Chips
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        engines.forEach { (engName, available) ->
                            val c = if (available) EmeraldOk else Color(0xFF64748B)
                            Surface(
                                color = c.copy(alpha = if (available) 0.16f else 0.08f),
                                shape = RoundedCornerShape(7.dp)
                            ) {
                                Text(
                                    if (available) "$engName ✓" else "$engName •",
                                    color = c,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val clip = clipboard.getText()?.text.orEmpty()
                                if (SlipNetUriCodec.isSlipNetUri(clip) && !SlipNetUriCodec.isZurvanEncryptedUri(clip)) {
                                    vpnVm.importSlipNetUri(clip)
                                } else {
                                    showImportDialog = true
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = TealNeon, contentColor = Color.Black),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ایمپورت URI", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { showCreateNew = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(16.dp), tint = Color.White)
                            Spacer(Modifier.width(4.dp))
                            Text("پروفایل جدید", fontSize = 11.sp, color = Color.White)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showLiveQrScanner = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(15.dp), tint = AmberWarm)
                            Spacer(Modifier.width(4.dp))
                            Text("اسکن دوربین", fontSize = 10.sp, color = AmberWarm)
                        }
                        OutlinedButton(
                            onClick = { vpnVm.shareZurvanApkOffline(context) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(15.dp), tint = TealNeon)
                            Spacer(Modifier.width(4.dp))
                            Text("ارسال APK", fontSize = 10.sp, color = TealNeon)
                        }
                        if (profiles.size >= 2) {
                            OutlinedButton(
                                onClick = { showChainDialog = true },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.Link, null, Modifier.size(15.dp), tint = EmeraldOk)
                                Spacer(Modifier.width(4.dp))
                                Text("زنجیره", fontSize = 10.sp, color = EmeraldOk)
                            }
                        }
                    }

                    // ─── Proxy-Only Mode + Full Settings Strip ───
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (slipSettings.proxyOnlyMode) AmberWarm.copy(alpha = 0.14f) else Color(0xFF0A1220),
                        border = BorderStroke(1.dp, if (slipSettings.proxyOnlyMode) AmberWarm.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Hub, null, tint = if (slipSettings.proxyOnlyMode) AmberWarm else Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                                Column {
                                    Text("حالت فقط پروکسی (Proxy-Only Mode)", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        if (slipSettings.proxyOnlyMode) "بدون VPN سیستم • پورت ${settings.lanProxyPort} برای تلگرام/پروکسی"
                                        else "حالت کامل VPN (کل ترافیک گوشی از تانل)",
                                        color = if (slipSettings.proxyOnlyMode) AmberWarm else Color(0xFF94A3B8),
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            Switch(
                                checked = slipSettings.proxyOnlyMode,
                                onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(proxyOnlyMode = v) } }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showSettingsDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, null, Modifier.size(16.dp), tint = TealNeon)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "تنظیمات کامل اسلیپ‌نت (MTU: ${slipSettings.vpnMtu} • QUIC: ${if (slipSettings.blockQuicUdp443) "مسدود" else "باز"} • بکاپ)",
                            fontSize = 10.sp,
                            color = TealNeon
                        )
                    }

                    // ─── LAN / Hotspot Proxy Sharing Strip ───
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (settings.allowLanProxy) EmeraldOk.copy(alpha = 0.12f) else Color(0xFF0A1220),
                        border = BorderStroke(1.dp, if (settings.allowLanProxy) EmeraldOk.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.WifiTethering, null, tint = if (settings.allowLanProxy) EmeraldOk else Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                                    Column {
                                        Text("اشتراک VPN روی هات‌اسپات (LAN Proxy)", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text(
                                            if (settings.allowLanProxy) "پروکسی HTTP/SOCKS5 روی $lanIp:${settings.lanProxyPort}"
                                            else "برای اتصال لپ‌تاپ یا گوشی دیگر از طریق هات‌اسپات",
                                            color = if (settings.allowLanProxy) EmeraldOk else Color(0xFF94A3B8),
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                                Switch(
                                    checked = settings.allowLanProxy,
                                    onCheckedChange = { vpnVm.toggleLanProxySharing(it) }
                                )
                            }
                            if (settings.allowLanProxy) {
                                TextButton(
                                    onClick = { clipboard.setText(AnnotatedString("$lanIp:${settings.lanProxyPort}")) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(13.dp), tint = TealNeon)
                                    Spacer(Modifier.width(4.dp))
                                    Text("کپی آدرس پروکسی ($lanIp:${settings.lanProxyPort})", fontSize = 10.sp, color = TealNeon)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ─── Active Connection Strip + Tor Bootstrap + Watchdog + Live Resolver Health ───
        if ((isConnected || isBusy) && runtime.activeServerId?.startsWith("slipnet_") == true) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = EmeraldOk.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, EmeraldOk.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(runtime.activeServerName, color = EmeraldOk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(
                                    buildString {
                                        append(
                                            when {
                                                isBusy -> "در حال برقراری تانل اسلیپ‌نت..."
                                                runtime.isProxyOnlyMode -> "Proxy-Only فعال (بدون VPN سیستم)"
                                                else -> "متصل • نگهبان خودکار فعال"
                                            }
                                        )
                                        if (runtime.watchdogRestarts > 0) append(" • ${runtime.watchdogRestarts} بازیابی")
                                    },
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 11.sp
                                )
                            }
                            Button(
                                onClick = { vpnVm.disconnect() },
                                colors = ButtonDefaults.buttonColors(containerColor = RoseAlert, contentColor = Color.White),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("قطع اتصال", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (runtime.isProxyOnlyMode && isConnected) {
                            val host = if (settings.allowLanProxy) lanIp else "127.0.0.1"
                            val ep = "$host:${settings.lanProxyPort}"
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("SOCKS5 / HTTP: $ep", color = AmberWarm, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                TextButton(
                                    onClick = { clipboard.setText(AnnotatedString(ep)) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Text("کپی برای تلگرام", fontSize = 10.sp, color = TealNeon)
                                }
                            }
                        }

                        // Live Tor Bootstrap Progress (0% - 100%)
                        if (runtime.torBootstrapPercent > 0) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                LinearProgressIndicator(
                                    progress = { (runtime.torBootstrapPercent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = TealNeon
                                )
                                Text(
                                    "Tor Bootstrap: ${runtime.torBootstrapPercent}% (${runtime.torBootstrapStatus})",
                                    color = TealNeon,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Live Multi-Resolver Health Pills
                        if (runtime.resolverHealth.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                runtime.resolverHealth.forEach { (resIp, ms) ->
                                    val ok = ms > 0
                                    val pillColor = if (ok) EmeraldOk else RoseAlert
                                    Surface(
                                        color = pillColor.copy(alpha = 0.18f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            if (ok) "$resIp • ${ms}ms" else "$resIp • ✗",
                                            color = pillColor,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ─── Saved Multi-Hop Chains ───
        if (chains.isNotEmpty()) {
            item {
                Text("زنجیره‌های چندپله‌ای واقعی (Multi-Hop Chains)", color = AmberWarm, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            items(chains, key = { it.id }) { chain ->
                val hopNames = chain.profileIds.mapNotNull { id -> profiles.firstOrNull { it.id == id }?.name }
                val isChainActive = runtime.activeServerId == "slipnet_chain_${chain.id}" && (isConnected || isBusy)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isChainActive) Color(0xFF102A2E) else Color(0xFF101929),
                    border = BorderStroke(1.dp, if (isChainActive) EmeraldOk else AmberWarm.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Link, null, tint = AmberWarm, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(chain.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(hopNames.joinToString(" ← "), color = Color(0xFF9CA3AF), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = {
                            if (isChainActive) {
                                vpnVm.disconnect()
                            } else {
                                val prep = vpnVm.prepareConnectSlipNetChain(chain)
                                if (prep != null) onRequestVpnPermission(prep)
                            }
                        }) {
                            Icon(
                                if (isChainActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                null,
                                tint = if (isChainActive) RoseAlert else TealNeon
                            )
                        }
                        IconButton(onClick = { vpnVm.deleteSlipNetChain(chain.id) }) {
                            Icon(Icons.Rounded.Delete, null, tint = RoseAlert, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // ─── Empty State or Profiles List ───
        if (profiles.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF0E1624),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Dns, null, tint = TealNeon.copy(alpha = 0.7f), modifier = Modifier.size(38.dp))
                        Text("هنوز پروفایل اسلیپ‌نت اضافه نشده", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "لینک slipnet:// یا slipnet-enc:// را ایمپورت کنید، با دوربین QR اسکن کنید یا با «پروفایل جدید» سرور خود را بسازید.",
                            color = Color(0xFF9CA3AF),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        } else {
            items(profiles, key = { it.id }) { profile ->
                val isSelected = profile.id == selectedId
                val isThisActive = runtime.activeServerId == "slipnet_${profile.id}" && (isConnected || isBusy)
                val resList = profile.resolverList()
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isThisActive) Color(0xFF102A2E) else Color(0xFF0F1827),
                    border = BorderStroke(
                        1.dp,
                        when {
                            isThisActive -> EmeraldOk
                            isSelected -> TealNeon.copy(alpha = 0.6f)
                            else -> Color.White.copy(alpha = 0.07f)
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vpnVm.selectSlipNetProfile(profile.id) }
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(profile.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Surface(color = TealNeon.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            profile.tunnelType.label,
                                            color = TealNeon,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (profile.isEncryptedUri) {
                                        Surface(color = EmeraldOk.copy(alpha = 0.18f), shape = RoundedCornerShape(6.dp)) {
                                            Text("🔒 رمزنگاری", color = EmeraldOk, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                                        }
                                    } else if (profile.tunnelType == SlipNetTunnelType.NOIZDNS && profile.stealthMode) {
                                        Surface(color = AmberWarm.copy(alpha = 0.18f), shape = RoundedCornerShape(6.dp)) {
                                            Text("Stealth", color = AmberWarm, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
                                        }
                                    }
                                }
                                Text(
                                    buildString {
                                        if (profile.domain.isNotBlank()) append(profile.domain)
                                        else if (profile.sshHost.isNotBlank()) append(profile.sshHost)
                                        else if (profile.tunnelType == SlipNetTunnelType.DOH) append(profile.dohUrl)
                                        else if (profile.tunnelType == SlipNetTunnelType.TOR) append("Tor (${profile.torBridgeType})")
                                        if (profile.tunnelType.usesDnsTunnel) {
                                            if (isNotEmpty()) append(" • ")
                                            append("${profile.dnsTransport.id.uppercase()} (${profile.primaryResolverWithPort()}")
                                            if (resList.size > 1) append(" +${resList.size - 1}")
                                            append(")")
                                        }
                                    }.ifBlank { "آماده اتصال" },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = {
                                    if (isThisActive) {
                                        vpnVm.disconnect()
                                    } else {
                                        val prep = vpnVm.prepareConnectSlipNet(profile)
                                        if (prep != null) onRequestVpnPermission(prep)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isThisActive) RoseAlert else TealNeon,
                                    contentColor = if (isThisActive) Color.White else Color.Black
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(if (isThisActive) "قطع" else "اتصال", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    val uri = vpnVm.exportSlipNetUri(profile)
                                    clipboard.setText(AnnotatedString(uri))
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("کپی", fontSize = 10.sp)
                            }
                            TextButton(
                                onClick = { encryptExportProfile = profile },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp), tint = EmeraldOk)
                                Spacer(Modifier.width(3.dp))
                                Text("رمزنگاری", fontSize = 10.sp, color = EmeraldOk)
                            }
                            TextButton(
                                onClick = { onShowQrText(profile.name, vpnVm.exportSlipNetUri(profile)) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Rounded.QrCode2, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("QR", fontSize = 10.sp)
                            }
                            TextButton(
                                onClick = { editingProfile = profile },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, null, Modifier.size(14.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("ویرایش", fontSize = 10.sp)
                            }
                            IconButton(onClick = { vpnVm.deleteSlipNetProfile(profile.id) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Delete, null, tint = RoseAlert, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // ─── Live Camera QR Scanner Dialog ───
    if (showLiveQrScanner) {
        LiveQrScannerDialog(
            title = "اسکن زنده QR اسلیپ‌نت / VPN",
            onScanned = { scanned ->
                showLiveQrScanner = false
                if (SlipNetUriCodec.isSlipNetUri(scanned)) {
                    vpnVm.importSlipNetUri(scanned)
                } else if (scanned.startsWith("http", ignoreCase = true)) {
                    vpnVm.importFromSubscriptionUrl(scanned)
                } else {
                    vpnVm.importFromText(scanned)
                }
            },
            onDismiss = { showLiveQrScanner = false }
        )
    }

    // ─── Import slipnet:// & slipnet-enc:// Dialog ───
    if (showImportDialog) {
        var uriInput by remember { mutableStateOf("") }
        var decryptPass by remember { mutableStateOf("") }
        val needsPass = SlipNetUriCodec.isZurvanEncryptedUri(uriInput)
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("ایمپورت کانفیگ اسلیپ‌نت", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = uriInput,
                        onValueChange = { uriInput = it },
                        label = { Text("لینک slipnet:// یا slipnet-enc://") },
                        placeholder = { Text("slipnet://... یا slipnet-enc://...") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (needsPass) {
                        OutlinedTextField(
                            value = decryptPass,
                            onValueChange = { decryptPass = it },
                            label = { Text("رمز عبور بازگشایی (AES-GCM)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val ok = if (needsPass) {
                        vpnVm.importZurvanEncryptedUri(uriInput, decryptPass)
                    } else {
                        vpnVm.importSlipNetUri(uriInput)
                    }
                    if (ok) showImportDialog = false
                }) { Text("ایمپورت") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("انصراف") }
            }
        )
    }

    // ─── Encrypted slipnet-enc:// Export Dialog ───
    encryptExportProfile?.let { prof ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { encryptExportProfile = null },
            title = { Text("خروجی رمزنگاری‌شده (slipnet-enc://)", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "پروفایل «${prof.name}» با رمزنگاری AES-256-GCM قفل می‌شود تا بدون رمز عبور قابل مشاهده نباشد.",
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = pass,
                        onValueChange = { pass = it },
                        label = { Text("رمز عبور دلخواه") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val enc = vpnVm.exportSlipNetEncryptedUri(prof, pass)
                    clipboard.setText(AnnotatedString(enc))
                    onShowQrText("${prof.name} (🔒)", enc)
                    encryptExportProfile = null
                }) { Text("کپی و نمایش QR") }
            },
            dismissButton = {
                TextButton(onClick = { encryptExportProfile = null }) { Text("انصراف") }
            }
        )
    }

    // ─── Create / Edit Full SlipNet Profile Dialog ───
    if (showCreateNew || editingProfile != null) {
        SlipNetProfileEditorDialog(
            initial = editingProfile ?: SlipNetProfile(),
            onSave = { prof ->
                vpnVm.saveSlipNetProfile(prof)
                showCreateNew = false
                editingProfile = null
            },
            onDismiss = {
                showCreateNew = false
                editingProfile = null
            }
        )
    }

    // ─── Full SlipNet Settings Dialog ───
    if (showSettingsDialog) {
        SlipNetSettingsDialog(
            vpnVm = vpnVm,
            onDismiss = { showSettingsDialog = false }
        )
    }

    // ─── Multi-Hop Chain Builder Dialog ───
    if (showChainDialog) {
        var chainName by remember { mutableStateOf("زنجیره اضطراری") }
        val pickedIds = remember { mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { showChainDialog = false },
            title = { Text("ساخت زنجیره چندپله‌ای (Chains)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = chainName,
                        onValueChange = { chainName = it },
                        label = { Text("نام زنجیره") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("پروفایل‌ها را به ترتیب (Hop اول تا آخر) انتخاب کنید:", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    profiles.forEach { p ->
                        val idx = pickedIds.indexOf(p.id)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (idx >= 0) pickedIds.removeAt(idx) else pickedIds.add(p.id)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = idx >= 0, onCheckedChange = {
                                if (idx >= 0) pickedIds.removeAt(idx) else pickedIds.add(p.id)
                            })
                            Text(
                                if (idx >= 0) "#${idx + 1} • ${p.name} (${p.tunnelType.label})" else "${p.name} (${p.tunnelType.label})",
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    vpnVm.saveSlipNetChain(chainName, pickedIds.toList())
                    showChainDialog = false
                }) { Text("ذخیره زنجیره") }
            },
            dismissButton = {
                TextButton(onClick = { showChainDialog = false }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun SlipNetProfileEditorDialog(
    initial: SlipNetProfile,
    onSave: (SlipNetProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial.name) }
    var tunnelType by remember { mutableStateOf(initial.tunnelType) }
    var domain by remember { mutableStateOf(initial.domain) }
    var resolvers by remember { mutableStateOf(initial.resolvers) }
    var resolverPort by remember { mutableStateOf(initial.resolverPort.toString()) }
    var resolverStrategy by remember { mutableStateOf(initial.resolverStrategy) }
    var dnsTransport by remember { mutableStateOf(initial.dnsTransport) }
    var directMode by remember { mutableStateOf(initial.directMode) }
    var localPort by remember { mutableStateOf(initial.localProxyPort.toString()) }
    var utls by remember { mutableStateOf(initial.utlsFingerprint) }

    // DNSTT / NoizDNS
    var pubKey by remember { mutableStateOf(initial.publicKey) }
    var stealthMode by remember { mutableStateOf(initial.stealthMode) }
    var maxQuerySize by remember { mutableStateOf(initial.maxQuerySize.toString()) }

    // VayDNS
    var recordType by remember { mutableStateOf(initial.recordType) }
    var maxQname by remember { mutableStateOf(initial.maxQnameLength.toString()) }
    var rateLimit by remember { mutableStateOf(initial.rateLimitRps.toString()) }
    var idleTimeout by remember { mutableStateOf(initial.idleTimeoutSec.toString()) }
    var keepAliveSec by remember { mutableStateOf(initial.keepAliveSec.toString()) }
    var clientIdSize by remember { mutableStateOf(initial.clientIdSize.toString()) }

    // Slipstream
    var congestion by remember { mutableStateOf(initial.congestionControl) }
    var keepAliveMs by remember { mutableStateOf(initial.keepAliveMs.toString()) }
    var authoritative by remember { mutableStateOf(initial.authoritativeMode) }
    var gsoEnabled by remember { mutableStateOf(initial.gsoEnabled) }

    // SSH
    var sshHost by remember { mutableStateOf(initial.sshHost) }
    var sshPort by remember { mutableStateOf(initial.sshPort.toString()) }
    var sshUser by remember { mutableStateOf(initial.sshUsername) }
    var sshPass by remember { mutableStateOf(initial.sshPassword) }
    var sshKey by remember { mutableStateOf(initial.sshPrivateKey) }
    var sshCipher by remember { mutableStateOf(initial.sshCipher) }
    var sshWsEnabled by remember { mutableStateOf(initial.sshWsEnabled) }
    var sshWsPath by remember { mutableStateOf(initial.sshWsPath) }
    var sshWsTls by remember { mutableStateOf(initial.sshWsUseTls) }
    var sshHttpProxyHost by remember { mutableStateOf(initial.sshHttpProxyHost) }
    var sshHttpProxyPort by remember { mutableStateOf(initial.sshHttpProxyPort.toString()) }
    var sshCustomHost by remember { mutableStateOf(initial.sshCustomHost) }
    var sshPayload by remember { mutableStateOf(initial.sshPayload) }

    // NaiveProxy
    var naivePort by remember { mutableStateOf(initial.naivePort.toString()) }
    var naiveUser by remember { mutableStateOf(initial.naiveUser) }
    var naivePass by remember { mutableStateOf(initial.naivePass) }

    // VLESS CDN
    var vlessUuid by remember { mutableStateOf(initial.vlessUuid) }
    var vlessWsPath by remember { mutableStateOf(initial.vlessWsPath) }
    var vlessCdnIp by remember { mutableStateOf(initial.vlessCdnIp) }
    var vlessPort by remember { mutableStateOf(initial.vlessPort.toString()) }
    var vlessTls by remember { mutableStateOf(initial.vlessTls) }

    // DoH
    var dohUrl by remember { mutableStateOf(initial.dohUrl) }

    // Tor
    var torBridgeType by remember { mutableStateOf(initial.torBridgeType) }
    var torCustomBridges by remember { mutableStateOf(initial.torCustomBridges) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تنظیمات کامل پروفایل اسلیپ‌نت", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("نام پروفایل") }, singleLine = true, modifier = Modifier.fillMaxWidth())

                Text("نوع تانل (Tunnel Type):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SlipNetTunnelType.values().forEach { t ->
                        FilterChip(
                            selected = tunnelType == t,
                            onClick = { tunnelType = t },
                            label = { Text(t.label, fontSize = 11.sp) }
                        )
                    }
                }
                Text(tunnelType.category, fontSize = 10.sp, color = TealNeon)

                if (tunnelType != SlipNetTunnelType.DOH && tunnelType != SlipNetTunnelType.TOR) {
                    OutlinedTextField(
                        value = domain,
                        onValueChange = { domain = it },
                        label = { Text(if (tunnelType.usesDnsTunnel) "دامنه تانل (مثلاً t.example.com)" else "دامنه / سرور") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // ─── DNS Tunnel Common Settings ───
                if (tunnelType.usesDnsTunnel) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = resolvers,
                            onValueChange = { resolvers = it },
                            label = { Text("Resolverها (چندتایی با ,)") },
                            singleLine = true,
                            modifier = Modifier.weight(2.2f)
                        )
                        OutlinedTextField(
                            value = resolverPort,
                            onValueChange = { resolverPort = it.filter(Char::isDigit) },
                            label = { Text("پورت DNS") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text("استراتژی چند Resolver:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("fastest" to "سریع‌ترین", "round_robin" to "چرخشی", "failover" to "پشتیبان خودکار").forEach { (id, lbl) ->
                            FilterChip(selected = resolverStrategy == id, onClick = { resolverStrategy = id }, label = { Text(lbl, fontSize = 10.sp) })
                        }
                    }
                    OutlinedTextField(
                        value = pubKey,
                        onValueChange = { pubKey = it },
                        label = { Text("Public Key (کلید Noise هگز ۶۴ کاراکتری)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("حمل DNS (Transport):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SlipNetDnsTransport.values().forEach { tr ->
                            FilterChip(
                                selected = dnsTransport == tr,
                                onClick = { dnsTransport = tr },
                                label = { Text(tr.id.uppercase(), fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("اتصال مستقیم به سرور (--direct)", fontSize = 12.sp)
                        Switch(checked = directMode, onCheckedChange = { directMode = it })
                    }
                }

                // ─── NoizDNS Stealth Settings ───
                if (tunnelType == SlipNetTunnelType.NOIZDNS || tunnelType == SlipNetTunnelType.NOIZDNS_SSH) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("حالت مخفی ضد DPI (NoizDNS Stealth)", fontSize = 12.sp)
                        Switch(checked = stealthMode, onCheckedChange = { stealthMode = it })
                    }
                    OutlinedTextField(
                        value = maxQuerySize,
                        onValueChange = { maxQuerySize = it.filter(Char::isDigit) },
                        label = { Text("حداکثر سایز کوئری (0 = خودکار)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // ─── VayDNS Specific Settings ───
                if (tunnelType == SlipNetTunnelType.VAYDNS || tunnelType == SlipNetTunnelType.VAYDNS_SSH) {
                    Text("نوع رکورد VayDNS:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SlipNetRecordType.values().forEach { rt ->
                            FilterChip(selected = recordType == rt, onClick = { recordType = rt }, label = { Text(rt.id, fontSize = 11.sp) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = maxQname, onValueChange = { maxQname = it.filter(Char::isDigit) }, label = { Text("Max QNAME") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = rateLimit, onValueChange = { rateLimit = it.filter(Char::isDigit) }, label = { Text("Rate Limit RPS") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = idleTimeout, onValueChange = { idleTimeout = it.filter(Char::isDigit) }, label = { Text("Idle (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = keepAliveSec, onValueChange = { keepAliveSec = it.filter(Char::isDigit) }, label = { Text("KeepAlive (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = clientIdSize, onValueChange = { clientIdSize = it.filter(Char::isDigit) }, label = { Text("ClientID") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }

                // ─── Slipstream (QUIC) Specific Settings ───
                if (tunnelType == SlipNetTunnelType.SLIPSTREAM || tunnelType == SlipNetTunnelType.SLIPSTREAM_SSH) {
                    Text("کنترل ازدحام QUIC (Congestion Control):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("BBR", "DCUBIC").forEach { cc ->
                            FilterChip(selected = congestion == cc, onClick = { congestion = cc }, label = { Text(cc, fontSize = 11.sp) })
                        }
                    }
                    OutlinedTextField(value = keepAliveMs, onValueChange = { keepAliveMs = it.filter(Char::isDigit) }, label = { Text("Keep-Alive (ms)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Authoritative Mode", fontSize = 12.sp)
                        Switch(checked = authoritative, onCheckedChange = { authoritative = it })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("شتاب‌دهی GSO", fontSize = 12.sp)
                        Switch(checked = gsoEnabled, onCheckedChange = { gsoEnabled = it })
                    }
                }

                // ─── SSH & +SSH Chaining Settings ───
                if (tunnelType.usesSsh) {
                    Text("تنظیمات SSH:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AmberWarm)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = sshHost, onValueChange = { sshHost = it }, label = { Text("SSH Host") }, singleLine = true, modifier = Modifier.weight(2f))
                        OutlinedTextField(value = sshPort, onValueChange = { sshPort = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = sshUser, onValueChange = { sshUser = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = sshPass, onValueChange = { sshPass = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("AES-128-GCM", "ChaCha20", "AES-128-CTR").forEach { c ->
                            FilterChip(selected = sshCipher == c, onClick = { sshCipher = c }, label = { Text(c, fontSize = 10.sp) })
                        }
                    }
                    if (tunnelType == SlipNetTunnelType.SSH) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("SSH over WebSocket", fontSize = 12.sp)
                            Switch(checked = sshWsEnabled, onCheckedChange = { sshWsEnabled = it })
                        }
                        if (sshWsEnabled) {
                            OutlinedTextField(value = sshWsPath, onValueChange = { sshWsPath = it }, label = { Text("WS Path") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("WS TLS (WSS)", fontSize = 12.sp)
                                Switch(checked = sshWsTls, onCheckedChange = { sshWsTls = it })
                            }
                        }
                        OutlinedTextField(value = sshHttpProxyHost, onValueChange = { sshHttpProxyHost = it }, label = { Text("HTTP CONNECT Proxy Host (اختیاری)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = sshCustomHost, onValueChange = { sshCustomHost = it }, label = { Text("Custom Host Header (اختیاری)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = sshPayload, onValueChange = { sshPayload = it }, label = { Text("Custom DPI Payload (مثلاً GET / HTTP/1.1[crlf])") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }

                // ─── NaiveProxy Settings ───
                if (tunnelType == SlipNetTunnelType.NAIVEPROXY || tunnelType == SlipNetTunnelType.NAIVEPROXY_SSH) {
                    OutlinedTextField(value = naivePort, onValueChange = { naivePort = it.filter(Char::isDigit) }, label = { Text("NaiveProxy Port (443)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = naiveUser, onValueChange = { naiveUser = it }, label = { Text("Proxy User") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = naivePass, onValueChange = { naivePass = it }, label = { Text("Proxy Pass") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }

                // ─── VLESS CDN Settings ───
                if (tunnelType == SlipNetTunnelType.VLESS_CDN) {
                    OutlinedTextField(value = vlessUuid, onValueChange = { vlessUuid = it }, label = { Text("VLESS UUID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = vlessCdnIp, onValueChange = { vlessCdnIp = it }, label = { Text("Cloudflare Clean IP") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = vlessWsPath, onValueChange = { vlessWsPath = it }, label = { Text("WS Path") }, singleLine = true, modifier = Modifier.weight(2f))
                        OutlinedTextField(value = vlessPort, onValueChange = { vlessPort = it.filter(Char::isDigit) }, label = { Text("Port") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("TLS (پیشنهادی)", fontSize = 12.sp)
                        Switch(checked = vlessTls, onCheckedChange = { vlessTls = it })
                    }
                }

                // ─── DoH Only Mode ───
                if (tunnelType == SlipNetTunnelType.DOH) {
                    OutlinedTextField(value = dohUrl, onValueChange = { dohUrl = it }, label = { Text("آدرس DoH (RFC 8484)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }

                // ─── Tor Bridge Settings + Moat Fetcher ───
                if (tunnelType == SlipNetTunnelType.TOR) {
                    Text("نوع پل Tor (Bridge):", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TealNeon)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("snowflake" to "Snowflake", "obfs4" to "obfs4", "meek" to "Meek", "direct" to "مستقیم").forEach { (id, lbl) ->
                            FilterChip(selected = torBridgeType == id, onClick = { torBridgeType = id }, label = { Text(lbl, fontSize = 11.sp) })
                        }
                    }
                    if (torBridgeType != "direct") {
                        OutlinedButton(
                            onClick = {
                                val transport = if (torBridgeType == "obfs4") "obfs4" else "webtunnel"
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://bridges.torproject.org/bridges?transport=$transport"))
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, null, Modifier.size(16.dp), tint = TealNeon)
                            Spacer(Modifier.width(6.dp))
                            Text("دریافت پل جدید از Tor Project", fontSize = 11.sp, color = TealNeon)
                        }
                        OutlinedTextField(
                            value = torCustomBridges,
                            onValueChange = { torCustomBridges = it },
                            label = { Text("پل‌های سفارشی Tor (اختیاری - هر خط یک Bridge)") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // ─── Advanced Proxy Port & uTLS ───
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = localPort, onValueChange = { localPort = it.filter(Char::isDigit) }, label = { Text("پورت SOCKS محلی") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = utls, onValueChange = { utls = it }, label = { Text("uTLS Fingerprint") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    initial.copy(
                        name = name.trim().ifBlank { tunnelType.label },
                        tunnelType = tunnelType,
                        domain = domain.trim(),
                        resolvers = resolvers.trim().ifBlank { "8.8.8.8,1.1.1.1" },
                        resolverPort = resolverPort.toIntOrNull()?.coerceIn(1, 65535) ?: 53,
                        resolverStrategy = resolverStrategy,
                        dnsTransport = dnsTransport,
                        directMode = directMode,
                        localProxyPort = localPort.toIntOrNull()?.coerceIn(1024, 65535) ?: 10809,
                        utlsFingerprint = utls.trim().ifBlank { "Chrome_120" },
                        publicKey = pubKey.trim(),
                        stealthMode = stealthMode,
                        maxQuerySize = maxQuerySize.toIntOrNull() ?: 0,
                        recordType = recordType,
                        maxQnameLength = maxQname.toIntOrNull() ?: 101,
                        rateLimitRps = rateLimit.toIntOrNull() ?: 0,
                        idleTimeoutSec = idleTimeout.toIntOrNull() ?: 120,
                        keepAliveSec = keepAliveSec.toIntOrNull() ?: 10,
                        clientIdSize = clientIdSize.toIntOrNull() ?: 2,
                        congestionControl = congestion,
                        keepAliveMs = keepAliveMs.toIntOrNull() ?: 25000,
                        authoritativeMode = authoritative,
                        gsoEnabled = gsoEnabled,
                        sshHost = sshHost.trim(),
                        sshPort = sshPort.toIntOrNull() ?: 22,
                        sshUsername = sshUser.trim(),
                        sshPassword = sshPass,
                        sshPrivateKey = sshKey,
                        sshCipher = sshCipher,
                        sshWsEnabled = sshWsEnabled,
                        sshWsPath = sshWsPath.trim().ifBlank { "/" },
                        sshWsUseTls = sshWsTls,
                        sshHttpProxyHost = sshHttpProxyHost.trim(),
                        sshHttpProxyPort = sshHttpProxyPort.toIntOrNull() ?: 8080,
                        sshCustomHost = sshCustomHost.trim(),
                        sshPayload = sshPayload,
                        naivePort = naivePort.toIntOrNull() ?: 443,
                        naiveUser = naiveUser.trim(),
                        naivePass = naivePass,
                        vlessUuid = vlessUuid.trim(),
                        vlessWsPath = vlessWsPath.trim().ifBlank { "/" },
                        vlessCdnIp = vlessCdnIp.trim(),
                        vlessPort = vlessPort.toIntOrNull() ?: 443,
                        vlessTls = vlessTls,
                        dohUrl = dohUrl.trim().ifBlank { "https://1.1.1.1/dns-query" },
                        torBridgeType = torBridgeType,
                        torCustomBridges = torCustomBridges.trim(),
                        rawUri = if (initial.isEncryptedUri) initial.rawUri else ""
                    )
                )
            }) { Text("ذخیره پروفایل") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
fun SlipNetDnsScannerTab(vpnVm: VpnViewModel) {
    val results by vpnVm.dnsScanResults.collectAsState()
    val isScanning by vpnVm.isDnsScanning.collectAsState()
    val progress by vpnVm.dnsScanProgress.collectAsState()
    val statusNote by vpnVm.dnsScanStatusNote.collectAsState()
    val importedTxt by vpnVm.importedCustomIps.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var scanMode by remember { mutableStateOf(DnsScanMode.SIMPLE_E2E) }
    var testDomain by remember { mutableStateOf("example.com") }
    var customIps by remember { mutableStateOf("") }
    var customPort by remember { mutableStateOf("53") }
    var concurrency by remember { mutableFloatStateOf(8f) }
    var timeoutMs by remember { mutableStateOf("1800") }

    LaunchedEffect(importedTxt) {
        if (importedTxt.isNotBlank()) customIps = importedTxt
    }

    val txtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vpnVm.importResolverListFromUri(uri)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0F1827),
                border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("اسکنر ۵حالته DNS (تست ۶مرحله‌ای + E2E + Prism)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        "تنظیم سرعت تردها و تایم‌اوت، تشخیص فیلتر 10.10.34.x، تست واقعی E2E و Prism، ورودی و خروجی فایل .txt",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DnsScanMode.values().forEach { m ->
                            FilterChip(
                                selected = scanMode == m,
                                onClick = { scanMode = m },
                                label = { Text(m.label, fontSize = 11.sp) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = testDomain,
                            onValueChange = { testDomain = it },
                            label = { Text("دامنه تست / تانل") },
                            singleLine = true,
                            modifier = Modifier.weight(2f)
                        )
                        OutlinedTextField(
                            value = customPort,
                            onValueChange = { customPort = it.filter(Char::isDigit) },
                            label = { Text("پورت") },
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                        OutlinedTextField(
                            value = timeoutMs,
                            onValueChange = { timeoutMs = it.filter(Char::isDigit) },
                            label = { Text("تایم‌اوت") },
                            singleLine = true,
                            modifier = Modifier.weight(1.1f)
                        )
                    }

                    // Concurrency Slider (2..24)
                    Column {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("تعداد ترد هم‌زمان (Concurrency): ${concurrency.toInt()}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                            Text("پیشنهادی: ۸ تا ۱۶", color = TealNeon, fontSize = 10.sp)
                        }
                        Slider(
                            value = concurrency,
                            onValueChange = { concurrency = it },
                            valueRange = 2f..24f,
                            steps = 21
                        )
                    }

                    OutlinedTextField(
                        value = customIps,
                        onValueChange = { customIps = it },
                        label = {
                            Text(
                                if (scanMode == DnsScanMode.QUICK_SINGLE) "IP تکی (یا IP:PORT) برای تست فوری"
                                else "لیست IP / رنج /24 سفارشی (خالی = ۶۰ سرور داخلی و جهانی)"
                            )
                        },
                        placeholder = { Text("178.22.122.100\n185.51.200.0/24") },
                        minLines = if (scanMode == DnsScanMode.QUICK_SINGLE) 1 else 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (isScanning) {
                                    vpnVm.stopDnsScan()
                                } else {
                                    vpnVm.startDnsScan(
                                        mode = scanMode,
                                        testDomain = testDomain,
                                        customIpText = customIps,
                                        customPort = customPort.toIntOrNull() ?: 53,
                                        concurrency = concurrency.toInt(),
                                        timeoutMs = timeoutMs.toIntOrNull() ?: 1800
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isScanning) RoseAlert else TealNeon,
                                contentColor = if (isScanning) Color.White else Color.Black
                            )
                        ) {
                            Icon(if (isScanning) Icons.Rounded.Stop else Icons.Rounded.Radar, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isScanning) "توقف" else "شروع اسکن", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = { txtPicker.launch(arrayOf("text/plain", "*/*")) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Rounded.UploadFile, null, Modifier.size(16.dp), tint = AmberWarm)
                            Spacer(Modifier.width(4.dp))
                            Text("ورودی .txt", fontSize = 11.sp, color = AmberWarm)
                        }
                    }

                    // Export & Apply Actions when results exist
                    if (results.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val top3 = results.take(3).map { it.endpoint() }
                                    vpnVm.applyScannedResolversToSelectedProfile(top3)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("اعمال ۳ برتر", fontSize = 10.sp, color = TealNeon)
                            }
                            OutlinedButton(
                                onClick = {
                                    val allHealthy = results.joinToString("\n") { it.endpoint() }
                                    clipboard.setText(AnnotatedString(allHealthy))
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("کپی همه (${results.size})", fontSize = 10.sp, color = EmeraldOk)
                            }
                            OutlinedButton(
                                onClick = { vpnVm.exportHealthyScanResultsTxt(context) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                            ) {
                                Text("خروجی .txt", fontSize = 10.sp, color = AmberWarm)
                            }
                        }
                    }

                    if (progress.second > 0 || statusNote.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (progress.second > 0) {
                                LinearProgressIndicator(
                                    progress = { (progress.first.toFloat() / progress.second.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = TealNeon
                                )
                            }
                            Text(
                                buildString {
                                    if (statusNote.isNotBlank()) append(statusNote)
                                    if (progress.second > 0) {
                                        if (isNotEmpty()) append(" • ")
                                        append("${progress.first}/${progress.second}")
                                    }
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        items(results, key = { "${it.ip}:${it.port}" }) { res ->
            val scoreColor = when {
                res.e2eOk || res.prismVerified -> EmeraldOk
                res.score >= 5 -> EmeraldOk
                res.score >= 3 -> AmberWarm
                else -> RoseAlert
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF0F1827),
                border = BorderStroke(1.dp, scoreColor.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(res.endpoint(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (res.label.isNotBlank()) {
                                    Text("(${res.label})", color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (res.udpOk) Text("UDP✓", color = TealNeon, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                if (res.tcpOk) Text("TCP✓", color = AmberWarm, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                if (res.latencyMs > 0) Text("${res.latencyMs}ms", color = Color(0xFFCBD5E1), fontSize = 10.sp)
                                if (res.e2eOk) {
                                    Surface(color = EmeraldOk.copy(alpha = 0.2f), shape = RoundedCornerShape(5.dp)) {
                                        Text("E2E✓ ${res.e2eMs}ms", color = EmeraldOk, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                    }
                                }
                                if (res.prismVerified) {
                                    Surface(color = TealNeon.copy(alpha = 0.2f), shape = RoundedCornerShape(5.dp)) {
                                        Text("Prism✓ ${res.prismProbes}", color = TealNeon, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                    }
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(color = scoreColor.copy(alpha = 0.2f), shape = RoundedCornerShape(8.dp)) {
                                Text(
                                    "${res.score}/6",
                                    color = scoreColor,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            TextButton(
                                onClick = { vpnVm.applyScannedResolversToSelectedProfile(listOf(res.endpoint())) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("انتخاب", fontSize = 11.sp, color = TealNeon)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProbeChip("NS", res.nsOk)
                        ProbeChip("TXT", res.txtOk)
                        ProbeChip("RND", res.rndOk)
                        ProbeChip("EDNS", res.ednsOk)
                        ProbeChip("NXD", res.nxdOk)
                        ProbeChip("DPI", res.dpiClean)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProbeChip(label: String, ok: Boolean) {
    val color = if (ok) EmeraldOk else Color(0xFF64748B)
    Surface(
        color = color.copy(alpha = if (ok) 0.16f else 0.08f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            if (ok) "$label✓" else "$label✗",
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
