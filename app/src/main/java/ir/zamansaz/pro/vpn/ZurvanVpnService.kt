package ir.zamansaz.pro.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import ir.zamansaz.pro.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.lang.reflect.Proxy
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicBoolean

data class VpnRuntimeSnapshot(
    val status: VpnStatus = VpnStatus.DISCONNECTED,
    val activeServerId: String? = null,
    val activeServerName: String = "",
    val connectedSinceMs: Long = 0L,
    val downloadSpeedBps: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val totalUploadBytes: Long = 0L,
    val realDelayMs: Int = -1,
    val failoverPoolSize: Int = 1,
    val activeConnections: Int = 0,
    val usingCoreStats: Boolean = false,
    val errorMessage: String? = null,
    val logs: List<String> = emptyList()
)

fun diagnoseVpnErrorPersian(raw: String): String {
    val low = raw.lowercase()
    return when {
        low.contains("timeout") || low.contains("deadline exceeded") ->
            "سرور پاسخ نداد (Timeout) — احتمالاً فیلتر یا آفلاین است؛ سرور دیگری امتحان کنید یا TLS Fragment را روشن کنید."
        low.contains("tls") || low.contains("handshake") || low.contains("certificate") || low.contains("x509") ->
            "خطای دست‌دهی TLS/SNI — فعال کردن TLS Fragment یا بررسی SNI و allowInsecure می‌تواند مشکل را حل کند."
        low.contains("eof") || low.contains("connection reset") || low.contains("broken pipe") ->
            "اتصال توسط شبکه قطع شد (Reset/EOF) — تغییر پروتکل به Reality یا Hysteria2 معمولاً این مشکل را برطرف می‌کند."
        low.contains("connection refused") ->
            "پورت سرور بسته است یا سرویس روی سرور متوقف شده است."
        low.contains("permission") || low.contains("prepare") ->
            "مجوز VPN اندروید صادر نشده است؛ دوباره دکمه اتصال را بزنید."
        low.contains("rule_set") || low.contains("srs") ->
            "خطا در دانلود فایل GeoIP/GeoSite — می‌توانید در تنظیمات موقتاً Rule-Set را خاموش کنید."
        else -> raw
    }
}

object VpnRuntimeBus {
    private val _state = MutableStateFlow(VpnRuntimeSnapshot())
    val state: StateFlow<VpnRuntimeSnapshot> = _state.asStateFlow()

    fun update(transform: (VpnRuntimeSnapshot) -> VpnRuntimeSnapshot) {
        _state.value = transform(_state.value)
    }

    fun appendLog(line: String) {
        val clean = line.trim()
        if (clean.isEmpty()) return
        _state.value = _state.value.let { cur ->
            val next = (cur.logs + clean).takeLast(120)
            cur.copy(logs = next)
        }
    }
}

class ZurvanVpnService : VpnService() {

