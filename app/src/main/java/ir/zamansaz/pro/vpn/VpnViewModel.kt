package ir.zamansaz.pro.vpn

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
            _toastMsg.value = "مجوز VPN اندروید تایید نشد."
            return
        }
        when {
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
}
