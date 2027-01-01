package ir.zamansaz.pro.vpn.slipnet

import android.content.Context
import org.json.JSONObject

data class SlipNetSettings(
    // 1. Connection & Mode
    val proxyOnlyMode: Boolean = false,           // Run local SOCKS5/HTTP proxy WITHOUT opening Android VPN/TUN
    val autoReconnect: Boolean = true,            // Watchdog auto-restart on tunnel drop/network change
    val autoDisconnectIdleMin: Int = 0,           // 0 = disabled, or 15 / 30 / 60 / 120 minutes
    val killSwitchBlockOnDrop: Boolean = false,   // Block traffic if tunnel drops (no leak fallback)

    // 2. Network & Tunnel Tuning
    val vpnMtu: Int = 1360,                       // 1280, 1360, 1400, 1500
    val blockQuicUdp443: Boolean = true,          // Block QUIC/UDP 443 to stop DNS tunnel congestion
    val dnsWorkers: Int = 4,                      // 1 (per-query), 2, 4, 8, 16
    val enableIpv6: Boolean = false,              // IPv6 dual-stack TUN & DNS
    val customRemoteDns: String = "https://1.1.1.1/dns-query",
    val forceTunnelDns: Boolean = true,           // Prevent ISP DNS leaks

    // 3. Proxy & LAN Sharing
    val proxyAuthEnabled: Boolean = false,
    val proxyAuthUser: String = "",
    val proxyAuthPass: String = "",

    // 4. Routing & Split Tunneling
    val bypassLanIps: Boolean = true,
    val splitTunnelMode: String = "exclude",      // "exclude" (bypass selected) or "include" (ONLY selected apps use VPN)

    // 5. Diagnostics
    val debugLogging: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("proxyOnlyMode", proxyOnlyMode)
        put("autoReconnect", autoReconnect)
        put("autoDisconnectIdleMin", autoDisconnectIdleMin)
        put("killSwitchBlockOnDrop", killSwitchBlockOnDrop)
        put("vpnMtu", vpnMtu)
        put("blockQuicUdp443", blockQuicUdp443)
        put("dnsWorkers", dnsWorkers)
        put("enableIpv6", enableIpv6)
        put("customRemoteDns", customRemoteDns)
        put("forceTunnelDns", forceTunnelDns)
        put("proxyAuthEnabled", proxyAuthEnabled)
        put("proxyAuthUser", proxyAuthUser)
        put("proxyAuthPass", proxyAuthPass)
        put("bypassLanIps", bypassLanIps)
        put("splitTunnelMode", splitTunnelMode)
        put("debugLogging", debugLogging)
    }

    companion object {
        fun fromJson(o: JSONObject): SlipNetSettings = SlipNetSettings(
            proxyOnlyMode = o.optBoolean("proxyOnlyMode", false),
            autoReconnect = o.optBoolean("autoReconnect", true),
            autoDisconnectIdleMin = o.optInt("autoDisconnectIdleMin", 0).coerceIn(0, 720),
            killSwitchBlockOnDrop = o.optBoolean("killSwitchBlockOnDrop", false),
            vpnMtu = o.optInt("vpnMtu", 1360).coerceIn(1200, 1500),
            blockQuicUdp443 = o.optBoolean("blockQuicUdp443", true),
            dnsWorkers = o.optInt("dnsWorkers", 4).coerceIn(1, 32),
            enableIpv6 = o.optBoolean("enableIpv6", false),
            customRemoteDns = o.optString("customRemoteDns", "https://1.1.1.1/dns-query").ifBlank { "https://1.1.1.1/dns-query" },
            forceTunnelDns = o.optBoolean("forceTunnelDns", true),
            proxyAuthEnabled = o.optBoolean("proxyAuthEnabled", false),
            proxyAuthUser = o.optString("proxyAuthUser", ""),
            proxyAuthPass = o.optString("proxyAuthPass", ""),
            bypassLanIps = o.optBoolean("bypassLanIps", true),
            splitTunnelMode = if (o.optString("splitTunnelMode", "exclude") == "include") "include" else "exclude",
            debugLogging = o.optBoolean("debugLogging", false)
        )

        fun load(context: Context): SlipNetSettings {
            val prefs = context.getSharedPreferences("zurvan_slipnet_prefs", Context.MODE_PRIVATE)
            val raw = prefs.getString("slipnet_settings_json", null) ?: return SlipNetSettings()
            return runCatching { fromJson(JSONObject(raw)) }.getOrDefault(SlipNetSettings())
        }

        fun save(context: Context, settings: SlipNetSettings) {
            val prefs = context.getSharedPreferences("zurvan_slipnet_prefs", Context.MODE_PRIVATE)
            prefs.edit().putString("slipnet_settings_json", settings.toJson().toString()).apply()
        }
    }
}
