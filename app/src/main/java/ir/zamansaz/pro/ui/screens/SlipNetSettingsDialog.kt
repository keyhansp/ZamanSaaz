package ir.zamansaz.pro.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.EmeraldOk
import ir.zamansaz.pro.ui.theme.RoseAlert
import ir.zamansaz.pro.ui.theme.TealNeon
import ir.zamansaz.pro.vpn.VpnViewModel

@Composable
fun SlipNetSettingsDialog(
    vpnVm: VpnViewModel,
    onDismiss: () -> Unit
) {
    val slipSettings by vpnVm.slipNetSettings.collectAsState()
    val vpnSettings by vpnVm.settings.collectAsState()
    val context = LocalContext.current

    var lanPortText by remember(vpnSettings.lanProxyPort) { mutableStateOf(vpnSettings.lanProxyPort.toString()) }
    var remoteDnsText by remember(slipSettings.customRemoteDns) { mutableStateOf(slipSettings.customRemoteDns) }
    var proxyUserText by remember(slipSettings.proxyAuthUser) { mutableStateOf(slipSettings.proxyAuthUser) }
    var proxyPassText by remember(slipSettings.proxyAuthPass) { mutableStateOf(slipSettings.proxyAuthPass) }

    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vpnVm.importSlipNetBackupJson(uri)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Tune, null, tint = TealNeon)
                Text("تنظیمات کامل اسلیپ‌نت", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ═══ 1. CONNECTION & MODE ═══
                SettingsSectionHeader("۱. حالت اتصال و پایداری (Connection)")

                SettingsSwitchRow(
                    title = "حالت فقط پروکسی (Proxy-Only)",
                    subtitle = "بدون باز کردن VPN/TUN سیستم — مناسب پروکسی تلگرام یا کنار VPN دیگر",
                    checked = slipSettings.proxyOnlyMode,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(proxyOnlyMode = v) } }
                )

                SettingsSwitchRow(
                    title = "اتصال خودکار پس از روشن شدن گوشی (Boot)",
                    subtitle = "Auto-connect on boot",
                    checked = vpnSettings.autoConnectOnBoot,
                    onCheckedChange = { v -> vpnVm.updateSettings { it.copy(autoConnectOnBoot = v) } }
                )

                SettingsSwitchRow(
                    title = "اتصال مجدد خودکار (Auto-Reconnect Watchdog)",
                    subtitle = "ری‌استارت خودکار هسته اسلیپ‌نت در صورت افت ناگهانی یا تغییر شبکه",
                    checked = slipSettings.autoReconnect,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(autoReconnect = v) } }
                )

                SettingsSwitchRow(
                    title = "کلید قطع اضطراری (Kill Switch)",
                    subtitle = "مسدودسازی نشت ترافیک در صورت قطع تانل (Strict Route)",
                    checked = slipSettings.killSwitchBlockOnDrop,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(killSwitchBlockOnDrop = v) } }
                )

                Text("قطع خودکار هنگام بی‌استفادگی (Auto-Disconnect Idle):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "خاموش", 15 to "۱۵ دقیقه", 30 to "۳۰ دقیقه", 60 to "۱ ساعت", 120 to "۲ ساعت").forEach { (mins, lbl) ->
                        FilterChip(
                            selected = slipSettings.autoDisconnectIdleMin == mins,
                            onClick = { vpnVm.updateSlipNetSettings { it.copy(autoDisconnectIdleMin = mins) } },
                            label = { Text(lbl, fontSize = 10.sp) }
                        )
                    }
                }

                // ═══ 2. NETWORK & TUNNEL TUNING ═══
                SettingsSectionHeader("۲. شبکه، DNS و بهینه‌سازی تانل")

                Text("مقدار VPN MTU (اگر برخی سایت‌ها باز نمی‌شوند روی 1280 بگذارید):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1280, 1360, 1400, 1500).forEach { mtu ->
                        FilterChip(
                            selected = slipSettings.vpnMtu == mtu,
                            onClick = { vpnVm.updateSlipNetSettings { it.copy(vpnMtu = mtu) } },
                            label = { Text(mtu.toString(), fontSize = 11.sp) }
                        )
                    }
                }

                SettingsSwitchRow(
                    title = "مسدودسازی QUIC / UDP 443 (بسیار مهم)",
                    subtitle = "جلوگیری از خفگی تانل DNS توسط کروم، یوتیوب و اینستاگرام",
                    checked = slipSettings.blockQuicUdp443,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(blockQuicUdp443 = v) } }
                )

                Text("تعداد DNS Workers (کمتر = پایدارتر در اینترنت محدود):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "1 (تک‌کوئری)", 2 to "2", 4 to "4", 8 to "8", 16 to "16").forEach { (w, lbl) ->
                        FilterChip(
                            selected = slipSettings.dnsWorkers == w,
                            onClick = { vpnVm.updateSlipNetSettings { it.copy(dnsWorkers = w) } },
                            label = { Text(lbl, fontSize = 10.sp) }
                        )
                    }
                }

                SettingsSwitchRow(
                    title = "جلوگیری کامل از نشت DNS (Force Tunnel DNS)",
                    subtitle = "ارسال همه درخواست‌های DNS فقط از داخل تانل",
                    checked = slipSettings.forceTunnelDns,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(forceTunnelDns = v) } }
                )

                SettingsSwitchRow(
                    title = "پشتیبانی IPv6 داخل تانل",
                    subtitle = "فعال‌سازی مسیر IPv6 روی TUN و DNS",
                    checked = slipSettings.enableIpv6,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(enableIpv6 = v) } }
                )

                OutlinedTextField(
                    value = remoteDnsText,
                    onValueChange = {
                        remoteDnsText = it
                        vpnVm.updateSlipNetSettings { cur -> cur.copy(customRemoteDns = it.trim()) }
                    },
                    label = { Text("سرور DNS ریموت (DoH داخل تانل)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "Cloudflare" to "https://1.1.1.1/dns-query",
                        "Google" to "https://8.8.8.8/dns-query",
                        "Quad9" to "https://9.9.9.9/dns-query",
                        "AdGuard" to "https://dns.adguard-dns.com/dns-query"
                    ).forEach { (lbl, url) ->
                        FilterChip(
                            selected = remoteDnsText == url,
                            onClick = {
                                remoteDnsText = url
                                vpnVm.updateSlipNetSettings { it.copy(customRemoteDns = url) }
                            },
                            label = { Text(lbl, fontSize = 10.sp) }
                        )
                    }
                }

                // ═══ 3. PROXY & LAN SHARING ═══
                SettingsSectionHeader("۳. پروکسی محلی و اشتراک هات‌اسپات (LAN)")

                SettingsSwitchRow(
                    title = "اشتراک پروکسی روی هات‌اسپات (0.0.0.0)",
                    subtitle = "اجازه اتصال لپ‌تاپ و گوشی‌های دیگر روی شبکه محلی",
                    checked = vpnSettings.allowLanProxy,
                    onCheckedChange = { v -> vpnVm.toggleLanProxySharing(v, lanPortText.toIntOrNull() ?: 2080) }
                )

                OutlinedTextField(
                    value = lanPortText,
                    onValueChange = {
                        val digits = it.filter(Char::isDigit)
                        lanPortText = digits
                        digits.toIntOrNull()?.takeIf { p -> p in 1024..65535 }?.let { port ->
                            vpnVm.updateSettings { cur -> cur.copy(lanProxyPort = port) }
                        }
                    },
                    label = { Text("پورت پروکسی محلی Mixed HTTP/SOCKS5 (پیش‌فرض 2080)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                SettingsSwitchRow(
                    title = "احراز هویت پروکسی محلی (SOCKS/HTTP Auth)",
                    subtitle = "تعیین نام کاربری و رمز برای جلوگیری از دسترسی غیرمجاز در هات‌اسپات",
                    checked = slipSettings.proxyAuthEnabled,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(proxyAuthEnabled = v) } }
                )
                if (slipSettings.proxyAuthEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = proxyUserText,
                            onValueChange = {
                                proxyUserText = it
                                vpnVm.updateSlipNetSettings { cur -> cur.copy(proxyAuthUser = it.trim()) }
                            },
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = proxyPassText,
                            onValueChange = {
                                proxyPassText = it
                                vpnVm.updateSlipNetSettings { cur -> cur.copy(proxyAuthPass = it) }
                            },
                            label = { Text("Password") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // ═══ 4. ROUTING & SPLIT TUNNELING ═══
                SettingsSectionHeader("۴. مسیریابی و تفکیک برنامه‌ها (Split Tunneling)")

                SettingsSwitchRow(
                    title = "دور زدن دامنه‌ها و IPهای ایران (Bypass IR)",
                    subtitle = "باز شدن سایت‌های داخلی بدون عبور از تانل",
                    checked = vpnSettings.bypassIrDomains,
                    onCheckedChange = { v -> vpnVm.updateSettings { it.copy(bypassIrDomains = v) } }
                )

                SettingsSwitchRow(
                    title = "دور زدن IPهای شبکه محلی (Bypass LAN)",
                    subtitle = "دسترسی مستقیم به مودم و دستگاه‌های شبکه داخلی",
                    checked = slipSettings.bypassLanIps,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(bypassLanIps = v) } }
                )

                Text("حالت تفکیک برنامه‌ها (Split Tunneling Mode):", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = slipSettings.splitTunnelMode == "exclude",
                        onClick = { vpnVm.updateSlipNetSettings { it.copy(splitTunnelMode = "exclude") } },
                        label = { Text("دور زدن انتخابی‌ها (Exclude)", fontSize = 10.sp) }
                    )
                    FilterChip(
                        selected = slipSettings.splitTunnelMode == "include",
                        onClick = { vpnVm.updateSlipNetSettings { it.copy(splitTunnelMode = "include") } },
                        label = { Text("فقط انتخابی‌ها (Include)", fontSize = 10.sp) }
                    )
                }
                Text(
                    "در حالت «فقط انتخابی‌ها»، فقط برنامه‌هایی که در لیست Split Tunnel تیک زده‌اید از تانل DNS رد می‌شوند (بسیار مؤثر برای سرعت تلگرام هنگام قطعی).",
                    fontSize = 10.sp,
                    color = AmberWarm
                )

                // ═══ 5. BACKUP, LOGS & SYSTEM ═══
                SettingsSectionHeader("۵. پشتیبان‌گیری، لاگ و تنظیمات سیستم")

                SettingsSwitchRow(
                    title = "ثبت لاگ دقیق عیب‌یابی (Debug Logging)",
                    subtitle = "نمایش جزئیات کامل دست‌دهی و خطاها در تب لاگ VPN",
                    checked = slipSettings.debugLogging,
                    onCheckedChange = { v -> vpnVm.updateSlipNetSettings { it.copy(debugLogging = v) } }
                )

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vpnVm.exportSlipNetBackupJson(context) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(16.dp), tint = TealNeon)
                        Spacer(Modifier.width(4.dp))
                        Text("بکاپ کامل JSON", fontSize = 10.sp, color = TealNeon)
                    }
                    OutlinedButton(
                        onClick = { backupPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Upload, null, Modifier.size(16.dp), tint = EmeraldOk)
                        Spacer(Modifier.width(4.dp))
                        Text("بازیابی JSON", fontSize = 10.sp, color = EmeraldOk)
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.BatteryChargingFull, null, Modifier.size(15.dp), tint = AmberWarm)
                        Spacer(Modifier.width(4.dp))
                        Text("باتری نامحدود", fontSize = 10.sp, color = AmberWarm)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Shield, null, Modifier.size(15.dp), tint = RoseAlert)
                        Spacer(Modifier.width(4.dp))
                        Text("Always-On VPN", fontSize = 10.sp, color = RoseAlert)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("بستن و اعمال") }
        }
    )
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Surface(
        color = TealNeon.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            title,
            color = TealNeon,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
