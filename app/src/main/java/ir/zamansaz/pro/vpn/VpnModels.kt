package ir.zamansaz.pro.vpn

import org.json.JSONArray
import org.json.JSONObject

enum class VpnProtocol(val label: String) {
    VLESS("VLESS"),
    VMESS("VMess"),
    TROJAN("Trojan"),
    SHADOWSOCKS("Shadowsocks"),
    HYSTERIA2("Hysteria2"),
    TUIC("TUIC"),
    WIREGUARD("WireGuard"),
    SOCKS("SOCKS5 / DNSTT")
}

enum class VpnStatus(val persianLabel: String) {
    DISCONNECTED("قطع است"),
    CONNECTING("در حال اتصال..."),
    TESTING("در حال تست سرورها..."),
    CONNECTED("متصل شد"),
    ERROR("خطا در اتصال")
}

data class VpnSubscription(
    val id: String,
    val name: String,
    val url: String,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireEpochSec: Long = 0L,
    val lastUpdatedMs: Long = 0L,
    val serverCount: Int = 0
) {
    val usedBytes: Long get() = (uploadBytes + downloadBytes).coerceAtLeast(0L)
    val remainingBytes: Long get() = if (totalBytes > 0L) (totalBytes - usedBytes).coerceAtLeast(0L) else -1L

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("url", url)
        put("uploadBytes", uploadBytes)
        put("downloadBytes", downloadBytes)
        put("totalBytes", totalBytes)
        put("expireEpochSec", expireEpochSec)
        put("lastUpdatedMs", lastUpdatedMs)
        put("serverCount", serverCount)
    }

    companion object {
        fun fromJson(obj: JSONObject): VpnSubscription = VpnSubscription(
            id = obj.optString("id"),
            name = obj.optString("name", "سابسکریپشن"),
            url = obj.optString("url"),
            uploadBytes = obj.optLong("uploadBytes", 0L),
            downloadBytes = obj.optLong("downloadBytes", 0L),
            totalBytes = obj.optLong("totalBytes", 0L),
            expireEpochSec = obj.optLong("expireEpochSec", 0L),
            lastUpdatedMs = obj.optLong("lastUpdatedMs", 0L),
            serverCount = obj.optInt("serverCount", 0)
        )
    }
}

data class VpnServerConfig(
    val id: String,
    val name: String,
    val protocol: VpnProtocol,
    val server: String,
    val port: Int,
    val uuidOrPassword: String,
    val rawUri: String = "",
    val subscriptionId: String = "",
    // Transport: tcp, ws, grpc, httpupgrade
    val network: String = "tcp",
    val path: String = "",
    val host: String = "",
    val serviceName: String = "",
    // Security: none, tls, reality
    val security: String = "none",
    val sni: String = "",
    val alpn: List<String> = emptyList(),
    val fingerprint: String = "chrome",
    val insecure: Boolean = false,
    // VLESS / Reality extras
    val flow: String = "",
    val realityPublicKey: String = "",
    val realityShortId: String = "",
    // VMess / Shadowsocks extras
    val cipher: String = "auto",
    val alterId: Int = 0,
    // Hysteria2 / TUIC / WireGuard extras
    val obfsType: String = "",
    val obfsPassword: String = "",
    val upMbps: Int = 50,
    val downMbps: Int = 100,
    val congestionControl: String = "bbr",
    val wgLocalAddress: String = "172.16.0.2/32",
    val wgPeerPublicKey: String = "",
    val wgPreSharedKey: String = "",
    val wgMtu: Int = 1280,
    val wgReserved: List<Int> = emptyList(),
    // Runtime ping (-1 = untested, Int.MAX_VALUE = timeout/failed)
    val pingMs: Int = -1
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("protocol", protocol.name)
        put("server", server)
        put("port", port)
        put("uuidOrPassword", uuidOrPassword)
        put("rawUri", rawUri)
        put("subscriptionId", subscriptionId)
        put("network", network)
        put("path", path)
        put("host", host)
        put("serviceName", serviceName)
        put("security", security)
        put("sni", sni)
        put("alpn", JSONArray(alpn))
        put("fingerprint", fingerprint)
        put("insecure", insecure)
        put("flow", flow)
        put("realityPublicKey", realityPublicKey)
        put("realityShortId", realityShortId)
        put("cipher", cipher)
        put("alterId", alterId)
        put("obfsType", obfsType)
        put("obfsPassword", obfsPassword)
        put("upMbps", upMbps)
        put("downMbps", downMbps)
        put("congestionControl", congestionControl)
        put("wgLocalAddress", wgLocalAddress)
        put("wgPeerPublicKey", wgPeerPublicKey)
        put("wgPreSharedKey", wgPreSharedKey)
        put("wgMtu", wgMtu)
        put("wgReserved", JSONArray(wgReserved))
        put("pingMs", pingMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): VpnServerConfig {
            val alpnList = mutableListOf<String>()
            val alpnArr = obj.optJSONArray("alpn")
            if (alpnArr != null) {
                for (i in 0 until alpnArr.length()) {
                    val v = alpnArr.optString(i)
                    if (v.isNotBlank()) alpnList.add(v)
                }
            }
            val reservedList = mutableListOf<Int>()
            val resArr = obj.optJSONArray("wgReserved")
            if (resArr != null) {
                for (i in 0 until resArr.length()) {
                    reservedList.add(resArr.optInt(i))
                }
            }
            return VpnServerConfig(
                id = obj.optString("id"),
                name = obj.optString("name", "Server"),
                protocol = runCatching { VpnProtocol.valueOf(obj.optString("protocol")) }.getOrDefault(VpnProtocol.VLESS),
                server = obj.optString("server"),
                port = obj.optInt("port", 443),
                uuidOrPassword = obj.optString("uuidOrPassword"),
                rawUri = obj.optString("rawUri"),
                subscriptionId = obj.optString("subscriptionId"),
                network = obj.optString("network", "tcp"),
                path = obj.optString("path"),
                host = obj.optString("host"),
                serviceName = obj.optString("serviceName"),
                security = obj.optString("security", "none"),
                sni = obj.optString("sni"),
                alpn = alpnList,
                fingerprint = obj.optString("fingerprint", "chrome"),
                insecure = obj.optBoolean("insecure", false),
                flow = obj.optString("flow"),
                realityPublicKey = obj.optString("realityPublicKey"),
                realityShortId = obj.optString("realityShortId"),
                cipher = obj.optString("cipher", "auto"),
                alterId = obj.optInt("alterId", 0),
                obfsType = obj.optString("obfsType"),
                obfsPassword = obj.optString("obfsPassword"),
                upMbps = obj.optInt("upMbps", 50),
                downMbps = obj.optInt("downMbps", 100),
                congestionControl = obj.optString("congestionControl", "bbr"),
                wgLocalAddress = obj.optString("wgLocalAddress", "172.16.0.2/32"),
                wgPeerPublicKey = obj.optString("wgPeerPublicKey"),
                wgPreSharedKey = obj.optString("wgPreSharedKey"),
                wgMtu = obj.optInt("wgMtu", 1280),
                wgReserved = reservedList,
                pingMs = obj.optInt("pingMs", -1)
            )
        }
    }
}

