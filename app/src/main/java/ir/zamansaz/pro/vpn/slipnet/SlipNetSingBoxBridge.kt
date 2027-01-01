package ir.zamansaz.pro.vpn.slipnet

import ir.zamansaz.pro.vpn.VpnSettings
import org.json.JSONArray
import org.json.JSONObject

object SlipNetSingBoxBridge {

    fun needsExternalSlipNetProcess(profile: SlipNetProfile): Boolean {
        return when (profile.tunnelType) {
            SlipNetTunnelType.SSH -> profile.sshWsEnabled || profile.sshHttpProxyHost.isNotBlank() || profile.sshPayload.isNotBlank()
            SlipNetTunnelType.VLESS_CDN, SlipNetTunnelType.DOH -> false
            else -> true
        }
    }

    fun generateSingBoxConfig(
        profile: SlipNetProfile,
        settings: VpnSettings,
        slipSettings: SlipNetSettings = SlipNetSettings(),
        useNativeSshOverLocalTunnel: Boolean = false
    ): String {
        val root = JSONObject()
        root.put(
            "log",
            JSONObject()
                .put("level", if (slipSettings.debugLogging) "debug" else "info")
                .put("timestamp", true)
        )

        // ─── DNS Configuration ───
        val dnsServers = JSONArray()
        val remoteDnsAddr = slipSettings.customRemoteDns.ifBlank { "https://1.1.1.1/dns-query" }
        if (profile.tunnelType == SlipNetTunnelType.DOH) {
            dnsServers.put(
                JSONObject()
                    .put("tag", "doh-remote")
                    .put("address", profile.dohUrl.ifBlank { remoteDnsAddr })
                    .put("detour", "direct")
            )
        } else {
            dnsServers.put(
                JSONObject()
                    .put("tag", "dns-remote")
                    .put("address", remoteDnsAddr)
                    .put("detour", "proxy")
            )
            dnsServers.put(
                JSONObject()
                    .put("tag", "dns-local")
                    .put("address", profile.primaryResolver().substringBefore(":"))
                    .put("detour", "direct")
            )
        }

        val dnsRules = JSONArray()
        if (profile.tunnelType != SlipNetTunnelType.DOH) {
            dnsRules.put(JSONObject().put("outbound", JSONArray().put("any")).put("server", "dns-local"))
            if (settings.bypassIrDomains && !slipSettings.forceTunnelDns) {
                dnsRules.put(JSONObject().put("rule_set", "geosite-ir").put("server", "dns-local"))
            }
        }
        root.put(
            "dns",
            JSONObject()
                .put("servers", dnsServers)
                .put("rules", dnsRules)
                .put("final", if (profile.tunnelType == SlipNetTunnelType.DOH) "doh-remote" else "dns-remote")
                .put("strategy", if (slipSettings.enableIpv6) "prefer_ipv4" else "ipv4_only")
        )

        root.put("inbounds", buildStandardInbounds(settings, slipSettings))

        // ─── Outbounds ───
        val outbounds = JSONArray()
        when {
            profile.tunnelType == SlipNetTunnelType.DOH -> {
                outbounds.put(JSONObject().put("type", "direct").put("tag", "proxy"))
            }
            profile.tunnelType == SlipNetTunnelType.VLESS_CDN -> {
                outbounds.put(buildVlessOutbound(profile, settings, tag = "proxy", detour = null))
            }
            profile.tunnelType == SlipNetTunnelType.SSH && !needsExternalSlipNetProcess(profile) -> {
                outbounds.put(buildNativeSshOutbound(profile, tag = "proxy", detour = null))
            }
            useNativeSshOverLocalTunnel && profile.tunnelType.usesSsh -> {
                outbounds.put(buildNativeSshOutbound(profile, tag = "proxy", detour = "slipnet-local"))
                outbounds.put(buildLocalSocksOutbound(tag = "slipnet-local", port = profile.localProxyPort))
            }
            else -> {
                outbounds.put(buildLocalSocksOutbound(tag = "proxy", port = profile.localProxyPort))
            }
        }
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        outbounds.put(JSONObject().put("type", "block").put("tag", "block"))
        outbounds.put(JSONObject().put("type", "dns").put("tag", "dns-out"))
        root.put("outbounds", outbounds)

        root.put("route", buildRouteSection(listOf(profile), settings, slipSettings, isDohOnly = profile.tunnelType == SlipNetTunnelType.DOH))
        return root.toString(2)
    }

