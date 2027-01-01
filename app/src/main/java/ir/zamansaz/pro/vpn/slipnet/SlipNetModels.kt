package ir.zamansaz.pro.vpn.slipnet

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class SlipNetTunnelType(
    val id: String,
    val label: String,
    val category: String,
    val usesDnsTunnel: Boolean,
    val usesSsh: Boolean
) {
    DNSTT("dnstt", "DNSTT", "DNS Tunnel (KCP+Noise)", true, false),
    DNSTT_SSH("dnstt+ssh", "DNSTT + SSH", "DNS + SSH (بدون نشت DNS)", true, true),
    NOIZDNS("noizdns", "NoizDNS", "ضد DPI پیشرفته (Stealth)", true, false),
    NOIZDNS_SSH("noizdns+ssh", "NoizDNS + SSH", "ضد DPI + SSH", true, true),
    VAYDNS("vaydns", "VayDNS", "DNS بهینه (QNAME/Record قابل تنظیم)", true, false),
    VAYDNS_SSH("vaydns+ssh", "VayDNS + SSH", "VayDNS + SSH", true, true),
    SOAR("soar", "Soar", "Multi-Resolver DNS (X25519)", true, false),
    SOAR_SSH("soar+ssh", "Soar + SSH", "Soar + SSH", true, true),
    SLIPSTREAM("slipstream", "Slipstream", "QUIC پرسرعت (BBR/DCUBIC)", true, false),
    SLIPSTREAM_SSH("slipstream+ssh", "Slipstream + SSH", "QUIC + SSH", true, true),
    SSH("ssh", "SSH", "تانل SSH مستقیم / WS / Payload", false, true),
    NAIVEPROXY("naiveproxy", "NaiveProxy", "HTTPS (اثرانگشت واقعی Chrome)", false, false),
    NAIVEPROXY_SSH("naiveproxy+ssh", "NaiveProxy + SSH", "HTTPS + SSH", false, true),
    VLESS_CDN("vless", "VLESS (CDN)", "VLESS WebSocket پشت CDN", false, false),
    DOH("doh", "DoH (DNS Only)", "رمزنگاری DNS بدون تانل (RFC 8484)", false, false),
    TOR("tor", "Tor (Snowflake/obfs4)", "شبکه ناشناس Tor", false, false);

    companion object {
        fun fromId(raw: String): SlipNetTunnelType {
            val norm = raw.trim().lowercase().replace("_", "+").replace(" ", "")
            return values().firstOrNull {
                it.id == norm || it.name.lowercase() == norm
            } ?: DNSTT
        }
    }
}

enum class SlipNetDnsTransport(val id: String, val label: String) {
    UDP("udp", "UDP (پورت 53)"),
    TCP("tcp", "TCP (پورت 53)"),
    DOT("dot", "DoT (DNS over TLS)"),
    DOH("doh", "DoH (DNS over HTTPS)");

    companion object {
        fun fromId(raw: String): SlipNetDnsTransport =
            values().firstOrNull { it.id.equals(raw.trim(), true) } ?: UDP
    }
}

enum class SlipNetRecordType(val id: String) {
    TXT("TXT"),
    CNAME("CNAME"),
    A("A"),
    AAAA("AAAA"),
    MX("MX"),
    NS("NS"),
    SRV("SRV");

    companion object {
        fun fromId(raw: String): SlipNetRecordType =
            values().firstOrNull { it.id.equals(raw.trim(), true) } ?: TXT
    }
}

