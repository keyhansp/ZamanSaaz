package ir.zamansaz.pro.vpn

import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates a verified sing-box 1.13.14 JSON configuration:
 * - TUN inbound: address ["172.19.0.1/30"], mtu 1500, auto_route true, strict_route false, stack "gvisor"
 * - route.auto_detect_interface = false (prevents connected-without-internet on Android VpnService)
 * - route.default_domain_resolver = "direct-dns"
 * - DNS: 1.1.1.1 via proxy ("proxy-dns") + 8.8.8.8 direct ("direct-dns") + hijack-dns on port 53
 * - Pro features: Hysteria2 / TUIC / WireGuard, TLS Fragment, Multiplex (h2mux),
 *   urltest automatic failover group, and sing-box 1.13 binary .srs Rule-Sets (geosite-ir, geoip-ir, adblock).
 */
object SingBoxConfigGenerator {

    private const val SRS_GEOSITE_IR = "https://cdn.jsdelivr.net/gh/SagerNet/sing-geosite@rule-set/geosite-ir.srs"
    private const val SRS_GEOIP_IR = "https://cdn.jsdelivr.net/gh/SagerNet/sing-geoip@rule-set/geoip-ir.srs"
    private const val SRS_ADBLOCK = "https://cdn.jsdelivr.net/gh/SagerNet/sing-geosite@rule-set/geosite-category-ads-all.srs"

    private val BUILTIN_IRAN_DOMAIN_SUFFIXES = listOf(
        ".ir",
        "shaparak.ir",
        "digikala.com",
        "snapp.ir",
        "divar.ir",
        "aparat.com",
        "filimo.com",
        "balad.ir",
        "neshan.org",
        "cafebazaar.ir",
        "tapsi.ir",
        "blu.bank",
        "bankmellat.ir",
        "bmi.ir",
        "bsi.ir",
        "tejaratbank.ir"
    )