    fun generateChainSingBoxConfig(
        hops: List<SlipNetProfile>,
        settings: VpnSettings,
        slipSettings: SlipNetSettings = SlipNetSettings(),
        basePort: Int = 10820
    ): String {
        if (hops.size <= 1) {
            return generateSingBoxConfig(hops.firstOrNull() ?: SlipNetProfile(), settings, slipSettings)
        }
        val root = JSONObject()
        root.put(
            "log",
            JSONObject()
                .put("level", if (slipSettings.debugLogging) "debug" else "info")
                .put("timestamp", true)
        )

        val entry = hops.first()
        val remoteDnsAddr = slipSettings.customRemoteDns.ifBlank { "https://1.1.1.1/dns-query" }
        val dnsServers = JSONArray()
            .put(JSONObject().put("tag", "dns-remote").put("address", remoteDnsAddr).put("detour", "proxy"))
            .put(JSONObject().put("tag", "dns-local").put("address", entry.primaryResolver().substringBefore(":")).put("detour", "direct"))
        val dnsRules = JSONArray()
            .put(JSONObject().put("outbound", JSONArray().put("any")).put("server", "dns-local"))
        if (settings.bypassIrDomains && !slipSettings.forceTunnelDns) {
            dnsRules.put(JSONObject().put("rule_set", "geosite-ir").put("server", "dns-local"))
        }
        root.put(
            "dns",
            JSONObject()
                .put("servers", dnsServers)
                .put("rules", dnsRules)
                .put("final", "dns-remote")
                .put("strategy", if (slipSettings.enableIpv6) "prefer_ipv4" else "ipv4_only")
        )
        root.put("inbounds", buildStandardInbounds(settings, slipSettings))

        val outbounds = JSONArray()
        for (i in hops.indices) {
            val hop = hops[i]
            val isLast = i == hops.lastIndex
            val tag = if (isLast) "proxy" else "hop-$i"
            val prevTag = if (i > 0) "hop-${i - 1}" else null
            val hopPort = basePort + i

            when {
                hop.tunnelType == SlipNetTunnelType.VLESS_CDN -> {
                    outbounds.put(buildVlessOutbound(hop, settings, tag = tag, detour = prevTag))
                }
                hop.tunnelType == SlipNetTunnelType.SSH && !needsExternalSlipNetProcess(hop) -> {
                    outbounds.put(buildNativeSshOutbound(hop, tag = tag, detour = prevTag))
                }
                else -> {
                    outbounds.put(buildLocalSocksOutbound(tag = tag, port = hopPort, detour = prevTag))
                }
            }
        }
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        outbounds.put(JSONObject().put("type", "block").put("tag", "block"))
        outbounds.put(JSONObject().put("type", "dns").put("tag", "dns-out"))
        root.put("outbounds", outbounds)

        root.put("route", buildRouteSection(hops, settings, slipSettings, isDohOnly = false))
        return root.toString(2)
    }

    private fun buildStandardInbounds(settings: VpnSettings, slipSettings: SlipNetSettings): JSONArray = JSONArray().apply {
        // In Proxy-Only Mode, omit TUN inbound completely so Android's VPN slot is NOT used!
        if (!slipSettings.proxyOnlyMode) {
            val addrs = JSONArray().put("172.19.0.1/30")
            if (slipSettings.enableIpv6) addrs.put("fdfe:dcba:9876::1/126")
            put(
                JSONObject()
                    .put("type", "tun")
                    .put("tag", "tun-in")
                    .put("address", addrs)
                    .put("mtu", slipSettings.vpnMtu.coerceIn(1200, 1500))
                    .put("auto_route", true)
                    .put("strict_route", slipSettings.killSwitchBlockOnDrop)
                    .put("stack", "gvisor")
                    .put("sniff", true)
            )
        }
        val mixed = JSONObject()
            .put("type", "mixed")
            .put("tag", "mixed-in")
            .put("listen", if (settings.allowLanProxy) "0.0.0.0" else "127.0.0.1")
            .put("listen_port", settings.lanProxyPort.coerceIn(1024, 65535))
        if (slipSettings.proxyAuthEnabled && slipSettings.proxyAuthUser.isNotBlank()) {
            mixed.put(
                "users",
                JSONArray().put(
                    JSONObject()
                        .put("username", slipSettings.proxyAuthUser)
                        .put("password", slipSettings.proxyAuthPass)
                )
            )
        }
        put(mixed)
    }