data class SlipNetProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "SlipNet Profile",
    val tunnelType: SlipNetTunnelType = SlipNetTunnelType.NOIZDNS,
    val domain: String = "",
    val resolvers: String = "8.8.8.8,1.1.1.1",
    val resolverPort: Int = 53,
    val resolverStrategy: String = "fastest", // fastest, round_robin, failover
    val dnsTransport: SlipNetDnsTransport = SlipNetDnsTransport.UDP,
    val directMode: Boolean = false,
    val localProxyPort: Int = 10809,
    val utlsFingerprint: String = "Chrome_120",
    // DNSTT / NoizDNS
    val publicKey: String = "",
    val stealthMode: Boolean = true,
    val maxQuerySize: Int = 0,
    // VayDNS
    val recordType: SlipNetRecordType = SlipNetRecordType.TXT,
    val maxQnameLength: Int = 101,
    val rateLimitRps: Int = 0,
    val idleTimeoutSec: Int = 120,
    val keepAliveSec: Int = 10,
    val clientIdSize: Int = 2,
    // Slipstream (QUIC)
    val congestionControl: String = "BBR", // BBR or DCUBIC
    val keepAliveMs: Int = 25000,
    val authoritativeMode: Boolean = false,
    val gsoEnabled: Boolean = false,
    // SSH & SSH Chaining (+WS / HTTP CONNECT / Payload)
    val sshHost: String = "",
    val sshPort: Int = 22,
    val sshUsername: String = "",
    val sshPassword: String = "",
    val sshPrivateKey: String = "",
    val sshCipher: String = "AES-128-GCM", // AES-128-GCM, ChaCha20, AES-128-CTR
    val sshWsEnabled: Boolean = false,
    val sshWsPath: String = "/",
    val sshWsUseTls: Boolean = true,
    val sshHttpProxyHost: String = "",
    val sshHttpProxyPort: Int = 8080,
    val sshCustomHost: String = "",
    val sshPayload: String = "",
    // NaiveProxy
    val naivePort: Int = 443,
    val naiveUser: String = "",
    val naivePass: String = "",
    // VLESS CDN
    val vlessUuid: String = "",
    val vlessWsPath: String = "/",
    val vlessCdnIp: String = "",
    val vlessPort: Int = 443,
    val vlessTls: Boolean = true,
    // DoH
    val dohUrl: String = "https://1.1.1.1/dns-query",
    // Tor (Snowflake / obfs4 / Meek / Custom bridges)
    val torBridgeType: String = "snowflake", // snowflake, obfs4, meek, direct
    val torCustomBridges: String = "",
    // Preserved verbatim slipnet:// or slipnet-enc:// URI
    val rawUri: String = "",
    val isEncryptedUri: Boolean = false
) {
    fun resolverList(): List<String> = resolvers
        .split(",", ";", "\n", " ")
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .ifEmpty { listOf("8.8.8.8") }

    fun primaryResolver(): String = resolverList().first()

    fun primaryResolverWithPort(): String {
        val r = primaryResolver()
        return if (r.contains(":")) r else "$r:${resolverPort.coerceIn(1, 65535)}"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("tunnelType", tunnelType.id)
        put("domain", domain)
        put("resolvers", resolvers)
        put("resolverPort", resolverPort)
        put("resolverStrategy", resolverStrategy)
        put("dnsTransport", dnsTransport.id)
        put("directMode", directMode)
        put("localProxyPort", localProxyPort)
        put("utlsFingerprint", utlsFingerprint)
        put("publicKey", publicKey)
        put("stealthMode", stealthMode)
        put("maxQuerySize", maxQuerySize)
        put("recordType", recordType.id)
        put("maxQnameLength", maxQnameLength)
        put("rateLimitRps", rateLimitRps)
        put("idleTimeoutSec", idleTimeoutSec)
        put("keepAliveSec", keepAliveSec)
        put("clientIdSize", clientIdSize)
        put("congestionControl", congestionControl)
        put("keepAliveMs", keepAliveMs)
        put("authoritativeMode", authoritativeMode)
        put("gsoEnabled", gsoEnabled)
        put("sshHost", sshHost)
        put("sshPort", sshPort)
        put("sshUsername", sshUsername)
        put("sshPassword", sshPassword)
        put("sshPrivateKey", sshPrivateKey)
        put("sshCipher", sshCipher)
        put("sshWsEnabled", sshWsEnabled)
        put("sshWsPath", sshWsPath)
        put("sshWsUseTls", sshWsUseTls)
        put("sshHttpProxyHost", sshHttpProxyHost)
        put("sshHttpProxyPort", sshHttpProxyPort)
        put("sshCustomHost", sshCustomHost)
        put("sshPayload", sshPayload)
        put("naivePort", naivePort)
        put("naiveUser", naiveUser)
        put("naivePass", naivePass)
        put("vlessUuid", vlessUuid)
        put("vlessWsPath", vlessWsPath)
        put("vlessCdnIp", vlessCdnIp)
        put("vlessPort", vlessPort)
        put("vlessTls", vlessTls)
        put("dohUrl", dohUrl)
        put("torBridgeType", torBridgeType)
        put("torCustomBridges", torCustomBridges)
        put("rawUri", rawUri)
        put("isEncryptedUri", isEncryptedUri)
    }

    companion object {
        fun fromJson(o: JSONObject): SlipNetProfile = SlipNetProfile(
            id = o.optString("id", UUID.randomUUID().toString()),
            name = o.optString("name", "SlipNet Profile"),
            tunnelType = SlipNetTunnelType.fromId(o.optString("tunnelType", "noizdns")),
            domain = o.optString("domain", ""),
            resolvers = o.optString("resolvers", "8.8.8.8,1.1.1.1"),
            resolverPort = o.optInt("resolverPort", 53).coerceIn(1, 65535),
            resolverStrategy = o.optString("resolverStrategy", "fastest"),
            dnsTransport = SlipNetDnsTransport.fromId(o.optString("dnsTransport", "udp")),
            directMode = o.optBoolean("directMode", false),
            localProxyPort = o.optInt("localProxyPort", 10809).coerceIn(1024, 65535),
            utlsFingerprint = o.optString("utlsFingerprint", "Chrome_120"),
            publicKey = o.optString("publicKey", ""),
            stealthMode = o.optBoolean("stealthMode", true),
            maxQuerySize = o.optInt("maxQuerySize", 0),
            recordType = SlipNetRecordType.fromId(o.optString("recordType", "TXT")),
            maxQnameLength = o.optInt("maxQnameLength", 101),
            rateLimitRps = o.optInt("rateLimitRps", 0),
            idleTimeoutSec = o.optInt("idleTimeoutSec", 120),
            keepAliveSec = o.optInt("keepAliveSec", 10),
            clientIdSize = o.optInt("clientIdSize", 2),
            congestionControl = o.optString("congestionControl", "BBR"),
            keepAliveMs = o.optInt("keepAliveMs", 25000),
            authoritativeMode = o.optBoolean("authoritativeMode", false),
            gsoEnabled = o.optBoolean("gsoEnabled", false),
            sshHost = o.optString("sshHost", ""),
            sshPort = o.optInt("sshPort", 22),
            sshUsername = o.optString("sshUsername", ""),
            sshPassword = o.optString("sshPassword", ""),
            sshPrivateKey = o.optString("sshPrivateKey", ""),
            sshCipher = o.optString("sshCipher", "AES-128-GCM"),
            sshWsEnabled = o.optBoolean("sshWsEnabled", false),
            sshWsPath = o.optString("sshWsPath", "/"),
            sshWsUseTls = o.optBoolean("sshWsUseTls", true),
            sshHttpProxyHost = o.optString("sshHttpProxyHost", ""),
            sshHttpProxyPort = o.optInt("sshHttpProxyPort", 8080),
            sshCustomHost = o.optString("sshCustomHost", ""),
            sshPayload = o.optString("sshPayload", ""),
            naivePort = o.optInt("naivePort", 443),
            naiveUser = o.optString("naiveUser", ""),
            naivePass = o.optString("naivePass", ""),
            vlessUuid = o.optString("vlessUuid", ""),
            vlessWsPath = o.optString("vlessWsPath", "/"),
            vlessCdnIp = o.optString("vlessCdnIp", ""),
            vlessPort = o.optInt("vlessPort", 443),
            vlessTls = o.optBoolean("vlessTls", true),
            dohUrl = o.optString("dohUrl", "https://1.1.1.1/dns-query"),
            torBridgeType = o.optString("torBridgeType", "snowflake"),
            torCustomBridges = o.optString("torCustomBridges", ""),
            rawUri = o.optString("rawUri", ""),
            isEncryptedUri = o.optBoolean("isEncryptedUri", false)
        )
    }
}

