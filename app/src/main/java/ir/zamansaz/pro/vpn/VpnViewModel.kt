package ir.zamansaz.pro.vpn

import android.content.Context
import androidx.core.content.FileProvider
import ir.zamansaz.pro.vpn.slipnet.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class VpnViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = VpnRepository(application)

    private val _servers = MutableStateFlow(repo.loadServers())
    val servers: StateFlow<List<VpnServerConfig>> = _servers.asStateFlow()

    private val _subscriptions = MutableStateFlow(repo.loadSubscriptions())
    val subscriptions: StateFlow<List<VpnSubscription>> = _subscriptions.asStateFlow()

    private val _selectedServerId = MutableStateFlow(repo.loadSelectedServerId() ?: _servers.value.firstOrNull()?.id)
    val selectedServerId: StateFlow<String?> = _selectedServerId.asStateFlow()

    private val _settings = MutableStateFlow(repo.loadSettings())
    val settings: StateFlow<VpnSettings> = _settings.asStateFlow()

    val runtime: StateFlow<VpnRuntimeSnapshot> = VpnRuntimeBus.state

    private val _isPinging = MutableStateFlow(false)
    val isPinging: StateFlow<Boolean> = _isPinging.asStateFlow()

    private val _isTesting204 = MutableStateFlow(false)
    val isTesting204: StateFlow<Boolean> = _isTesting204.asStateFlow()

    private val _toastMsg = MutableStateFlow<String?>(null)
    val toastMsg: StateFlow<String?> = _toastMsg.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private var pendingAutoConnectAfterConsent = false
    private var pendingServerAfterConsent: VpnServerConfig? = null
    private var pendingSlipNetProfileAfterConsent: SlipNetProfile? = null
    private var pendingSlipNetChainAfterConsent: SlipNetChain? = null

    fun clearToast() {
        _toastMsg.value = null
    }

    fun selectServer(id: String) {
        _selectedServerId.value = id
        repo.saveSelectedServerId(id)
    }

    fun importFromText(rawText: String) {
        val parsed = VpnUriParser.parseSubscriptionOrLinks(rawText)
        if (parsed.isEmpty()) {
            _toastMsg.value = "لینک معتبری (VLESS / VMess / Trojan / SS / HY2 / TUIC / WG) پیدا نشد."
            return
        }
        mergeServers(parsed)
        _toastMsg.value = "${parsed.size} سرور با موفقیت اضافه شد."
    }

    fun importFromSubscriptionUrl(url: String, customName: String = "") {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http", ignoreCase = true)) {
            _toastMsg.value = "آدرس سابسکریپشن باید با http یا https شروع شود."
            return
        }
        viewModelScope.launch {
            _toastMsg.value = "در حال دریافت سابسکریپشن و اطلاعات حجم..."
            val existingSub = _subscriptions.value.firstOrNull { it.url.equals(cleanUrl, ignoreCase = true) }
            val subId = existingSub?.id ?: UUID.randomUUID().toString()
            val res = repo.fetchSubscriptionWithMetadata(cleanUrl)
            res.onSuccess { meta ->
                val parsed = VpnUriParser.parseSubscriptionOrLinks(meta.body, subscriptionId = subId)
                if (parsed.isEmpty()) {
                    _toastMsg.value = "محتوای لینک دریافت شد اما سروری در آن نبود."
                } else {
                    // Replace old servers from this same subscription so refreshes stay clean
                    val remaining = _servers.value.filterNot { it.subscriptionId == subId }
                    val updatedServers = remaining + parsed
                    _servers.value = updatedServers
                    repo.saveServers(updatedServers)
                    if (_selectedServerId.value == null || updatedServers.none { it.id == _selectedServerId.value }) {
                        val firstId = parsed.firstOrNull()?.id ?: updatedServers.firstOrNull()?.id
                        _selectedServerId.value = firstId
                        repo.saveSelectedServerId(firstId)
                    }

                    val subName = customName.ifBlank {
                        meta.profileTitle ?: existingSub?.name ?: runCatching { java.net.URL(cleanUrl).host }.getOrDefault("سابسکریپشن")
                    }
                    val newSub = VpnSubscription(
                        id = subId,
                        name = subName,
                        url = cleanUrl,
                        uploadBytes = meta.uploadBytes,
                        downloadBytes = meta.downloadBytes,
                        totalBytes = meta.totalBytes,
                        expireEpochSec = meta.expireEpochSec,
                        lastUpdatedMs = System.currentTimeMillis(),
                        serverCount = parsed.size
                    )
                    val nextSubs = _subscriptions.value.filterNot { it.id == subId } + newSub
                    _subscriptions.value = nextSubs
                    repo.saveSubscriptions(nextSubs)
                    _toastMsg.value = "${parsed.size} سرور از «$subName» بروزرسانی شد."
                }
            }.onFailure { err ->
                _toastMsg.value = err.message ?: "خطا در دریافت سابسکریپشن"
            }
        }
    }

    fun refreshSubscription(subId: String) {
        val sub = _subscriptions.value.firstOrNull { it.id == subId } ?: return
        importFromSubscriptionUrl(sub.url, sub.name)
    }

    fun deleteSubscription(subId: String) {
        val nextSubs = _subscriptions.value.filterNot { it.id == subId }
        _subscriptions.value = nextSubs
        repo.saveSubscriptions(nextSubs)

        val nextServers = _servers.value.filterNot { it.subscriptionId == subId }
        _servers.value = nextServers
        repo.saveServers(nextServers)
        if (nextServers.none { it.id == _selectedServerId.value }) {
            val nextId = nextServers.firstOrNull()?.id
            _selectedServerId.value = nextId
            repo.saveSelectedServerId(nextId)
        }
        _toastMsg.value = "سابسکریپشن و سرورهای آن حذف شد."
    }


    fun updateServer(updated: VpnServerConfig) {
        val next = _servers.value.map { if (it.id == updated.id) updated else it }
        _servers.value = next
        repo.saveServers(next)
        _toastMsg.value = "تنظیمات سرور «${updated.name}» ذخیره شد."
    }

    fun duplicateServer(id: String) {
        val orig = _servers.value.firstOrNull { it.id == id } ?: return
        val copy = orig.copy(
            id = UUID.randomUUID().toString(),
            name = "${orig.name} (کپی)",
            pingMs = -1
        )
        val next = _servers.value + copy
        _servers.value = next
        repo.saveServers(next)
        _toastMsg.value = "کپی سرور ساخته شد."
    }

    fun triggerCoreUrlTest() {
        if (runtime.value.status != VpnStatus.CONNECTED) {
            _toastMsg.value = "ابتدا به یک سرور متصل شوید."
            return
        }
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, ZurvanVpnService::class.java).apply {
            action = ZurvanVpnService.ACTION_URL_TEST
        }
        ctx.startService(intent)
        _toastMsg.value = "درخواست تست نودهای هسته (Core URLTest) ارسال شد."
    }

    fun importFromQrImage(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val decoded = withContext(Dispatchers.IO) { VpnQrHelper.decodeQrFromUri(ctx, uri) }
            if (decoded.isNullOrBlank()) {
                _toastMsg.value = "QR کد معتبری در این تصویر شناسایی نشد."
                return@launch
            }
            val clean = decoded.trim()
            if (clean.startsWith("http", ignoreCase = true)) {
                importFromSubscriptionUrl(clean)
            } else {
                importFromText(clean)
            }
        }
    }

    fun deleteServer(id: String) {
        val updated = _servers.value.filterNot { it.id == id }
        _servers.value = updated
        repo.saveServers(updated)
        if (_selectedServerId.value == id) {
            val next = updated.firstOrNull()?.id
            _selectedServerId.value = next
            repo.saveSelectedServerId(next)
        }
    }

    fun clearAllServers() {
        _servers.value = emptyList()
        repo.saveServers(emptyList())
        _subscriptions.value = emptyList()
        repo.saveSubscriptions(emptyList())
        _selectedServerId.value = null
        repo.saveSelectedServerId(null)
        _toastMsg.value = "همه سرورها و سابسکریپشن‌ها پاک شدند."
    }

    fun updateSettings(transform: (VpnSettings) -> VpnSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        repo.saveSettings(next)
    }

    fun toggleBypassPackage(pkg: String) {
        updateSettings { cur ->
            val nextSet = if (cur.bypassedPackages.contains(pkg)) cur.bypassedPackages - pkg else cur.bypassedPackages + pkg
            cur.copy(bypassedPackages = nextSet)
        }
    }

    fun resetIranBypassDefaults() {
        updateSettings { it.copy(bypassIranApps = true, bypassedPackages = DEFAULT_IRAN_BYPASS_PACKAGES) }
        _toastMsg.value = "لیست پیش‌فرض برنامه‌های ایرانی بازنشانی شد."
    }

    fun loadInstalledApps() {
        if (_installedApps.value.isNotEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val pm = getApplication<Application>().packageManager
            val selfPkg = getApplication<Application>().packageName
            val apps = runCatching {
                pm.getInstalledApplications(PackageManager.GET_META_DATA)
                    .filter { it.packageName != selfPkg }
                    .map { appInfo ->
                        val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(appInfo.packageName)
                        InstalledAppInfo(packageName = appInfo.packageName, label = label)
                    }
                    .sortedBy { it.label.lowercase() }
            }.getOrDefault(emptyList())
            _installedApps.value = apps
        }
    }

    fun pingAllAndSelectFastest() {
        val list = _servers.value
        if (list.isEmpty()) {
            _toastMsg.value = "ابتدا حداقل یک سرور یا سابسکریپشن اضافه کنید."
            return
        }
        viewModelScope.launch {
            _isPinging.value = true
            val tested = repo.pingAllServers(list)
            _servers.value = tested
            repo.saveServers(tested)
            val best = tested.firstOrNull { it.pingMs in 1 until Int.MAX_VALUE }
            if (best != null) {
                selectServer(best.id)
                _toastMsg.value = "سریع‌ترین سرور (تست TLS/TCP): ${best.name} (${best.pingMs} ms)"
            } else {
                _toastMsg.value = "هیچ سروری به تست پینگ پاسخ نداد."
            }
            _isPinging.value = false
        }
    }

    fun testActiveTunnel204() {
        if (runtime.value.status != VpnStatus.CONNECTED) {
            _toastMsg.value = "ابتدا به یک سرور متصل شوید."
            return
        }
        viewModelScope.launch {
            _isTesting204.value = true
            val ms = repo.testActiveTunnelReal204Ms()
            VpnRuntimeBus.update { it.copy(realDelayMs = ms) }
            if (ms in 1 until Int.MAX_VALUE) {
                _toastMsg.value = "اینترنت تونل تایید شد! تاخیر واقعی: $ms ms"
                VpnRuntimeBus.appendLog("✓ Real HTTP 204 through tunnel: ${ms}ms")
            } else {
                _toastMsg.value = "تست 204 از داخل تونل ناموفق بود؛ سرور پاسخ نداد."
                VpnRuntimeBus.appendLog("✗ Real HTTP 204 probe timed out")
            }
            _isTesting204.value = false
        }
    }

    /**
     * Checks whether Android VpnService permission is needed.
     * Returns an Intent to launch via ActivityResultLauncher if user approval is required, or null if ready.
     */
    fun prepareConnectSelected(): Intent? {
        val target = resolveSelectedOrDnsttServer()
        if (target == null) {
            _toastMsg.value = "ابتدا یک سرور اضافه کنید یا حالت اتصال خودکار را بزنید."
            return null
        }
        val prep = VpnService.prepare(getApplication())
        if (prep != null) {
            pendingServerAfterConsent = target
            pendingAutoConnectAfterConsent = false
            return prep
        }
        launchVpnService(target)
        return null
    }

    fun prepareAutoConnectOnline(): Intent? {
        val url = _settings.value.autoConnectUrl.trim()
        if (!url.startsWith("http", ignoreCase = true) && _servers.value.isEmpty()) {
            _toastMsg.value = "در تنظیمات VPN، لینک متنی آنلاین سرورها (مثلاً Gist یا jsDelivr) را وارد کنید."
            return null
        }
        val prep = VpnService.prepare(getApplication())
        if (prep != null) {
            pendingAutoConnectAfterConsent = true
            pendingServerAfterConsent = null
            return prep
        }
        runAutoConnectOnlineFlow()
        return null
    }

    fun onVpnPermissionResult(granted: Boolean) {
        if (!granted) {
            pendingAutoConnectAfterConsent = false
            pendingServerAfterConsent = null
            pendingSlipNetProfileAfterConsent = null
            pendingSlipNetChainAfterConsent = null
            _toastMsg.value = "مجوز VPN اندروید تایید نشد."
            return
        }
        when {
            pendingSlipNetChainAfterConsent != null -> {
                val ch = pendingSlipNetChainAfterConsent!!
                pendingSlipNetChainAfterConsent = null
                connectSlipNetChainNow(ch)
            }
            pendingSlipNetProfileAfterConsent != null -> {
                val prof = pendingSlipNetProfileAfterConsent!!
                pendingSlipNetProfileAfterConsent = null
                connectSlipNetNow(prof)
            }
            pendingAutoConnectAfterConsent -> {
                pendingAutoConnectAfterConsent = false
                runAutoConnectOnlineFlow()
            }
            pendingServerAfterConsent != null -> {
                val srv = pendingServerAfterConsent!!
                pendingServerAfterConsent = null
                launchVpnService(srv)
            }
        }
    }

    fun disconnect() {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, ZurvanVpnService::class.java).apply {
            action = ZurvanVpnService.ACTION_STOP
        }
        ctx.startService(intent)
    }

    private fun runAutoConnectOnlineFlow() {
        viewModelScope.launch {
            VpnRuntimeBus.update { it.copy(status = VpnStatus.TESTING, errorMessage = null) }
            val url = _settings.value.autoConnectUrl.trim()
            if (url.startsWith("http", ignoreCase = true)) {
                VpnRuntimeBus.appendLog("⟳ Fetching online server list...")
                val res = repo.fetchSubscriptionWithMetadata(url)
                res.onSuccess { meta ->
                    val parsed = VpnUriParser.parseSubscriptionOrLinks(meta.body)
                    if (parsed.isNotEmpty()) {
                        mergeServers(parsed)
                        VpnRuntimeBus.appendLog("✓ Loaded ${parsed.size} servers from online URL")
                    }
                }.onFailure { err ->
                    VpnRuntimeBus.appendLog("⚠ Online fetch failed: ${err.message}")
                }
            }

            val candidates = _servers.value
            if (candidates.isEmpty()) {
                VpnRuntimeBus.update {
                    it.copy(
                        status = VpnStatus.ERROR,
                        errorMessage = "سروری برای اتصال خودکار پیدا نشد. لینک آنلاین را در تنظیمات بررسی کنید."
                    )
                }
                return@launch
            }

            _isPinging.value = true
            VpnRuntimeBus.appendLog("⟳ Running Smart TLS/TCP delay check on ${candidates.size} servers...")
            val tested = repo.pingAllServers(candidates)
            _servers.value = tested
            repo.saveServers(tested)
            _isPinging.value = false

            val best = tested.firstOrNull { it.pingMs in 1 until Int.MAX_VALUE } ?: tested.first()
            selectServer(best.id)
            VpnRuntimeBus.appendLog("★ Selected fastest: ${best.name} (${if (best.pingMs < Int.MAX_VALUE) "${best.pingMs} ms" else "fallback"})")
            launchVpnService(best)
        }
    }

    private fun resolveSelectedOrDnsttServer(): VpnServerConfig? {
        val s = _settings.value
        if (s.dnsttEnabled && s.dnsttDomain.isNotBlank() && s.dnsttPubKey.isNotBlank()) {
            return VpnServerConfig(
                id = "dnstt-local-10808",
                name = "SlipNet / DNSTT (127.0.0.1:10808)",
                protocol = VpnProtocol.SOCKS,
                server = "127.0.0.1",
                port = 10808,
                uuidOrPassword = ""
            )
        }
        val selId = _selectedServerId.value
        return _servers.value.firstOrNull { it.id == selId } ?: _servers.value.firstOrNull()
    }

    private fun launchVpnService(server: VpnServerConfig) {
        val ctx = getApplication<Application>()
        val s = _settings.value
        val pool = if (s.autoFailoverEnabled) {
            _servers.value
                .filter { it.protocol != VpnProtocol.SOCKS && it.pingMs != Int.MAX_VALUE }
                .ifEmpty { _servers.value }
        } else {
            emptyList()
        }
        val configJson = SingBoxConfigGenerator.buildConfig(server, s, pool)
        val failoverCount = if (s.autoFailoverEnabled && pool.size >= 2 && server.protocol != VpnProtocol.SOCKS) {
            pool.size.coerceAtMost(8)
        } else 1

        val intent = Intent(ctx, ZurvanVpnService::class.java).apply {
            action = ZurvanVpnService.ACTION_START
            putExtra(ZurvanVpnService.EXTRA_CONFIG_JSON, configJson)
            putExtra(ZurvanVpnService.EXTRA_SERVER_ID, server.id)
            putExtra(ZurvanVpnService.EXTRA_SERVER_NAME, server.name)
            putExtra(ZurvanVpnService.EXTRA_FAILOVER_COUNT, failoverCount)
            if (s.bypassIranApps) {
                putStringArrayListExtra(ZurvanVpnService.EXTRA_BYPASS_PACKAGES, ArrayList(s.bypassedPackages))
            }
            putExtra(ZurvanVpnService.EXTRA_DNSTT_ENABLED, s.dnsttEnabled)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_RESOLVER, s.dnsttResolver)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_DOMAIN, s.dnsttDomain)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_PUBKEY, s.dnsttPubKey)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    private fun mergeServers(incoming: List<VpnServerConfig>) {
        val existing = _servers.value
        val combined = (existing + incoming)
            .distinctBy { "${it.protocol}:${it.server}:${it.port}:${it.uuidOrPassword}:${it.path}:${it.wgPeerPublicKey}" }
        _servers.value = combined
        repo.saveServers(combined)
        if (_selectedServerId.value == null && combined.isNotEmpty()) {
            selectServer(combined.first().id)
        }
    }

    // ════════════════════════════════════════════════════════════════════════
    //  SLIPNET ULTRA ENGINE (All 16 Tunnels, 5-Mode Scanner, Multi-Hop, APK Share)
    // ════════════════════════════════════════════════════════════════════════
    private val slipPrefs by lazy {
        getApplication<Application>().getSharedPreferences("zurvan_slipnet_prefs", Context.MODE_PRIVATE)
    }

    private val _slipNetProfiles = MutableStateFlow<List<SlipNetProfile>>(loadSlipNetProfiles())
    val slipNetProfiles: StateFlow<List<SlipNetProfile>> = _slipNetProfiles.asStateFlow()

    private val _selectedSlipNetId = MutableStateFlow<String?>(slipPrefs.getString("selected_profile_id", null))
    val selectedSlipNetId: StateFlow<String?> = _selectedSlipNetId.asStateFlow()

    private val _slipNetChains = MutableStateFlow<List<SlipNetChain>>(loadSlipNetChains())
    val slipNetChains: StateFlow<List<SlipNetChain>> = _slipNetChains.asStateFlow()

    private val _slipNetSettings = MutableStateFlow(SlipNetSettings.load(application))
    val slipNetSettings: StateFlow<SlipNetSettings> = _slipNetSettings.asStateFlow()

    fun updateSlipNetSettings(transform: (SlipNetSettings) -> SlipNetSettings) {
        val next = transform(_slipNetSettings.value)
        _slipNetSettings.value = next
        SlipNetSettings.save(getApplication(), next)
    }

    private val _dnsScanResults = MutableStateFlow<List<DnsScanResult>>(emptyList())
    val dnsScanResults: StateFlow<List<DnsScanResult>> = _dnsScanResults.asStateFlow()

    private val _isDnsScanning = MutableStateFlow(false)
    val isDnsScanning: StateFlow<Boolean> = _isDnsScanning.asStateFlow()

    private val _dnsScanProgress = MutableStateFlow(0 to 0)
    val dnsScanProgress: StateFlow<Pair<Int, Int>> = _dnsScanProgress.asStateFlow()

    private val _dnsScanStatusNote = MutableStateFlow("")
    val dnsScanStatusNote: StateFlow<String> = _dnsScanStatusNote.asStateFlow()

    private val _importedCustomIps = MutableStateFlow("")
    val importedCustomIps: StateFlow<String> = _importedCustomIps.asStateFlow()

    private var dnsScanJob: Job? = null

    fun hasNativeSlipNetBinary(): Boolean {
        val dir = getApplication<Application>().applicationInfo.nativeLibraryDir ?: return false
        return File(dir, "libslipnet.so").exists()
    }

    fun hasNativeDnsttBinary(): Boolean {
        val dir = getApplication<Application>().applicationInfo.nativeLibraryDir ?: return false
        return File(dir, "libdnstt.so").exists()
    }

    fun getBundledSlipNetEngines(): Map<String, Boolean> {
        val dirPath = getApplication<Application>().applicationInfo.nativeLibraryDir
        val files = if (dirPath != null) File(dirPath).listFiles().orEmpty() else emptyArray()
        return linkedMapOf(
            "libslipnet" to files.any { it.name == "libslipnet.so" },
            "libdnstt" to files.any { it.name == "libdnstt.so" },
            "libslipstream" to files.any { it.name.startsWith("libslipstream") && it.name.endsWith(".so") },
            "libnaive" to files.any { it.name.startsWith("libnaive") && it.name.endsWith(".so") },
            "libtor" to files.any { it.name.startsWith("libtor") && it.name.endsWith(".so") }
        )
    }

    private fun loadSlipNetProfiles(): List<SlipNetProfile> {
        val raw = slipPrefs.getString("profiles_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { SlipNetProfile.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSlipNetProfiles(list: List<SlipNetProfile>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        slipPrefs.edit().putString("profiles_json", arr.toString()).apply()
    }

    private fun loadSlipNetChains(): List<SlipNetChain> {
        val raw = slipPrefs.getString("chains_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { SlipNetChain.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSlipNetChains(list: List<SlipNetChain>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        slipPrefs.edit().putString("chains_json", arr.toString()).apply()
    }

    fun selectSlipNetProfile(id: String) {
        _selectedSlipNetId.value = id
        slipPrefs.edit().putString("selected_profile_id", id).apply()
    }

    fun saveSlipNetProfile(profile: SlipNetProfile) {
        val cur = _slipNetProfiles.value.toMutableList()
        val idx = cur.indexOfFirst { it.id == profile.id }
        if (idx >= 0) cur[idx] = profile else cur.add(0, profile)
        _slipNetProfiles.value = cur
        persistSlipNetProfiles(cur)
        selectSlipNetProfile(profile.id)
        _toastMsg.value = "پروفایل اسلیپ‌نت «${profile.name}» ذخیره شد."
    }

    fun deleteSlipNetProfile(id: String) {
        val updated = _slipNetProfiles.value.filterNot { it.id == id }
        _slipNetProfiles.value = updated
        persistSlipNetProfiles(updated)
        if (_selectedSlipNetId.value == id) {
            val nextId = updated.firstOrNull()?.id
            _selectedSlipNetId.value = nextId
            slipPrefs.edit().putString("selected_profile_id", nextId).apply()
        }
    }

    fun importSlipNetUri(rawText: String): Boolean {
        val lines = rawText.lines().map { it.trim() }.filter { SlipNetUriCodec.isSlipNetUri(it) }
        val candidates = if (lines.isNotEmpty()) lines else listOf(rawText.trim())
        val imported = candidates.mapNotNull { SlipNetUriCodec.decode(it) }
        if (imported.isEmpty()) {
            _toastMsg.value = "لینک معتبر slipnet:// یا slipnet-enc:// پیدا نشد."
            return false
        }
        val merged = imported + _slipNetProfiles.value
        _slipNetProfiles.value = merged
        persistSlipNetProfiles(merged)
        selectSlipNetProfile(imported.first().id)
        val encCount = imported.count { it.isEncryptedUri }
        _toastMsg.value = if (encCount > 0) {
            "${imported.size} پروفایل اسلیپ‌نت ($encCount رمزنگاری‌شده) اضافه شد."
        } else {
            "${imported.size} پروفایل اسلیپ‌نت اضافه شد."
        }
        return true
    }

    fun exportSlipNetUri(profile: SlipNetProfile): String = SlipNetUriCodec.encode(profile)

    fun saveSlipNetChain(name: String, profileIds: List<String>) {
        if (profileIds.size < 2) {
            _toastMsg.value = "برای ساخت زنجیره حداقل ۲ پروفایل انتخاب کنید."
            return
        }
        val chain = SlipNetChain(name = name.trim().ifBlank { "زنجیره اسلیپ‌نت" }, profileIds = profileIds)
        val updated = listOf(chain) + _slipNetChains.value
        _slipNetChains.value = updated
        persistSlipNetChains(updated)
        _toastMsg.value = "زنجیره «${chain.name}» ساخته شد."
    }

    fun deleteSlipNetChain(id: String) {
        val updated = _slipNetChains.value.filterNot { it.id == id }
        _slipNetChains.value = updated
        persistSlipNetChains(updated)
    }

    fun applyScannedResolversToSelectedProfile(endpoints: List<String>) {
        if (endpoints.isEmpty()) return
        val selId = _selectedSlipNetId.value ?: _slipNetProfiles.value.firstOrNull()?.id
        val target = _slipNetProfiles.value.firstOrNull { it.id == selId }
        if (target == null) {
            _toastMsg.value = "ابتدا یک پروفایل اسلیپ‌نت بسازید یا ایمپورت کنید."
            return
        }
        val updated = target.copy(resolvers = endpoints.joinToString(","))
        saveSlipNetProfile(updated)
        _toastMsg.value = "${endpoints.size} Resolver برتر روی «${target.name}» اعمال شد."
    }

    fun prepareConnectSlipNet(profile: SlipNetProfile): Intent? {
        val ctx = getApplication<Application>()
        selectSlipNetProfile(profile.id)
        if (_slipNetSettings.value.proxyOnlyMode) {
            connectSlipNetNow(profile)
            return null
        }
        val prep = VpnService.prepare(ctx)
        if (prep != null) {
            pendingSlipNetProfileAfterConsent = profile
            pendingSlipNetChainAfterConsent = null
            pendingServerAfterConsent = null
            pendingAutoConnectAfterConsent = false
            return prep
        }
        connectSlipNetNow(profile)
        return null
    }

    fun connectSlipNetNow(profile: SlipNetProfile) {
        val ctx = getApplication<Application>()
        val s = _settings.value
        val needsExternal = SlipNetSingBoxBridge.needsExternalSlipNetProcess(profile)
        val engines = getBundledSlipNetEngines()
        val hasSlipBin = engines["libslipnet"] == true
        val hasDnsttBin = engines["libdnstt"] == true
        val hasSlipstreamBin = engines["libslipstream"] == true
        val hasNaiveBin = engines["libnaive"] == true

        val useNativeSshOverLocal = needsExternal && profile.tunnelType.usesSsh && (
            (!hasSlipBin && hasDnsttBin) ||
                (profile.tunnelType == SlipNetTunnelType.SLIPSTREAM_SSH && hasSlipstreamBin) ||
                (profile.tunnelType == SlipNetTunnelType.NAIVEPROXY_SSH && hasNaiveBin)
            )

        val ss = _slipNetSettings.value
        val configJson = SlipNetSingBoxBridge.generateSingBoxConfig(
            profile = profile,
            settings = s,
            slipSettings = ss,
            useNativeSshOverLocalTunnel = useNativeSshOverLocal
        )
        val slipUri = SlipNetUriCodec.encode(profile)

        val intent = Intent(ctx, ZurvanVpnService::class.java).apply {
            action = ZurvanVpnService.ACTION_START
            putExtra(ZurvanVpnService.EXTRA_CONFIG_JSON, configJson)
            putExtra(ZurvanVpnService.EXTRA_SERVER_ID, "slipnet_${profile.id}")
            putExtra(ZurvanVpnService.EXTRA_SERVER_NAME, "SlipNet • ${profile.name} (${profile.tunnelType.label})")
            putExtra(ZurvanVpnService.EXTRA_FAILOVER_COUNT, 1)
            if (s.bypassIranApps) {
                putStringArrayListExtra(ZurvanVpnService.EXTRA_BYPASS_PACKAGES, ArrayList(s.bypassedPackages))
            }
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_ENABLED, needsExternal)
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_URI, slipUri)
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_PROFILE_JSON, profile.toJson().toString())
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_RESOLVER, profile.primaryResolverWithPort())
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_PORT, profile.localProxyPort)
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_DIRECT, profile.directMode)
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_UTLS, profile.utlsFingerprint)
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_MAX_QSIZE, profile.maxQuerySize)
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_TRANSPORT, profile.dnsTransport.id)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_DOMAIN, profile.domain)
            putExtra(ZurvanVpnService.EXTRA_DNSTT_PUBKEY, profile.publicKey)
            putExtra(ZurvanVpnService.EXTRA_PROXY_ONLY_MODE, ss.proxyOnlyMode)
            putExtra(ZurvanVpnService.EXTRA_VPN_MTU, ss.vpnMtu)
            putExtra(ZurvanVpnService.EXTRA_AUTO_RECONNECT, ss.autoReconnect)
            putExtra(ZurvanVpnService.EXTRA_IDLE_DISCONNECT_MIN, ss.autoDisconnectIdleMin)
            putExtra(ZurvanVpnService.EXTRA_KILL_SWITCH, ss.killSwitchBlockOnDrop)
            putExtra(ZurvanVpnService.EXTRA_SPLIT_TUNNEL_MODE, ss.splitTunnelMode)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    fun prepareConnectSlipNetChain(chain: SlipNetChain): Intent? {
        val ctx = getApplication<Application>()
        val hops = chain.profileIds.mapNotNull { id -> _slipNetProfiles.value.firstOrNull { it.id == id } }
        if (hops.size < 2) {
            _toastMsg.value = "پروفایل‌های این زنجیره ناقص هستند."
            return null
        }
        if (_slipNetSettings.value.proxyOnlyMode) {
            connectSlipNetChainNow(chain)
            return null
        }
        val prep = VpnService.prepare(ctx)
        if (prep != null) {
            pendingSlipNetChainAfterConsent = chain
            pendingSlipNetProfileAfterConsent = null
            pendingServerAfterConsent = null
            pendingAutoConnectAfterConsent = false
            return prep
        }
        connectSlipNetChainNow(chain)
        return null
    }

    fun connectSlipNetChainNow(chain: SlipNetChain) {
        val ctx = getApplication<Application>()
        val s = _settings.value
        val hops = chain.profileIds.mapNotNull { id -> _slipNetProfiles.value.firstOrNull { it.id == id } }
        if (hops.size < 2) return

        val basePort = 10820
        val ss = _slipNetSettings.value
        val configJson = SlipNetSingBoxBridge.generateChainSingBoxConfig(hops, s, ss, basePort)
        val chainArr = JSONArray()
        hops.forEach { chainArr.put(it.toJson()) }

        val intent = Intent(ctx, ZurvanVpnService::class.java).apply {
            action = ZurvanVpnService.ACTION_START
            putExtra(ZurvanVpnService.EXTRA_CONFIG_JSON, configJson)
            putExtra(ZurvanVpnService.EXTRA_SERVER_ID, "slipnet_chain_${chain.id}")
            putExtra(ZurvanVpnService.EXTRA_SERVER_NAME, "Chain • ${chain.name} (${hops.size} پله)")
            putExtra(ZurvanVpnService.EXTRA_FAILOVER_COUNT, 1)
            if (s.bypassIranApps) {
                putStringArrayListExtra(ZurvanVpnService.EXTRA_BYPASS_PACKAGES, ArrayList(s.bypassedPackages))
            }
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_CHAIN_JSON, chainArr.toString())
            putExtra(ZurvanVpnService.EXTRA_SLIPNET_CHAIN_BASE_PORT, basePort)
            putExtra(ZurvanVpnService.EXTRA_PROXY_ONLY_MODE, ss.proxyOnlyMode)
            putExtra(ZurvanVpnService.EXTRA_VPN_MTU, ss.vpnMtu)
            putExtra(ZurvanVpnService.EXTRA_AUTO_RECONNECT, ss.autoReconnect)
            putExtra(ZurvanVpnService.EXTRA_IDLE_DISCONNECT_MIN, ss.autoDisconnectIdleMin)
            putExtra(ZurvanVpnService.EXTRA_KILL_SWITCH, ss.killSwitchBlockOnDrop)
            putExtra(ZurvanVpnService.EXTRA_SPLIT_TUNNEL_MODE, ss.splitTunnelMode)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    fun importResolverListFromUri(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val content = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            }.getOrDefault("")
            val expanded = SlipNetDnsScanner.expandIpList(content)
            if (expanded.isEmpty()) {
                _toastMsg.value = "هیچ IP یا رنج معتبری در فایل .txt پیدا نشد."
            } else {
                _importedCustomIps.value = content.trim()
                _toastMsg.value = "${expanded.size} آدرس Resolver از فایل بارگذاری شد."
            }
        }
    }

    fun shareZurvanApkOffline(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val srcApk = File(context.applicationInfo.sourceDir)
                val outDir = File(context.cacheDir, "shared_office").apply { mkdirs() }
                val outApk = File(outDir, "Zurvan-v30-SlipNet.apk")
                srcApk.copyTo(outApk, overwrite = true)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outApk)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/vnd.android.package-archive"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Zurvan v30 (SlipNet Ultra)")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    val chooser = Intent.createChooser(shareIntent, "ارسال آفلاین Zurvan APK (بلوتوث / Nearby)")
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(chooser)
                }
            } catch (e: Exception) {
                _toastMsg.value = "خطا در آماده‌سازی فایل APK: ${e.message}"
            }
        }
    }

    fun getLocalLanIpAddress(): String {
        return runCatching {
            val ifaces = java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = ifaces
                .filter { it.isUp && !it.isLoopback && !it.name.startsWith("tun") && !it.name.startsWith("rmnet") }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<java.net.Inet4Address>()
                .mapNotNull { it.hostAddress }
                .filter { !it.startsWith("127.") }
            candidates.firstOrNull { it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.") }
                ?: candidates.firstOrNull()
                ?: "192.168.43.1"
        }.getOrDefault("192.168.43.1")
    }

    fun toggleLanProxySharing(enabled: Boolean, port: Int = _settings.value.lanProxyPort) {
        val safePort = port.coerceIn(1024, 65535)
        updateSettings { it.copy(allowLanProxy = enabled, lanProxyPort = safePort) }
        _toastMsg.value = if (enabled) {
            "اشتراک هات‌اسپات فعال شد (${getLocalLanIpAddress()}:$safePort) — برای اعمال دوباره وصل شوید."
        } else {
            "اشتراک هات‌اسپات غیرفعال شد."
        }
    }

    fun exportSlipNetEncryptedUri(profile: SlipNetProfile, passphrase: String): String =
        SlipNetUriCodec.encodeEncrypted(profile, passphrase)

    fun importZurvanEncryptedUri(uri: String, passphrase: String): Boolean {
        val decoded = SlipNetUriCodec.decodeEncrypted(uri, passphrase)
        if (decoded == null) {
            _toastMsg.value = "رمز عبور اشتباه است یا لینک معتبر نیست."
            return false
        }
        saveSlipNetProfile(decoded)
        _toastMsg.value = "پروفایل رمزنگاری‌شده «${decoded.name}» بازگشایی و ذخیره شد."
        return true
    }

    fun exportSlipNetBackupJson(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val root = JSONObject().apply {
                    put("version", 32)
                    put("settings", _slipNetSettings.value.toJson())
                    put("profiles", JSONArray().apply { _slipNetProfiles.value.forEach { put(it.toJson()) } })
                    put("chains", JSONArray().apply { _slipNetChains.value.forEach { put(it.toJson()) } })
                }
                val outDir = File(context.cacheDir, "shared_office").apply { mkdirs() }
                val outFile = File(outDir, "zurvan_slipnet_backup.json")
                outFile.writeText(root.toString(2))
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Zurvan SlipNet Backup")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    val chooser = Intent.createChooser(shareIntent, "ذخیره فایل پشتیبان تنظیمات و پروفایل‌های اسلیپ‌نت")
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(chooser)
                }
            } catch (e: Exception) {
                _toastMsg.value = "خطا در تهیه پشتیبان: ${e.message}"
            }
        }
    }

    fun importSlipNetBackupJson(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val raw = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val root = JSONObject(raw)
                root.optJSONObject("settings")?.let { sObj ->
                    val restored = SlipNetSettings.fromJson(sObj)
                    _slipNetSettings.value = restored
                    SlipNetSettings.save(ctx, restored)
                }
                var profCount = 0
                root.optJSONArray("profiles")?.let { arr ->
                    val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { o -> SlipNetProfile.fromJson(o) } }
                    if (list.isNotEmpty()) {
                        val merged = (list + _slipNetProfiles.value).distinctBy { it.id }
                        _slipNetProfiles.value = merged
                        persistSlipNetProfiles(merged)
                        profCount = list.size
                    }
                }
                root.optJSONArray("chains")?.let { arr ->
                    val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { o -> SlipNetChain.fromJson(o) } }
                    if (list.isNotEmpty()) {
                        val merged = (list + _slipNetChains.value).distinctBy { it.id }
                        _slipNetChains.value = merged
                        persistSlipNetChains(merged)
                    }
                }
                _toastMsg.value = "پشتیبان اسلیپ‌نت ($profCount پروفایل + تنظیمات) با موفقیت بازیابی شد."
            } catch (e: Exception) {
                _toastMsg.value = "فایل پشتیبان معتبر نیست: ${e.message}"
            }
        }
    }

    fun exportHealthyScanResultsTxt(context: Context) {
        val list = _dnsScanResults.value
        if (list.isEmpty()) {
            _toastMsg.value = "هنوز نتیجه سالمی برای ذخیره وجود ندارد."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val outDir = File(context.cacheDir, "shared_office").apply { mkdirs() }
                val outFile = File(outDir, "slipnet_healthy_dns.txt")
                outFile.writeText(list.joinToString("\n") { it.endpoint() })
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Zurvan SlipNet Healthy DNS (${list.size})")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    val chooser = Intent.createChooser(shareIntent, "ذخیره یا اشتراک لیست DNSهای سالم")
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(chooser)
                }
            } catch (e: Exception) {
                _toastMsg.value = "خطا در خروجی گرفتن: ${e.message}"
            }
        }
    }

    fun startDnsScan(
        mode: DnsScanMode,
        testDomain: String,
        customIpText: String,
        customPort: Int = 53,
        concurrency: Int = 8,
        timeoutMs: Int = 1800
    ) {
        dnsScanJob?.cancel()
        val ctx = getApplication<Application>()
        val safePort = customPort.coerceIn(1, 65535)
        val selectedProfile = _slipNetProfiles.value.firstOrNull { it.id == _selectedSlipNetId.value }
            ?: _slipNetProfiles.value.firstOrNull()
        val hasSlipBin = hasNativeSlipNetBinary()

        val targets: List<SlipNetDnsScanner.ResolverTarget> = when {
            mode == DnsScanMode.QUICK_SINGLE -> SlipNetDnsScanner.expandIpList(customIpText, defaultPort = safePort, maxCount = 5)
            customIpText.isNotBlank() -> SlipNetDnsScanner.expandIpList(customIpText, defaultPort = safePort, maxCount = 5000)
            else -> SlipNetDnsScanner.DEFAULT_RESOLVERS.map { (ip, lbl) ->
                SlipNetDnsScanner.ResolverTarget(ip, safePort, lbl)
            }
        }
        if (targets.isEmpty()) {
            _toastMsg.value = "هیچ IP معتبری برای اسکن وارد نشده است."
            return
        }
        if ((mode == DnsScanMode.E2E_ONLY || mode == DnsScanMode.PRISM_VERIFIED) && (selectedProfile == null || !hasSlipBin)) {
            _toastMsg.value = if (selectedProfile == null) {
                "برای تست E2E / Prism ابتدا یک پروفایل اسلیپ‌نت انتخاب کنید."
            } else {
                "هسته بومی libslipnet.so یافت نشد؛ از حالت پیشرفته (UDP+TCP) استفاده کنید."
            }
            return
        }

        _dnsScanResults.value = emptyList()
        _isDnsScanning.value = true
        _dnsScanProgress.value = 0 to targets.size
        _dnsScanStatusNote.value = "در حال اسکن ${targets.size} سرور (${mode.label})..."

        val tryTcp = mode == DnsScanMode.ADVANCED_UDP_TCP || mode == DnsScanMode.QUICK_SINGLE
        val sem = Semaphore(if (mode == DnsScanMode.E2E_ONLY) 2 else concurrency.coerceIn(1, 24))
        val resultsLock = Any()
        val collected = ArrayList<DnsScanResult>()
        var doneCount = 0

        dnsScanJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                if (mode == DnsScanMode.E2E_ONLY && selectedProfile != null) {
                    val jobs = targets.map { t ->
                        async {
                            sem.withPermit {
                                val (ok, ms) = SlipNetDnsScanner.runE2eTunnelTest(ctx, selectedProfile, t.ip, t.port)
                                synchronized(resultsLock) {
                                    doneCount++
                                    if (ok) {
                                        collected.add(
                                            DnsScanResult(
                                                ip = t.ip, port = t.port, label = t.label,
                                                udpOk = true, latencyMs = ms, score = 6,
                                                e2eOk = true, e2eMs = ms
                                            )
                                        )
                                        collected.sortBy { it.e2eMs }
                                        _dnsScanResults.value = collected.toList()
                                    }
                                    _dnsScanProgress.value = doneCount to targets.size
                                }
                            }
                        }
                    }
                    jobs.awaitAll()
                } else {
                    // Phase 1: 6-point DNS probe
                    val jobs = targets.map { t ->
                        async {
                            sem.withPermit {
                                val r = SlipNetDnsScanner.probeResolver(
                                    ip = t.ip,
                                    port = t.port,
                                    label = t.label,
                                    testDomain = testDomain,
                                    tryTcpFallback = tryTcp,
                                    timeoutMs = timeoutMs.coerceIn(600, 6000)
                                )
                                synchronized(resultsLock) {
                                    doneCount++
                                    if (r.score > 0 || mode == DnsScanMode.QUICK_SINGLE) {
                                        collected.add(r)
                                        collected.sortWith(compareByDescending<DnsScanResult> { it.score }.thenBy { it.latencyMs })
                                        _dnsScanResults.value = collected.toList()
                                    }
                                    _dnsScanProgress.value = doneCount to targets.size
                                }
                            }
                        }
                    }
                    jobs.awaitAll()

                    // Phase 2: Auto E2E verification for SIMPLE_E2E or QUICK_SINGLE
                    if ((mode == DnsScanMode.SIMPLE_E2E || mode == DnsScanMode.QUICK_SINGLE) && selectedProfile != null && hasSlipBin) {
                        val topCandidates = collected.filter { it.score >= 4 }.take(if (mode == DnsScanMode.QUICK_SINGLE) 3 else 6)
                        if (topCandidates.isNotEmpty()) {
                            _dnsScanStatusNote.value = "در حال تست واقعی تانل (E2E) روی ${topCandidates.size} سرور برتر..."
                            for (cand in topCandidates) {
                                val (ok, ms) = SlipNetDnsScanner.runE2eTunnelTest(ctx, selectedProfile, cand.ip, cand.port)
                                synchronized(resultsLock) {
                                    val idx = collected.indexOfFirst { it.ip == cand.ip && it.port == cand.port }
                                    if (idx >= 0) {
                                        collected[idx] = collected[idx].copy(e2eOk = ok, e2eMs = ms)
                                        collected.sortWith(
                                            compareByDescending<DnsScanResult> { it.e2eOk }
                                                .thenByDescending { it.score }
                                                .thenBy { it.latencyMs }
                                        )
                                        _dnsScanResults.value = collected.toList()
                                    }
                                }
                            }
                        }
                    }

                    // Phase 2b: Prism server-verified SlipGate scan
                    if (mode == DnsScanMode.PRISM_VERIFIED && selectedProfile != null && hasSlipBin) {
                        val passing = collected.filter { it.score >= 4 }.map { SlipNetDnsScanner.ResolverTarget(it.ip, it.port, it.label) }
                        if (passing.isNotEmpty()) {
                            _dnsScanStatusNote.value = "در حال راستی‌آزمایی رمزنگاری Prism (SlipGate) روی ${passing.size} سرور..."
                            val prismMap = SlipNetDnsScanner.runPrismScan(ctx, selectedProfile, passing)
                            synchronized(resultsLock) {
                                for (i in collected.indices) {
                                    val hit = prismMap[collected[i].ip]
                                    if (hit != null) {
                                        collected[i] = collected[i].copy(prismVerified = hit.first, prismProbes = hit.second)
                                    }
                                }
                                collected.sortWith(
                                    compareByDescending<DnsScanResult> { it.prismVerified }
                                        .thenByDescending { it.score }
                                        .thenBy { it.latencyMs }
                                )
                                _dnsScanResults.value = collected.toList()
                            }
                        }
                    }
                }
                _dnsScanStatusNote.value = "اسکن کامل شد • ${collected.size} سرور پاسخگو"
            } finally {
                _isDnsScanning.value = false
            }
        }
    }

    fun stopDnsScan() {
        dnsScanJob?.cancel()
        _isDnsScanning.value = false
        _dnsScanStatusNote.value = "اسکن متوقف شد."
    }
}