    private fun buildLocalSocksOutbound(tag: String, port: Int, detour: String? = null): JSONObject = JSONObject().apply {
        put("type", "socks")
        put("tag", tag)
        put("server", "127.0.0.1")
        put("server_port", port)
        put("version", "5")
        if (!detour.isNullOrBlank()) put("detour", detour)
    }

    private fun buildVlessOutbound(
        profile: SlipNetProfile,
        settings: VpnSettings,
        tag: String,
        detour: String?
    ): JSONObject {
        val serverHost = profile.vlessCdnIp.ifBlank { profile.domain }
        val vless = JSONObject()
            .put("type", "vless")
            .put("tag", tag)
            .put("server", serverHost)
            .put("server_port", profile.vlessPort)
            .put("uuid", profile.vlessUuid)
            .put(
                "transport",
                JSONObject()
                    .put("type", "ws")
                    .put("path", profile.vlessWsPath.ifBlank { "/" })
                    .put("headers", JSONObject().put("Host", profile.domain.ifBlank { serverHost }))
            )
        if (!detour.isNullOrBlank()) vless.put("detour", detour)
        if (profile.vlessTls) {
            val tls = JSONObject()
                .put("enabled", true)
                .put("server_name", profile.domain.ifBlank { serverHost })
                .put("utls", JSONObject().put("enabled", true).put("fingerprint", "chrome"))
            if (settings.enableTlsFragment) {
                tls.put("fragment", true)
                tls.put("fragment_fallback_delay", "500ms")
            }
            vless.put("tls", tls)
        }
        return vless
    }

    private fun buildNativeSshOutbound(profile: SlipNetProfile, tag: String, detour: String?): JSONObject {
        val host = profile.sshHost.ifBlank { profile.domain }
        return JSONObject().apply {
            put("type", "ssh")
            put("tag", tag)
            put("server", host)
            put("server_port", profile.sshPort.coerceIn(1, 65535))
            put("user", profile.sshUsername.ifBlank { "root" })
            if (profile.sshPassword.isNotBlank()) put("password", profile.sshPassword)
            if (profile.sshPrivateKey.isNotBlank()) put("private_key", profile.sshPrivateKey)
            if (!detour.isNullOrBlank()) put("detour", detour)
        }
    }

    private fun buildRouteSection(
        profiles: List<SlipNetProfile>,
        settings: VpnSettings,
        slipSettings: SlipNetSettings,
        isDohOnly: Boolean
    ): JSONObject {
        val routeRules = JSONArray()
        routeRules.put(JSONObject().put("protocol", "dns").put("outbound", "dns-out"))
        if (slipSettings.bypassLanIps) {
            routeRules.put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
        }
        if (slipSettings.blockQuicUdp443 && !isDohOnly) {
            routeRules.put(JSONObject().put("protocol", "quic").put("outbound", "block"))
            routeRules.put(JSONObject().put("network", "udp").put("port", 443).put("outbound", "block"))
        }
        if (!isDohOnly) {
            val resolverIps = profiles.flatMap { it.resolverList() }
                .map { it.substringBefore(":") }
                .filter { it.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$""")) }
                .distinct()
            if (resolverIps.isNotEmpty()) {
                routeRules.put(
                    JSONObject()
                        .put("ip_cidr", JSONArray(resolverIps.map { "$it/32" }))
                        .put("outbound", "direct")
                )
            }
        }
        val ruleSets = JSONArray()
        if (settings.bypassIrDomains && !isDohOnly) {
            ruleSets.put(
                JSONObject()
                    .put("tag", "geosite-ir")
                    .put("type", "remote")
                    .put("format", "binary")
                    .put("url", "https://cdn.jsdelivr.net/gh/SagerNet/sing-geosite@rule-set/geosite-ir.srs")
                    .put("download_detour", "direct")
            )
            ruleSets.put(
                JSONObject()
                    .put("tag", "geoip-ir")
                    .put("type", "remote")
                    .put("format", "binary")
                    .put("url", "https://cdn.jsdelivr.net/gh/SagerNet/sing-geoip@rule-set/geoip-ir.srs")
                    .put("download_detour", "direct")
            )
            routeRules.put(
                JSONObject()
                    .put("rule_set", JSONArray().put("geosite-ir").put("geoip-ir"))
                    .put("outbound", "direct")
            )
        }
        val routeObj = JSONObject()
            .put("auto_detect_interface", !slipSettings.proxyOnlyMode)
            .put("final", if (isDohOnly) "direct" else "proxy")
            .put("rules", routeRules)
        if (ruleSets.length() > 0) {
            routeObj.put("rule_set", ruleSets)
        }
        return routeObj
    }
}