data class SlipNetChain(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val profileIds: List<String>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("profileIds", JSONArray(profileIds))
    }

    companion object {
        fun fromJson(o: JSONObject): SlipNetChain {
            val arr = o.optJSONArray("profileIds") ?: JSONArray()
            val ids = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
            return SlipNetChain(
                id = o.optString("id", UUID.randomUUID().toString()),
                name = o.optString("name", "زنجیره اسلیپ‌نت"),
                profileIds = ids
            )
        }
    }
}

enum class DnsScanMode(val label: String) {
    SIMPLE_E2E("ساده (DNS + E2E)"),
    ADVANCED_UDP_TCP("پیشرفته (UDP + TCP)"),
    E2E_ONLY("تست مستقیم E2E"),
    PRISM_VERIFIED("پریسم (تأیید SlipGate)"),
    QUICK_SINGLE("تست فوری تک-IP")
}

data class DnsScanResult(
    val ip: String,
    val port: Int = 53,
    val label: String = "",
    val udpOk: Boolean = false,
    val tcpOk: Boolean = false,
    val latencyMs: Int = -1,
    val score: Int = 0, // 0..6
    val nsOk: Boolean = false,
    val txtOk: Boolean = false,
    val rndOk: Boolean = false,
    val ednsOk: Boolean = false,
    val nxdOk: Boolean = false,
    val dpiClean: Boolean = false,
    val e2eOk: Boolean = false,
    val e2eMs: Int = -1,
    val prismVerified: Boolean = false,
    val prismProbes: String = ""
) {
    fun endpoint(): String = if (port == 53) ip else "$ip:$port"
}
