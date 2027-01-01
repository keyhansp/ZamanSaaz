package ir.zamansaz.pro.vpn

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class SubscriptionFetchResult(
    val body: String,
    val profileTitle: String?,
    val uploadBytes: Long,
    val downloadBytes: Long,
    val totalBytes: Long,
    val expireEpochSec: Long
)

class VpnRepository(context: Context) {

    private val prefs = context.getSharedPreferences("zurvan_vpn_prefs", Context.MODE_PRIVATE)

    fun loadServers(): List<VpnServerConfig> {
        val raw = prefs.getString("servers_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                runCatching { VpnServerConfig.fromJson(arr.getJSONObject(idx)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun saveServers(servers: List<VpnServerConfig>) {
        val arr = JSONArray()
        servers.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("servers_json", arr.toString()).apply()
    }

    fun loadSubscriptions(): List<VpnSubscription> {
        val raw = prefs.getString("subscriptions_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                runCatching { VpnSubscription.fromJson(arr.getJSONObject(idx)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    fun saveSubscriptions(subs: List<VpnSubscription>) {
        val arr = JSONArray()
        subs.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("subscriptions_json", arr.toString()).apply()
    }

    fun loadSelectedServerId(): String? = prefs.getString("selected_server_id", null)

    fun saveSelectedServerId(id: String?) {
        prefs.edit().putString("selected_server_id", id).apply()
    }

    fun loadSettings(): VpnSettings {
        val savedPkgs = prefs.getStringSet("bypass_packages", null)
        return VpnSettings(
            autoConnectUrl = prefs.getString("auto_connect_url", "") ?: "",
            bypassIranApps = prefs.getBoolean("bypass_iran_apps", true),
            bypassedPackages = savedPkgs ?: DEFAULT_IRAN_BYPASS_PACKAGES,
            bypassIrDomains = prefs.getBoolean("bypass_ir_domains", true),
            autoFailoverEnabled = prefs.getBoolean("auto_failover_enabled", true),
            enableTlsFragment = prefs.getBoolean("enable_tls_fragment", false),
            fragmentFallbackDelayMs = prefs.getInt("fragment_fallback_delay_ms", 500),
            enableMux = prefs.getBoolean("enable_mux", false),
            enableGeoIrRuleSets = prefs.getBoolean("enable_geo_ir_rulesets", true),
            enableAdBlock = prefs.getBoolean("enable_adblock", false),
            autoConnectOnBoot = prefs.getBoolean("auto_connect_on_boot", false),
            dnsttEnabled = prefs.getBoolean("dnstt_enabled", false),
            dnsttResolver = prefs.getString("dnstt_resolver", "8.8.8.8:53") ?: "8.8.8.8:53",
            dnsttDomain = prefs.getString("dnstt_domain", "") ?: "",
            dnsttPubKey = prefs.getString("dnstt_pubkey", "") ?: "",
            allowLanProxy = prefs.getBoolean("allow_lan_proxy", false),
            lanProxyPort = prefs.getInt("lan_proxy_port", 2080).coerceIn(1024, 65535)
        )
    }

    fun saveSettings(s: VpnSettings) {
        prefs.edit()
            .putString("auto_connect_url", s.autoConnectUrl.trim())
            .putBoolean("bypass_iran_apps", s.bypassIranApps)
            .putStringSet("bypass_packages", s.bypassedPackages)
            .putBoolean("bypass_ir_domains", s.bypassIrDomains)
            .putBoolean("auto_failover_enabled", s.autoFailoverEnabled)
            .putBoolean("enable_tls_fragment", s.enableTlsFragment)
            .putInt("fragment_fallback_delay_ms", s.fragmentFallbackDelayMs)
            .putBoolean("enable_mux", s.enableMux)
            .putBoolean("enable_geo_ir_rulesets", s.enableGeoIrRuleSets)
            .putBoolean("enable_adblock", s.enableAdBlock)
            .putBoolean("auto_connect_on_boot", s.autoConnectOnBoot)
            .putBoolean("dnstt_enabled", s.dnsttEnabled)
            .putString("dnstt_resolver", s.dnsttResolver.trim())
            .putString("dnstt_domain", s.dnsttDomain.trim())
            .putString("dnstt_pubkey", s.dnsttPubKey.trim())
            .putBoolean("allow_lan_proxy", s.allowLanProxy)
            .putInt("lan_proxy_port", s.lanProxyPort.coerceIn(1024, 65535))
            .apply()
    }

    suspend fun fetchSubscriptionWithMetadata(urlString: String): Result<SubscriptionFetchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(urlString.trim()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 12_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ZurvanVPN/1.13.14 (Android; sing-box)")
                setRequestProperty("Accept", "*/*")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("خطای HTTP $code هنگام دریافت لیست سرورها")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val userInfo = conn.getHeaderField("subscription-userinfo")
                    ?: conn.getHeaderField("Subscription-Userinfo")
                    ?: ""
                val rawTitle = conn.getHeaderField("profile-title")
                    ?: conn.getHeaderField("Profile-Title")
                val parsedTitle = rawTitle?.let { t ->
                    if (t.startsWith("base64:", ignoreCase = true)) {
                        VpnUriParser.decodeBase64Flexible(t.substringAfter(":"))?.trim()
                    } else t.trim()
                }?.takeIf { it.isNotBlank() }

                val kv = mutableMapOf<String, Long>()
                userInfo.split(";").forEach { part ->
                    val eq = part.indexOf('=')
                    if (eq > 0) {
                        val k = part.substring(0, eq).trim().lowercase()
                        val v = part.substring(eq + 1).trim().toLongOrNull()
                        if (v != null) kv[k] = v
                    }
                }
                SubscriptionFetchResult(
                    body = body,
                    profileTitle = parsedTitle,
                    uploadBytes = kv["upload"] ?: 0L,
                    downloadBytes = kv["download"] ?: 0L,
                    totalBytes = kv["total"] ?: 0L,
                    expireEpochSec = kv["expire"] ?: 0L
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun fetchSubscriptionText(urlString: String): Result<String> =
        fetchSubscriptionWithMetadata(urlString).map { it.body }

    /**
     * Smart Real-Delay Probe:
     * - For TLS servers (VLESS/VMess/Trojan with security=tls), performs a real TLS SNI handshake
     *   to detect DPI/SNI drops rather than stopping at a bare TCP SYN/ACK.
     * - For Reality / SS / UDP protocols, measures TCP connect RTT (or fallback).
     */
    suspend fun measureSmartRealDelayMs(server: VpnServerConfig, timeoutMs: Int = 2800): Int = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            if (server.security.equals("tls", ignoreCase = true) &&
                server.protocol in setOf(VpnProtocol.VLESS, VpnProtocol.VMESS, VpnProtocol.TROJAN)
            ) {
                val rawSock = Socket()
                rawSock.connect(InetSocketAddress(server.server, server.port), timeoutMs)
                rawSock.soTimeout = timeoutMs
                val sniHost = server.sni.ifBlank { server.host.ifBlank { server.server } }
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (sslFactory.createSocket(rawSock, sniHost, server.port, true) as SSLSocket).use { ssl ->
                    val params = ssl.sslParameters
                    if (sniHost.isNotBlank() && !sniHost.all { it.isDigit() || it == '.' || it == ':' }) {
                        runCatching { params.serverNames = listOf(SNIHostName(sniHost)) }
                    }
                    ssl.sslParameters = params
                    ssl.startHandshake()
                }
                (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            } else {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(server.server, server.port), timeoutMs)
                }
                (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            }
        } catch (_: Exception) {
            Int.MAX_VALUE
        }
    }

    /**
     * End-to-End Active Tunnel Test: sends a real HTTPS generate_204 request through the active VPN tunnel.
     */
    suspend fun testActiveTunnelReal204Ms(timeoutMs: Int = 5000): Int = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val conn = (URL("https://www.gstatic.com/generate_204").openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                val code = conn.responseCode
                if (code == 204 || code in 200..299) {
                    (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                } else {
                    Int.MAX_VALUE
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            Int.MAX_VALUE
        }
    }

    suspend fun pingAllServers(servers: List<VpnServerConfig>): List<VpnServerConfig> = coroutineScope {
        servers.map { srv ->
            async(Dispatchers.IO) {
                val ms = measureSmartRealDelayMs(srv)
                srv.copy(pingMs = ms)
            }
        }.awaitAll().sortedWith(compareBy<VpnServerConfig> { it.pingMs == Int.MAX_VALUE || it.pingMs < 0 }.thenBy { it.pingMs })
    }
}