    companion object {
        private const val TAG = "ZurvanVpnService"
        private const val CHANNEL_ID = "zurvan_vpn_channel"
        private const val NOTIF_ID = 7741

        const val ACTION_START = "ir.zamansaz.pro.vpn.START"
        const val ACTION_STOP = "ir.zamansaz.pro.vpn.STOP"
        const val ACTION_URL_TEST = "ir.zamansaz.pro.vpn.URL_TEST"

        const val EXTRA_CONFIG_JSON = "extra_config_json"
        const val EXTRA_SERVER_ID = "extra_server_id"
        const val EXTRA_SERVER_NAME = "extra_server_name"
        const val EXTRA_BYPASS_PACKAGES = "extra_bypass_packages"
        const val EXTRA_DNSTT_ENABLED = "extra_dnstt_enabled"
        const val EXTRA_DNSTT_RESOLVER = "extra_dnstt_resolver"
        const val EXTRA_DNSTT_DOMAIN = "extra_dnstt_domain"
        const val EXTRA_DNSTT_PUBKEY = "extra_dnstt_pubkey"
        const val EXTRA_FAILOVER_COUNT = "extra_failover_count"

        private val libboxSetupDone = AtomicBoolean(false)

        fun startLastSavedConfig(context: Context): Boolean {
            if (VpnService.prepare(context) != null) return false
            val repo = VpnRepository(context)
            val servers = repo.loadServers()
            val selId = repo.loadSelectedServerId()
            val target = servers.firstOrNull { it.id == selId } ?: servers.firstOrNull() ?: return false
            val settings = repo.loadSettings()
            val pool = if (settings.autoFailoverEnabled) servers else emptyList()
            val configJson = SingBoxConfigGenerator.buildConfig(target, settings, pool)
            val failoverCount = if (settings.autoFailoverEnabled && servers.size >= 2) servers.size.coerceAtMost(8) else 1
            val startIntent = Intent(context, ZurvanVpnService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CONFIG_JSON, configJson)
                putExtra(EXTRA_SERVER_ID, target.id)
                putExtra(EXTRA_SERVER_NAME, target.name)
                putExtra(EXTRA_FAILOVER_COUNT, failoverCount)
                if (settings.bypassIranApps) {
                    putStringArrayListExtra(EXTRA_BYPASS_PACKAGES, ArrayList(settings.bypassedPackages))
                }
                putExtra(EXTRA_DNSTT_ENABLED, settings.dnsttEnabled)
                putExtra(EXTRA_DNSTT_RESOLVER, settings.dnsttResolver)
                putExtra(EXTRA_DNSTT_DOMAIN, settings.dnsttDomain)
                putExtra(EXTRA_DNSTT_PUBKEY, settings.dnsttPubKey)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(startIntent)
            } else {
                context.startService(startIntent)
            }
            return true
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunPfd: ParcelFileDescriptor? = null
    private var commandServerObj: Any? = null
    private var commandClientObj: Any? = null
    private var lastNetworkHandle: Long = -1L
    private var boxServiceObj: Any? = null
    private var dnsttProcess: Process? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var trafficJob: Job? = null
    private var bypassPackages: Set<String> = emptySet()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopTunnelAndSelf()
                return START_NOT_STICKY
            }
            ACTION_URL_TEST -> {
                serviceScope.launch { triggerInCoreUrlTest() }
                return START_STICKY
            }
            ACTION_START -> {
                val configJson = intent.getStringExtra(EXTRA_CONFIG_JSON).orEmpty()
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                val serverName = intent.getStringExtra(EXTRA_SERVER_NAME).orEmpty().ifBlank { "Zurvan VPN" }
                bypassPackages = intent.getStringArrayListExtra(EXTRA_BYPASS_PACKAGES)?.toSet() ?: emptySet()

                val dnsttEnabled = intent.getBooleanExtra(EXTRA_DNSTT_ENABLED, false)
                val dnsttResolver = intent.getStringExtra(EXTRA_DNSTT_RESOLVER).orEmpty()
                val dnsttDomain = intent.getStringExtra(EXTRA_DNSTT_DOMAIN).orEmpty()
                val dnsttPubKey = intent.getStringExtra(EXTRA_DNSTT_PUBKEY).orEmpty()
                val failoverCount = intent.getIntExtra(EXTRA_FAILOVER_COUNT, 1).coerceAtLeast(1)

                if (configJson.isBlank()) {
                    VpnRuntimeBus.update { it.copy(status = VpnStatus.ERROR, errorMessage = "کانفیگ VPN خالی است.") }
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundSafe("در حال اتصال به $serverName...")
                VpnRuntimeBus.update {
                    it.copy(
                        status = VpnStatus.CONNECTING,
                        activeServerId = serverId,
                        activeServerName = serverName,
                        downloadSpeedBps = 0L,
                        uploadSpeedBps = 0L,
                        totalDownloadBytes = 0L,
                        totalUploadBytes = 0L,
                        realDelayMs = -1,
                        failoverPoolSize = failoverCount,
                        errorMessage = null
                    )
                }
                VpnRuntimeBus.appendLog("▶ Starting sing-box 1.13.14 for $serverName")

                serviceScope.launch {
                    startSingBoxTunnel(
                        configJson = configJson,
                        serverName = serverName,
                        dnsttEnabled = dnsttEnabled,
                        dnsttResolver = dnsttResolver,
                        dnsttDomain = dnsttDomain,
                        dnsttPubKey = dnsttPubKey
                    )
                }
                return START_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        VpnRuntimeBus.appendLog("⚠ VPN permission revoked by system")
        stopTunnelAndSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        cleanupCore()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startSingBoxTunnel(
        configJson: String,
        serverName: String,
        dnsttEnabled: Boolean,
        dnsttResolver: String,
        dnsttDomain: String,
        dnsttPubKey: String
    ) {
        try {
            cleanupCore()

            if (dnsttEnabled && dnsttDomain.isNotBlank() && dnsttPubKey.isNotBlank()) {
                startOptionalDnsttClient(dnsttResolver, dnsttDomain, dnsttPubKey)
            }

            val pkg = resolveLibboxPackage()
            val libboxCls = Class.forName("$pkg.Libbox")

            // 1. One-time process-wide Libbox.setup(SetupOptions)
            if (libboxSetupDone.compareAndSet(false, true)) {
                val setupOptCls = Class.forName("$pkg.SetupOptions")
                val setupOpt = setupOptCls.getDeclaredConstructor().newInstance()
                val baseDir = File(filesDir, "singbox").apply { mkdirs() }
                val workDir = File(filesDir, "singbox_work").apply { mkdirs() }
                val tmpDir = File(cacheDir, "singbox_tmp").apply { mkdirs() }

                setProp(setupOpt, "BasePath", baseDir.absolutePath)
                setProp(setupOpt, "WorkingPath", workDir.absolutePath)
                setProp(setupOpt, "TempPath", tmpDir.absolutePath)
                setProp(setupOpt, "FixAndroidStack", true)
                setProp(setupOpt, "LogMaxLines", 300)

                val setupMethod = libboxCls.methods.firstOrNull { it.name == "setup" && it.parameterTypes.size == 1 }
                setupMethod?.invoke(null, setupOpt)
                VpnRuntimeBus.appendLog("✓ Libbox.setup initialized (fixAndroidStack=true)")
            }

            val platformCls = Class.forName("$pkg.PlatformInterface")
            val platformProxy = buildPlatformInterfaceProxy(pkg, platformCls)

            // 2. Prefer sing-box 1.13+ CommandServer architecture:
            //    Libbox.newCommandServer(CommandServerHandler, PlatformInterface)
            val newCmdServer2 = libboxCls.methods.firstOrNull {
                it.name == "newCommandServer" &&
                    it.parameterTypes.size == 2 &&
                    it.parameterTypes[1].name.endsWith("PlatformInterface")
            }

            if (newCmdServer2 != null) {
                val handlerCls = newCmdServer2.parameterTypes[0]
                val handlerProxy = buildCommandServerHandlerProxy(pkg, handlerCls)
                val server = newCmdServer2.invoke(null, handlerProxy, platformProxy)
                    ?: throw IllegalStateException("Libbox.newCommandServer returned null")
                commandServerObj = server

                server.javaClass.methods.firstOrNull { it.name == "start" && it.parameterTypes.isEmpty() }?.invoke(server)

                val startOrReload = server.javaClass.methods.firstOrNull {
                    it.name == "startOrReloadService" && it.parameterTypes.size == 2
                } ?: throw IllegalStateException("CommandServer.startOrReloadService not found")

                // OverrideOptions MUST be non-null in sing-box 1.13 (passing null panics Go!)
                val overrideCls = startOrReload.parameterTypes[1]
                val overrides = overrideCls.getDeclaredConstructor().newInstance()
                setProp(overrides, "AutoRedirect", false)

                startOrReload.invoke(server, configJson, overrides)
                VpnRuntimeBus.appendLog("✓ sing-box 1.13.14 CommandServer started")
            } else {
                // Fallback for legacy libbox builds with Libbox.newService(config, platform)
                val newServiceMethod = libboxCls.methods.firstOrNull {
                    it.name == "newService" && it.parameterTypes.size == 2
                } ?: throw IllegalStateException("Compatible Libbox entry point not found in libbox.aar")

                val box = newServiceMethod.invoke(null, configJson, platformProxy)
                    ?: throw IllegalStateException("Libbox.newService returned null")
                boxServiceObj = box
                box.javaClass.methods.firstOrNull { it.name == "start" && it.parameterTypes.isEmpty() }?.invoke(box)
                VpnRuntimeBus.appendLog("✓ sing-box BoxService started")
            }

            VpnRuntimeBus.update {
                it.copy(
                    status = VpnStatus.CONNECTED,
                    connectedSinceMs = System.currentTimeMillis(),
                    errorMessage = null
                )
            }
            updateNotification("متصل به $serverName")
            startCoreCommandClient(pkg, serverName)
            startTrafficMonitor(serverName)
        } catch (t: Throwable) {
            val rootCause = unwrapCause(t)
            val msg = rootCause.message ?: rootCause.javaClass.simpleName
            Log.e(TAG, "Failed to start sing-box", rootCause)
            VpnRuntimeBus.appendLog("✗ Error: $msg")
            cleanupCore()
            VpnRuntimeBus.update {
                it.copy(
                    status = VpnStatus.ERROR,
                    connectedSinceMs = 0L,
                    errorMessage = diagnoseVpnErrorPersian(msg)
                )
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun resolveLibboxPackage(): String {
        val candidates = listOf("io.nekohasekai.libbox", "libbox")
        for (pkg in candidates) {
            try {
                Class.forName("$pkg.Libbox")
                return pkg
            } catch (_: ClassNotFoundException) {
            }
        }
        throw IllegalStateException("هسته libbox.aar پیدا نشد. لطفاً APK بیلدشده از GitHub Actions را نصب کنید.")
    }

    private fun buildCommandServerHandlerProxy(pkg: String, handlerCls: Class<*>): Any {
        return Proxy.newProxyInstance(handlerCls.classLoader, arrayOf(handlerCls)) { _, method, args ->
            when (method.name) {
                "serviceStop" -> {
                    stopTunnelAndSelf()
                    null
                }
                "serviceReload" -> null
                "setSystemProxyEnabled" -> null
                "getSystemProxyStatus" -> {
                    val statusCls = Class.forName("$pkg.SystemProxyStatus")
                    val st = statusCls.getDeclaredConstructor().newInstance()
                    setProp(st, "Available", false)
                    setProp(st, "Enabled", false)
                    st
                }
                "writeDebugMessage" -> {
                    val msg = args?.firstOrNull()?.toString().orEmpty()
                    if (msg.isNotBlank()) VpnRuntimeBus.appendLog(msg)
                    null
                }
                "connectSSHAgent" -> -1
                "triggerNativeCrash" -> null
                else -> defaultReturnValue(method.returnType)
            }
        }
    }

    private fun buildPlatformInterfaceProxy(pkg: String, platformCls: Class<*>): Any {
        return Proxy.newProxyInstance(platformCls.classLoader, arrayOf(platformCls)) { _, method, args ->
            when (method.name) {
                "usePlatformAutoDetectInterfaceControl" -> true
                "autoDetectInterfaceControl" -> {
                    val fd = (args?.firstOrNull() as? Number)?.toInt() ?: -1
                    if (fd >= 0) {
                        val ok = protect(fd)
                        if (!ok) {
                            Log.w(TAG, "VpnService.protect($fd) returned false")
                        }
                    }
                    null
                }
                "openTun" -> {
                    val tunOptions = args?.firstOrNull()
                    openAndroidTun(tunOptions)
                }
                "startDefaultInterfaceMonitor" -> {
                    val listener = args?.firstOrNull()
                    if (listener != null) startNetworkMonitor(listener)
                    null
                }
                "closeDefaultInterfaceMonitor" -> {
                    stopNetworkMonitor()
                    null
                }
                "getInterfaces" -> buildNetworkInterfaceIterator(pkg)
                "underNetworkExtension" -> false
                "includeAllNetworks" -> false
                "useProcFS" -> false
                "usePlatformBridge" -> false
                "usePlatformShell" -> false
                "localDNSTransport" -> null
                "readWIFIState" -> null
                "clearDNSCache" -> null
                "sendNotification" -> null
                "cancelNotification" -> null
                "registerMyInterface" -> null
                "startNeighborMonitor" -> null
                "closeNeighborMonitor" -> null
                "systemCertificates" -> buildStringIterator(pkg, emptyList())
                "findConnectionOwner" -> {
                    // MUST throw exception when not found; returning null causes Go null-deref panic in libbox 1.13
                    throw Exception("connection owner not found")
                }
                "lookupUser" -> throw Exception("unsupported")
                else -> defaultReturnValue(method.returnType)
            }
        }
    }

    private fun openAndroidTun(tunOptions: Any?): Int {
        val builder = Builder()
            .setSession("Zurvan VPN")
            .setMtu(1500)

        var addedAddress = false
        if (tunOptions != null) {
            runCatching {
                val mtu = (tunOptions.javaClass.methods.firstOrNull { it.name == "getMTU" }?.invoke(tunOptions) as? Number)?.toInt()
                if (mtu != null && mtu > 500) builder.setMtu(mtu)
            }
            runCatching {
                val inet4Iter = tunOptions.javaClass.methods.firstOrNull { it.name == "getInet4Address" }?.invoke(tunOptions)
                if (inet4Iter != null) {
                    val hasNextM = inet4Iter.javaClass.methods.first { it.name == "hasNext" }
                    val nextM = inet4Iter.javaClass.methods.first { it.name == "next" }
                    while (hasNextM.invoke(inet4Iter) == true) {
                        val prefixObj = nextM.invoke(inet4Iter) ?: continue
                        val addr = prefixObj.javaClass.methods.first { it.name == "address" }.invoke(prefixObj).toString()
                        val prefixLen = (prefixObj.javaClass.methods.first { it.name == "prefix" }.invoke(prefixObj) as Number).toInt()
                        builder.addAddress(addr, prefixLen)
                        addedAddress = true
                    }
                }
            }
        }
        if (!addedAddress) {
            builder.addAddress("172.19.0.1", 30)
        }

        // Route all IPv4 traffic into TUN and set TUN peer DNS
        builder.addRoute("0.0.0.0", 0)
        builder.addDnsServer("172.19.0.2")

        // Always exclude Zurvan itself so proxy sockets never loop
        runCatching { builder.addDisallowedApplication(packageName) }

        // Split Tunneling: exclude user-selected / Iranian apps
        bypassPackages.forEach { pkgName ->
            if (pkgName.isNotBlank() && pkgName != packageName) {
                runCatching { builder.addDisallowedApplication(pkgName) }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        tunPfd?.close()
        val pfd = builder.establish()
            ?: throw IllegalStateException("امکان ایجاد رابط TUN وجود ندارد (مجوز VPN تایید نشد).")
        tunPfd = pfd
        VpnRuntimeBus.appendLog("✓ TUN established (fd=${pfd.fd}, bypass=${bypassPackages.size} apps)")
        return pfd.fd
    }

    private fun startNetworkMonitor(listener: Any) {
        stopNetworkMonitor()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                notifyDefaultInterface(cm, network, listener)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                notifyDefaultInterface(cm, network, listener)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                notifyDefaultInterface(cm, network, listener)
            }

            override fun onLost(network: Network) {
                invokeUpdateDefaultInterface(listener, "", -1, false, false)
            }
        }
        networkCallback = cb
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(req, cb) }

        // Report current active physical network immediately
        cm.activeNetwork?.let { active ->
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                notifyDefaultInterface(cm, active, listener)
            }
        }
    }

    private fun notifyDefaultInterface(cm: ConnectivityManager, network: Network, listener: Any) {
        val lp = cm.getLinkProperties(network) ?: return
        val caps = cm.getNetworkCapabilities(network)
        if (caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return
        val ifName = lp.interfaceName ?: return
        val ifIndex = runCatching { NetworkInterface.getByName(ifName)?.index ?: -1 }.getOrDefault(-1)
        val isExpensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == false
        val isConstrained = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED) == false
        invokeUpdateDefaultInterface(listener, ifName, ifIndex, isExpensive, isConstrained)
    }

    private fun invokeUpdateDefaultInterface(
        listener: Any,
        name: String,
        index: Int,
        isExpensive: Boolean,
        isConstrained: Boolean
    ) {
        runCatching {
            val m = listener.javaClass.methods.firstOrNull { it.name == "updateDefaultInterface" } ?: return
            when (m.parameterTypes.size) {
                2 -> m.invoke(listener, name, index)
                3 -> m.invoke(listener, name, index, isExpensive)
                4 -> m.invoke(listener, name, index, isExpensive, isConstrained)
            }
        }
    }

    private fun stopNetworkMonitor() {
        val cb = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { cm?.unregisterNetworkCallback(cb) }
    }

    private fun buildNetworkInterfaceIterator(pkg: String): Any {
        val iterCls = Class.forName("$pkg.NetworkInterfaceIterator")
        val niCls = Class.forName("$pkg.NetworkInterface")
        val list = mutableListOf<Any>()

        runCatching {
            val sysInterfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (sysNi in sysInterfaces) {
                val n = sysNi.name.orEmpty()
                if (n.startsWith("tun") || n.startsWith("ppp") || !sysNi.isUp) continue

                val addrStrings = sysNi.interfaceAddresses.mapNotNull { ia ->
                    val hostAddr = ia.address?.hostAddress ?: return@mapNotNull null
                    val cleanIp = hostAddr.substringBefore('%') // strip IPv6 %scope to avoid netip.ParsePrefix panic
                    val prefix = ia.networkPrefixLength.toInt()
                    if (prefix <= 0) return@mapNotNull null
                    if (ia.address is Inet4Address || ia.address is Inet6Address) {
                        "$cleanIp/$prefix"
                    } else null
                }
                if (addrStrings.isEmpty()) continue

                val item = niCls.getDeclaredConstructor().newInstance()
                setProp(item, "Name", n)
                setProp(item, "Index", sysNi.index)
                setProp(item, "MTU", sysNi.mtu.coerceAtLeast(1280))
                var flags = 1 // FlagUp
                if (sysNi.isUp) flags = flags or 2 // FlagRunning
                if (sysNi.isLoopback) flags = flags or 4
                if (sysNi.isPointToPoint) flags = flags or 8
                if (sysNi.supportsMulticast()) flags = flags or 16
                setProp(item, "Flags", flags)
                setProp(item, "Addresses", buildStringIterator(pkg, addrStrings))
                list.add(item)
            }
        }

        var idx = 0
        return Proxy.newProxyInstance(iterCls.classLoader, arrayOf(iterCls)) { _, method, _ ->
            when (method.name) {
                "hasNext" -> idx < list.size
                "next" -> if (idx < list.size) list[idx++] else null
                else -> defaultReturnValue(method.returnType)
            }
        }
    }

    private fun buildStringIterator(pkg: String, items: List<String>): Any {
        val iterCls = Class.forName("$pkg.StringIterator")
        var idx = 0
        return Proxy.newProxyInstance(iterCls.classLoader, arrayOf(iterCls)) { _, method, _ ->
            when (method.name) {
                "len" -> items.size
                "hasNext" -> idx < items.size
                "next" -> if (idx < items.size) items[idx++] else ""
                else -> defaultReturnValue(method.returnType)
            }
        }
    }

    private fun startOptionalDnsttClient(resolver: String, domain: String, pubKey: String) {
        val nativeDir = applicationInfo.nativeLibraryDir ?: return
        val bin = File(nativeDir, "libdnstt.so")
        if (!bin.exists()) {
            VpnRuntimeBus.appendLog("ℹ libdnstt.so not bundled; skipping local DNSTT runner")
            return
        }
        val cmd = listOf(
            bin.absolutePath,
            "-udp", resolver.ifBlank { "8.8.8.8:53" },
            "-pubkey", pubKey.trim(),
            domain.trim(),
            "127.0.0.1:10808"
        )
        dnsttProcess = ProcessBuilder(cmd).redirectErrorStream(true).start()
        VpnRuntimeBus.appendLog("✓ libdnstt.so started on 127.0.0.1:10808")
    }

    private fun stopTunnelAndSelf() {
        cleanupCore()
        VpnRuntimeBus.update {
            it.copy(
                status = VpnStatus.DISCONNECTED,
                connectedSinceMs = 0L,
                errorMessage = null
            )
        }
        VpnRuntimeBus.appendLog("■ VPN disconnected")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupCore() {
        stopNetworkMonitor()
        runCatching {
            commandServerObj?.let { srv ->
                srv.javaClass.methods.firstOrNull { it.name == "closeService" && it.parameterTypes.isEmpty() }?.invoke(srv)
                srv.javaClass.methods.firstOrNull { it.name == "close" && it.parameterTypes.isEmpty() }?.invoke(srv)
            }
        }
        commandServerObj = null

        runCatching {
            commandClientObj?.let { cli ->
                cli.javaClass.methods.firstOrNull { it.name == "disconnect" && it.parameterTypes.isEmpty() }?.invoke(cli)
            }
        }
        commandClientObj = null

        runCatching {
            boxServiceObj?.let { box ->
                box.javaClass.methods.firstOrNull { it.name == "close" && it.parameterTypes.isEmpty() }?.invoke(box)
            }
        }
        boxServiceObj = null

        runCatching { tunPfd?.close() }
        tunPfd = null

        runCatching { dnsttProcess?.destroy() }
        dnsttProcess = null

        trafficJob?.cancel()
        trafficJob = null
    }

    private fun startTrafficMonitor(serverName: String) {
        trafficJob?.cancel()
        trafficJob = serviceScope.launch {
            var prevRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
            var prevTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
            var totalRx = 0L
            var totalTx = 0L
            var tick = 0
            while (isActive && VpnRuntimeBus.state.value.status == VpnStatus.CONNECTED) {
                delay(1000L)
                val curRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
                val curTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
                val dRx = (curRx - prevRx).coerceAtLeast(0L)
                val dTx = (curTx - prevTx).coerceAtLeast(0L)
                prevRx = curRx
                prevTx = curTx
                totalRx += dRx
                totalTx += dTx
                if (!VpnRuntimeBus.state.value.usingCoreStats) {
                VpnRuntimeBus.update {
                    it.copy(
                        downloadSpeedBps = dRx,
                        uploadSpeedBps = dTx,
                        totalDownloadBytes = totalRx,
                        totalUploadBytes = totalTx
                    )
                }
                tick++
                if (tick % 2 == 0) {
                    updateNotification("$serverName • ↓ ${formatSpeedHuman(dRx)}  ↑ ${formatSpeedHuman(dTx)}")
                }
                }
            }
        }
    }


    private fun startCoreCommandClient(pkg: String, serverName: String) {
        serviceScope.launch {
            runCatching {
                val libboxCls = Class.forName("$pkg.Libbox")
                val handlerCls = Class.forName("$pkg.CommandClientHandler")
                val optionsCls = Class.forName("$pkg.CommandClientOptions")
                val options = optionsCls.getDeclaredConstructor().newInstance()

                // CommandStatus = 1 in sing-box libbox
                val cmdStatusVal = runCatching { libboxCls.getField("CommandStatus").getInt(null) }.getOrDefault(1)
                setProp(options, "Command", cmdStatusVal)
                setProp(options, "StatusInterval", 1_000_000_000L) // 1 second in nanoseconds

                val handlerProxy = Proxy.newProxyInstance(handlerCls.classLoader, arrayOf(handlerCls)) { _, method, args ->
                    when (method.name) {
                        "writeStatus" -> {
                            val st = args?.firstOrNull()
                            if (st != null) {
                                val up = readLongProp(st, "getUplink")
                                val down = readLongProp(st, "getDownlink")
                                val upTotal = readLongProp(st, "getUplinkTotal")
                                val downTotal = readLongProp(st, "getDownlinkTotal")
                                val conns = (readIntProp(st, "getConnectionsIn") + readIntProp(st, "getConnectionsOut")).coerceAtLeast(0)
                                VpnRuntimeBus.update {
                                    it.copy(
                                        downloadSpeedBps = down,
                                        uploadSpeedBps = up,
                                        totalDownloadBytes = downTotal,
                                        totalUploadBytes = upTotal,
                                        activeConnections = conns,
                                        usingCoreStats = true
                                    )
                                }
                                updateNotification("$serverName • ↓ ${formatSpeedHuman(down)}  ↑ ${formatSpeedHuman(up)}")
                            }
                            null
                        }
                        "writeLogs" -> {
                            val iter = args?.firstOrNull()
                            if (iter != null) {
                                val hasNext = iter.javaClass.methods.firstOrNull { it.name == "hasNext" }
                                val next = iter.javaClass.methods.firstOrNull { it.name == "next" }
                                while (hasNext?.invoke(iter) == true) {
                                    val line = next?.invoke(iter)?.toString().orEmpty()
                                    if (line.isNotBlank()) VpnRuntimeBus.appendLog(line)
                                }
                            }
                            null
                        }
                        else -> defaultReturnValue(method.returnType)
                    }
                }

                val newClient = libboxCls.methods.firstOrNull {
                    it.name == "newCommandClient" && it.parameterTypes.size == 2
                } ?: return@runCatching
                val client = newClient.invoke(null, handlerProxy, options) ?: return@runCatching
                client.javaClass.methods.firstOrNull { it.name == "connect" && it.parameterTypes.isEmpty() }?.invoke(client)
                commandClientObj = client
                VpnRuntimeBus.appendLog("✓ sing-box CommandClient connected (live core traffic stats active)")
            }.onFailure {
                VpnRuntimeBus.appendLog("ℹ CommandClient fallback to Android TrafficStats")
            }
        }
    }

    private fun triggerInCoreUrlTest() {
        runCatching {
            val client = commandClientObj
            val urlTestMethod = client?.javaClass?.methods?.firstOrNull {
                it.name == "urlTest" && it.parameterTypes.size == 1
            }
            if (client != null && urlTestMethod != null) {
                urlTestMethod.invoke(client, "proxy")
                VpnRuntimeBus.appendLog("⚡ Triggered sing-box native in-core URLTest on group 'proxy'")
            } else {
                // Fallback: force network reset so urltest re-evaluates
                commandServerObj?.let { srv ->
                    srv.javaClass.methods.firstOrNull { it.name == "resetNetwork" && it.parameterTypes.isEmpty() }?.invoke(srv)
                }
                VpnRuntimeBus.appendLog("⟳ ResetNetwork triggered to refresh proxy pool")
            }
        }
    }

    private fun readLongProp(target: Any, getterName: String): Long {
        return runCatching {
            val m = target.javaClass.methods.firstOrNull { it.name == getterName && it.parameterTypes.isEmpty() }
            (m?.invoke(target) as? Number)?.toLong() ?: 0L
        }.getOrDefault(0L)
    }

    private fun readIntProp(target: Any, getterName: String): Int {
        return runCatching {
            val m = target.javaClass.methods.firstOrNull { it.name == getterName && it.parameterTypes.isEmpty() }
            (m?.invoke(target) as? Number)?.toInt() ?: 0
        }.getOrDefault(0)
    }

    private fun setProp(target: Any, propName: String, value: Any?) {
        val setterName = "set$propName"
        val m = target.javaClass.methods.firstOrNull { it.name == setterName && it.parameterTypes.size == 1 }
        if (m != null) {
            val expected = m.parameterTypes[0]
            val converted = when {
                value is Int && (expected == Long::class.javaPrimitiveType || expected == Long::class.java) -> value.toLong()
                value is Long && (expected == Int::class.javaPrimitiveType || expected == Int::class.java) -> value.toInt()
                else -> value
            }
            runCatching { m.invoke(target, converted) }
        }
    }

    private fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Double::class.javaPrimitiveType -> 0.0
        Float::class.javaPrimitiveType -> 0f
        String::class.java -> ""
        else -> null
    }

    private fun unwrapCause(t: Throwable): Throwable {
        var cur: Throwable = t
        while (cur.cause != null && (cur is java.lang.reflect.InvocationTargetException || cur.message == null)) {
            cur = cur.cause!!
        }
        return cur
    }

    private fun startForegroundSafe(statusText: String) {
        createNotificationChannel()
        val notif = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(statusText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(statusText))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(CHANNEL_ID, "Zurvan VPN", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ZurvanVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Zurvan VPN (sing-box 1.13.14)")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "قطع اتصال", stopIntent)
            .build()
    }
}