    fun buildConfig(
        server: VpnServerConfig,
        settings: VpnSettings,
        failoverCandidates: List<VpnServerConfig> = emptyList()
    ): String {
        val root = JSONObject()

        // 1. Log
        root.put("log", JSONObject().apply {
            put("level", "info")
            put("timestamp", true)
        })

        // 2. DNS (sing-box 1.13 modern format: type + server)
        val dnsServers = JSONArray().apply {
            put(JSONObject().apply {
                put("tag", "proxy-dns")
                put("type", "udp")
                put("server", "1.1.1.1")
                put("detour", "proxy")
            })
            put(JSONObject().apply {
                put("tag", "direct-dns")
                put("type", "udp")
                put("server", "8.8.8.8")
            })
        }
        val dnsRules = JSONArray().apply {
            if (settings.bypassIrDomains) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(BUILTIN_IRAN_DOMAIN_SUFFIXES))
                    put("server", "direct-dns")
                })
                if (settings.enableGeoIrRuleSets) {
                    put(JSONObject().apply {
                        put("rule_set", JSONArray(listOf("geosite-ir")))
                        put("server", "direct-dns")
                    })
                }
            }
        }
        root.put("dns", JSONObject().apply {
            put("servers", dnsServers)
            if (dnsRules.length() > 0) put("rules", dnsRules)
            put("final", "proxy-dns")
            put("strategy", "ipv4_only")
        })

        // 3. Inbounds (TUN with gVisor stack)
        val tunInbound = JSONObject().apply {
            put("type", "tun")
            put("tag", "tun-in")
            put("address", JSONArray(listOf("172.19.0.1/30")))
            put("mtu", 1500)
            put("auto_route", true)
            put("strict_route", false)
            put("stack", "gvisor")
        }
        root.put("inbounds", JSONArray().apply { put(tunInbound) })

        // 4. Outbounds: either single "proxy" or "urltest" auto-failover group tagged "proxy"
        val outbounds = JSONArray()
        val orderedPool = buildList {
            add(server)
            if (settings.autoFailoverEnabled) {
                failoverCandidates
                    .filter { it.id != server.id && it.protocol != VpnProtocol.SOCKS }
                    .take(7)
                    .forEach { add(it) }
            }
        }

        if (settings.autoFailoverEnabled && orderedPool.size >= 2 && server.protocol != VpnProtocol.SOCKS) {
            val memberTags = mutableListOf<String>()
            orderedPool.forEachIndexed { idx, srv ->
                val tag = "node-$idx"
                memberTags.add(tag)
                outbounds.put(buildProxyOutbound(srv, settings, tag))
            }
            outbounds.put(JSONObject().apply {
                put("type", "urltest")
                put("tag", "proxy")
                put("outbounds", JSONArray(memberTags))
                put("url", "https://www.gstatic.com/generate_204")
                put("interval", "3m")
                put("tolerance", 50)
                put("interrupt_exist_connections", false)
            })
        } else {
            outbounds.put(buildProxyOutbound(server, settings, "proxy"))
        }

        outbounds.put(JSONObject().apply {
            put("type", "direct")
            put("tag", "direct")
        })
        root.put("outbounds", outbounds)

        // 5. Rule-Sets (sing-box 1.13 .srs binary format)
        val ruleSets = JSONArray()
        if (settings.bypassIrDomains && settings.enableGeoIrRuleSets) {
            ruleSets.put(JSONObject().apply {
                put("tag", "geosite-ir")
                put("type", "remote")
                put("format", "binary")
                put("url", SRS_GEOSITE_IR)
                put("download_detour", "proxy")
                put("update_interval", "7d")
            })
            ruleSets.put(JSONObject().apply {
                put("tag", "geoip-ir")
                put("type", "remote")
                put("format", "binary")
                put("url", SRS_GEOIP_IR)
                put("download_detour", "proxy")
                put("update_interval", "7d")
            })
        }
        if (settings.enableAdBlock) {
            ruleSets.put(JSONObject().apply {
                put("tag", "geosite-ads")
                put("type", "remote")
                put("format", "binary")
                put("url", SRS_ADBLOCK)
                put("download_detour", "proxy")
                put("update_interval", "7d")
            })
        }

        // 6. Route (auto_detect_interface = false, default_domain_resolver = "direct-dns", hijack-dns on port 53)
        val routeRules = JSONArray().apply {
            put(JSONObject().apply { put("action", "sniff") })
            put(JSONObject().apply {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })
            put(JSONObject().apply {
                put("port", 53)
                put("action", "hijack-dns")
            })
            if (settings.enableAdBlock) {
                put(JSONObject().apply {
                    put("rule_set", JSONArray(listOf("geosite-ads")))
                    put("action", "reject")
                })
            }
            put(JSONObject().apply {
                put("ip_is_private", true)
                put("action", "route")
                put("outbound", "direct")
            })
            if (settings.bypassIrDomains) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(BUILTIN_IRAN_DOMAIN_SUFFIXES))
                    put("action", "route")
                    put("outbound", "direct")
                })
                if (settings.enableGeoIrRuleSets) {
                    put(JSONObject().apply {
                        put("rule_set", JSONArray(listOf("geosite-ir", "geoip-ir")))
                        put("action", "route")
                        put("outbound", "direct")
                    })
                }
            }
        }
        root.put("route", JSONObject().apply {
            put("auto_detect_interface", false)
            put("default_domain_resolver", "direct-dns")
            put("rules", routeRules)
            if (ruleSets.length() > 0) put("rule_set", ruleSets)
            put("final", "proxy")
        })

        return root.toString(2)
    }

    private fun buildProxyOutbound(s: VpnServerConfig, settings: VpnSettings, tag: String): JSONObject {
        val out = JSONObject()
        out.put("tag", tag)
        out.put("server", s.server)
        out.put("server_port", s.port)

        when (s.protocol) {
            VpnProtocol.VLESS -> {
                out.put("type", "vless")
                out.put("uuid", s.uuidOrPassword)
                if (s.flow.isNotBlank()) out.put("flow", s.flow)
                attachTlsIfNeeded(out, s, settings)
                attachTransportIfNeeded(out, s)
                if (settings.enableMux && s.flow.isBlank()) attachMux(out)
            }
            VpnProtocol.VMESS -> {
                out.put("type", "vmess")
                out.put("uuid", s.uuidOrPassword)
                out.put("security", s.cipher.ifBlank { "auto" })
                out.put("alter_id", s.alterId)
                attachTlsIfNeeded(out, s, settings)
                attachTransportIfNeeded(out, s)
                if (settings.enableMux) attachMux(out)
            }
            VpnProtocol.TROJAN -> {
                out.put("type", "trojan")
                out.put("password", s.uuidOrPassword)
                attachTlsIfNeeded(out, s, settings, forceTlsDefault = true)
                attachTransportIfNeeded(out, s)
                if (settings.enableMux) attachMux(out)
            }
            VpnProtocol.SHADOWSOCKS -> {
                out.put("type", "shadowsocks")
                out.put("method", s.cipher.ifBlank { "chacha20-ietf-poly1305" })
                out.put("password", s.uuidOrPassword)
                if (settings.enableMux) attachMux(out)
            }
            VpnProtocol.HYSTERIA2 -> {
                out.put("type", "hysteria2")
                out.put("password", s.uuidOrPassword)
                out.put("up_mbps", s.upMbps.coerceIn(1, 2000))
                out.put("down_mbps", s.downMbps.coerceIn(1, 2000))
                if (s.obfsType.isNotBlank() && s.obfsPassword.isNotBlank()) {
                    out.put("obfs", JSONObject().apply {
                        put("type", s.obfsType)
                        put("password", s.obfsPassword)
                    })
                }
                out.put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", s.sni.ifBlank { s.server })
                    if (s.insecure) put("insecure", true)
                })
            }
            VpnProtocol.TUIC -> {
                out.put("type", "tuic")
                val uuid = s.uuidOrPassword.substringBefore(":")
                val pass = s.uuidOrPassword.substringAfter(":", "")
                out.put("uuid", uuid)
                if (pass.isNotBlank()) out.put("password", pass)
                out.put("congestion_control", s.congestionControl.ifBlank { "bbr" })
                out.put("tls", JSONObject().apply {
                    put("enabled", true)
                    put("server_name", s.sni.ifBlank { s.server })
                    put("alpn", JSONArray(s.alpn.ifEmpty { listOf("h3") }))
                    if (s.insecure) put("insecure", true)
                })
            }
            VpnProtocol.WIREGUARD -> {
                out.put("type", "wireguard")
                val addrs = s.wgLocalAddress.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                out.put("local_address", JSONArray(addrs.ifEmpty { listOf("172.16.0.2/32") }))
                out.put("private_key", s.uuidOrPassword)
                out.put("peer_public_key", s.wgPeerPublicKey)
                if (s.wgPreSharedKey.isNotBlank()) out.put("pre_shared_key", s.wgPreSharedKey)
                if (s.wgReserved.size == 3) out.put("reserved", JSONArray(s.wgReserved))
                out.put("mtu", s.wgMtu.coerceIn(1200, 1480))
            }
            VpnProtocol.SOCKS -> {
                out.put("type", "socks")
                out.put("version", "5")
                if (s.uuidOrPassword.contains(":")) {
                    out.put("username", s.uuidOrPassword.substringBefore(":"))
                    out.put("password", s.uuidOrPassword.substringAfter(":"))
                }
            }
        }
        return out
    }

    private fun attachMux(out: JSONObject) {
        out.put("multiplex", JSONObject().apply {
            put("enabled", true)
            put("protocol", "h2mux")
            put("max_connections", 4)
            put("min_streams", 4)
            put("padding", true)
        })
    }

    private fun attachTlsIfNeeded(
        out: JSONObject,
        s: VpnServerConfig,
        settings: VpnSettings,
        forceTlsDefault: Boolean = false
    ) {
        val sec = s.security.lowercase()
        val enabled = sec == "tls" || sec == "reality" || (forceTlsDefault && sec != "none")
        if (!enabled) return

        val tls = JSONObject().apply {
            put("enabled", true)
            val serverName = s.sni.ifBlank { s.host.ifBlank { s.server } }
            if (serverName.isNotBlank()) put("server_name", serverName)
            if (s.insecure) put("insecure", true)
            if (s.alpn.isNotEmpty()) put("alpn", JSONArray(s.alpn))
            if (s.fingerprint.isNotBlank()) {
                put("utls", JSONObject().apply {
                    put("enabled", true)
                    put("fingerprint", s.fingerprint)
                })
            }
            if (sec == "reality" && s.realityPublicKey.isNotBlank()) {
                put("reality", JSONObject().apply {
                    put("enabled", true)
                    put("public_key", s.realityPublicKey)
                    if (s.realityShortId.isNotBlank()) put("short_id", s.realityShortId)
                })
            }
            if (settings.enableTlsFragment && sec == "tls") {
                put("fragment", true)
                put("fragment_fallback_delay", "${settings.fragmentFallbackDelayMs.coerceIn(100, 2000)}ms")
            }
        }
        out.put("tls", tls)
    }

    private fun attachTransportIfNeeded(out: JSONObject, s: VpnServerConfig) {
        when (s.network.lowercase()) {
            "ws" -> {
                val tr = JSONObject().apply {
                    put("type", "ws")
                    put("path", s.path.ifBlank { "/" })
                    val wsHost = s.host.ifBlank { s.sni }
                    if (wsHost.isNotBlank()) {
                        put("headers", JSONObject().apply { put("Host", wsHost) })
                    }
                }
                out.put("transport", tr)
            }
            "grpc" -> {
                val tr = JSONObject().apply {
                    put("type", "grpc")
                    put("service_name", s.serviceName.ifBlank { s.path.removePrefix("/") })
                }
                out.put("transport", tr)
            }
            "httpupgrade" -> {
                val tr = JSONObject().apply {
                    put("type", "httpupgrade")
                    put("path", s.path.ifBlank { "/" })
                    val h = s.host.ifBlank { s.sni }
                    if (h.isNotBlank()) put("host", h)
                }
                out.put("transport", tr)
            }
        }
    }
}