data class VpnSettings(
    val autoConnectUrl: String = "",
    val bypassIranApps: Boolean = true,
    val bypassedPackages: Set<String> = DEFAULT_IRAN_BYPASS_PACKAGES,
    val bypassIrDomains: Boolean = true,
    // Pro Anti-Censorship & Smart Routing (sing-box 1.13.14)
    val autoFailoverEnabled: Boolean = true,
    val enableTlsFragment: Boolean = false,
    val fragmentFallbackDelayMs: Int = 500,
    val enableMux: Boolean = false,
    val enableGeoIrRuleSets: Boolean = true,
    val enableAdBlock: Boolean = false,
    val autoConnectOnBoot: Boolean = false,
    // Optional SlipNet / dnstt-client settings (runs libdnstt.so on 127.0.0.1:10808 if bundled)
    val dnsttEnabled: Boolean = false,
    val dnsttResolver: String = "8.8.8.8:53",
    val dnsttDomain: String = "",
    val dnsttPubKey: String = "",
    val allowLanProxy: Boolean = false,
    val lanProxyPort: Int = 2080
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String
)

val DEFAULT_IRAN_BYPASS_PACKAGES: Set<String> = setOf(
    "cab.snapp.passenger",
    "cab.snapp.driver",
    "com.digikala",
    "ir.divar",
    "com.aparat",
    "ir.balad",
    "org.rajman.neshan.traffic.tehran.navigator",
    "ir.resaneh1.iptv",
    "ir.nasim",
    "ir.eitaa.messenger",
    "mobi.mmdt.ottplus",
    "com.tapsi.passenger",
    "com.sibche.aspardproject.app",
    "com.farsitel.bazaar",
    "ir.mservices.market",
    "com.samanpr.blu",
    "com.bmi.bam",
    "com.mellat.mobilebank",
    "ir.tejaratbank.tata.mobile.android.tejarat",
    "ir.sep.android.mobilebanking",
    "com.parsian.mobilebank",
    "ir.mci.ecareapp",
    "com.mtnirancell"
)

fun formatBytesHuman(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format("%.2f GB", bytes / gb)
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

fun formatSpeedHuman(bps: Long): String {
    if (bps <= 0L) return "0 B/s"
    return "${formatBytesHuman(bps)}/s"
}
