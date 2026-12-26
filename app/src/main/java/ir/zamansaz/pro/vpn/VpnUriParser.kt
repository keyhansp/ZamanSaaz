package ir.zamansaz.pro.vpn

import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID

object VpnUriParser {

    fun parseSubscriptionOrLinks(rawText: String, subscriptionId: String = ""): List<VpnServerConfig> {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return emptyList()

        val candidates = mutableListOf<String>()
        val directLines = trimmed.lines().map { it.trim() }.filter { isSupportedUri(it) }
        if (directLines.isNotEmpty()) {
            candidates.addAll(directLines)
        } else {
            val decoded = decodeBase64Flexible(trimmed)
            if (decoded != null) {
                decoded.lines().map { it.trim() }.filter { isSupportedUri(it) }.forEach { candidates.add(it) }
            }
        }
        return candidates.mapNotNull { parseSingleUri(it, subscriptionId) }
            .distinctBy { "${it.protocol}:${it.server}:${it.port}:${it.uuidOrPassword}:${it.path}:${it.wgPeerPublicKey}" }
    }

    fun isSupportedUri(line: String): Boolean {
        val lower = line.lowercase()
        return lower.startsWith("vless://") ||
            lower.startsWith("vmess://") ||
            lower.startsWith("trojan://") ||
            lower.startsWith("ss://") ||
            lower.startsWith("hy2://") ||
            lower.startsWith("hysteria2://") ||
            lower.startsWith("tuic://") ||
            lower.startsWith("wg://") ||
            lower.startsWith("wireguard://") ||
            lower.startsWith("socks://") ||
            lower.startsWith("socks5://")
    }

    fun parseSingleUri(raw: String, subscriptionId: String = ""): VpnServerConfig? {
        val line = raw.trim()
        val parsed = try {
            when {
                line.startsWith("vless://", ignoreCase = true) -> parseVless(line)
                line.startsWith("vmess://", ignoreCase = true) -> parseVmess(line)
                line.startsWith("trojan://", ignoreCase = true) -> parseTrojan(line)
                line.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(line)
                line.startsWith("hy2://", ignoreCase = true) || line.startsWith("hysteria2://", ignoreCase = true) -> parseHysteria2(line)
                line.startsWith("tuic://", ignoreCase = true) -> parseTuic(line)
                line.startsWith("wg://", ignoreCase = true) || line.startsWith("wireguard://", ignoreCase = true) -> parseWireGuard(line)
                line.startsWith("socks://", ignoreCase = true) || line.startsWith("socks5://", ignoreCase = true) -> parseSocks(line)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
        return parsed?.copy(subscriptionId = subscriptionId)
    }

    private fun parseVless(raw: String): VpnServerConfig? {
        val uri = Uri.parse(raw)
        val uuid = uri.userInfo?.trim().orEmpty()
        val host = uri.host?.trim().orEmpty()
        val port = if (uri.port > 0) uri.port else 443
        if (uuid.isEmpty() || host.isEmpty()) return null

        val params = queryMap(uri)
        val type = (params["type"] ?: "tcp").lowercase()
        val security = (params["security"] ?: "none").lowercase()
        val sni = params["sni"] ?: params["peer"] ?: params["host"] ?: ""
        val alpn = params["alpn"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val fp = params["fp"]?.ifBlank { "chrome" } ?: "chrome"
        val flow = params["flow"] ?: ""
        val pbk = params["pbk"] ?: ""
        val sid = params["sid"] ?: ""
        val path = params["path"] ?: ""
        val wsHost = params["host"] ?: ""
        val serviceName = params["serviceName"] ?: params["servicename"] ?: ""
        val insecure = params["allowInsecure"] == "1" || params["allowInsecure"]?.equals("true", true) == true
        val remark = decodeUrlPart(uri.fragment).ifBlank { "$host:$port" }

        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark,
            protocol = VpnProtocol.VLESS,
            server = host,
            port = port,
            uuidOrPassword = uuid,
            rawUri = raw,
            network = type,
            path = path,
            host = wsHost,
            serviceName = serviceName,
            security = security,
            sni = sni,
            alpn = alpn,
            fingerprint = fp,
            insecure = insecure,
            flow = flow,
            realityPublicKey = pbk,
            realityShortId = sid
        )
    }

    private fun parseVmess(raw: String): VpnServerConfig? {
        val payload = raw.substringAfter("://").trim()
        val jsonText = decodeBase64Flexible(payload) ?: return null
        val obj = JSONObject(jsonText)
        val host = obj.optString("add").trim()
        val port = obj.optString("port").toIntOrNull() ?: obj.optInt("port", 443)
        val uuid = obj.optString("id").trim()
        if (host.isEmpty() || uuid.isEmpty() || port <= 0) return null

        val net = obj.optString("net", "tcp").lowercase().ifBlank { "tcp" }
        val tlsRaw = obj.optString("tls", "").lowercase()
        val security = if (tlsRaw == "tls" || tlsRaw == "1" || tlsRaw == "true") "tls" else "none"
        val sni = obj.optString("sni").ifBlank { obj.optString("host") }
        val path = obj.optString("path")
        val wsHost = obj.optString("host")
        val alpn = obj.optString("alpn").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val fp = obj.optString("fp").ifBlank { "chrome" }
        val cipher = obj.optString("scy").ifBlank { "auto" }
        val aid = obj.optString("aid").toIntOrNull() ?: obj.optInt("aid", 0)
        val remark = obj.optString("ps").ifBlank { "$host:$port" }

        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark,
            protocol = VpnProtocol.VMESS,
            server = host,
            port = port,
            uuidOrPassword = uuid,
            rawUri = raw,
            network = net,
            path = path,
            host = wsHost,
            serviceName = if (net == "grpc") path else "",
            security = security,
            sni = sni,
            alpn = alpn,
            fingerprint = fp,
            cipher = cipher,
            alterId = aid
        )
    }

    private fun parseTrojan(raw: String): VpnServerConfig? {
        val uri = Uri.parse(raw)
        val password = decodeUrlPart(uri.userInfo).trim()
        val host = uri.host?.trim().orEmpty()
        val port = if (uri.port > 0) uri.port else 443
        if (password.isEmpty() || host.isEmpty()) return null

        val params = queryMap(uri)
        val type = (params["type"] ?: "tcp").lowercase()
        val security = (params["security"] ?: "tls").lowercase().ifBlank { "tls" }
        val sni = params["sni"] ?: params["peer"] ?: params["host"] ?: host
        val alpn = params["alpn"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val fp = params["fp"]?.ifBlank { "chrome" } ?: "chrome"
        val insecure = params["allowInsecure"] == "1" || params["allowInsecure"]?.equals("true", true) == true
        val remark = decodeUrlPart(uri.fragment).ifBlank { "$host:$port" }

        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark,
            protocol = VpnProtocol.TROJAN,
            server = host,
            port = port,
            uuidOrPassword = password,
            rawUri = raw,
            network = type,
            path = params["path"] ?: "",
            host = params["host"] ?: "",
            serviceName = params["serviceName"] ?: params["servicename"] ?: "",
            security = security,
            sni = sni,
            alpn = alpn,
            fingerprint = fp,
            insecure = insecure,
            realityPublicKey = params["pbk"] ?: "",
            realityShortId = params["sid"] ?: ""
        )
    }

    private fun parseShadowsocks(raw: String): VpnServerConfig? {
        val withoutScheme = raw.substringAfter("://")
        val remarkPart = withoutScheme.substringAfter("#", "")
        val mainPart = withoutScheme.substringBefore("#").substringBefore("?")
        val remark = decodeUrlPart(remarkPart)

        var method = ""
        var password = ""
        var host = ""
        var port = 0

        if (mainPart.contains("@")) {
            val userPart = mainPart.substringBefore("@")
            val hostPort = mainPart.substringAfter("@")
            val decodedUser = if (userPart.contains(":")) decodeUrlPart(userPart) else (decodeBase64Flexible(userPart) ?: userPart)
            method = decodedUser.substringBefore(":").trim()
            password = decodedUser.substringAfter(":", "").trim()
            val (h, p) = splitHostPort(hostPort)
            host = h
            port = p
        } else {
            val decoded = decodeBase64Flexible(mainPart) ?: return null
            val userPart = decoded.substringBefore("@")
            val hostPort = decoded.substringAfter("@", "")
            method = userPart.substringBefore(":").trim()
            password = userPart.substringAfter(":", "").trim()
            val (h, p) = splitHostPort(hostPort)
            host = h
            port = p
        }

        if (method.isEmpty() || host.isEmpty() || port <= 0) return null
        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark.ifBlank { "$host:$port" },
            protocol = VpnProtocol.SHADOWSOCKS,
            server = host,
            port = port,
            uuidOrPassword = password,
            rawUri = raw,
            cipher = method
        )
    }

    private fun parseHysteria2(raw: String): VpnServerConfig? {
        val uri = Uri.parse(raw)
        val auth = decodeUrlPart(uri.userInfo).trim()
        val host = uri.host?.trim().orEmpty()
        val port = if (uri.port > 0) uri.port else 443
        if (auth.isEmpty() || host.isEmpty()) return null

        val params = queryMap(uri)
        val sni = params["sni"] ?: params["peer"] ?: host
        val insecure = params["insecure"] == "1" || params["insecure"]?.equals("true", true) == true ||
            params["allowInsecure"] == "1" || params["allowInsecure"]?.equals("true", true) == true
        val obfs = params["obfs"] ?: ""
        val obfsPass = params["obfs-password"] ?: ""
        val up = params["up"]?.filter { it.isDigit() }?.toIntOrNull() ?: 50
        val down = params["down"]?.filter { it.isDigit() }?.toIntOrNull() ?: 100
        val remark = decodeUrlPart(uri.fragment).ifBlank { "HY2 $host:$port" }

        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark,
            protocol = VpnProtocol.HYSTERIA2,
            server = host,
            port = port,
            uuidOrPassword = auth,
            rawUri = raw,
            security = "tls",
            sni = sni,
            insecure = insecure,
            obfsType = obfs,
            obfsPassword = obfsPass,
            upMbps = up.coerceIn(1, 2000),
            downMbps = down.coerceIn(1, 2000)
        )
    }

    private fun parseTuic(raw: String): VpnServerConfig? {
        val uri = Uri.parse(raw)
        val userInfo = decodeUrlPart(uri.userInfo).trim()
        val host = uri.host?.trim().orEmpty()
        val port = if (uri.port > 0) uri.port else 443
        if (userInfo.isEmpty() || host.isEmpty()) return null

        val params = queryMap(uri)
        val sni = params["sni"] ?: host
        val alpn = params["alpn"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: listOf("h3")
        val cc = params["congestion_control"]?.ifBlank { "bbr" } ?: "bbr"
        val insecure = params["allow_insecure"] == "1" || params["allowInsecure"] == "1" || params["insecure"] == "1"
        val remark = decodeUrlPart(uri.fragment).ifBlank { "TUIC $host:$port" }

        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark,
            protocol = VpnProtocol.TUIC,
            server = host,
            port = port,
            uuidOrPassword = userInfo, // uuid:password
            rawUri = raw,
            security = "tls",
            sni = sni,
            alpn = alpn,
            insecure = insecure,
            congestionControl = cc
        )
    }

    private fun parseWireGuard(raw: String): VpnServerConfig? {
        val uri = Uri.parse(raw)
        val privateKey = decodeUrlPart(uri.userInfo).trim()
        val host = uri.host?.trim().orEmpty()
        val port = if (uri.port > 0) uri.port else 51820
        val params = queryMap(uri)
        val peerPub = params["publickey"] ?: params["public_key"] ?: params["peer_public_key"] ?: ""
        if (privateKey.isEmpty() || host.isEmpty() || peerPub.isEmpty()) return null

        val localAddr = params["address"]?.ifBlank { "172.16.0.2/32" } ?: "172.16.0.2/32"
        val psk = params["presharedkey"] ?: params["pre_shared_key"] ?: ""
        val mtu = params["mtu"]?.toIntOrNull()?.coerceIn(1200, 1480) ?: 1280
        val reserved = params["reserved"]?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()
        val remark = decodeUrlPart(uri.fragment).ifBlank { "WG $host:$port" }

        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark,
            protocol = VpnProtocol.WIREGUARD,
            server = host,
            port = port,
            uuidOrPassword = privateKey,
            rawUri = raw,
            wgLocalAddress = localAddr,
            wgPeerPublicKey = peerPub,
            wgPreSharedKey = psk,
            wgMtu = mtu,
            wgReserved = reserved
        )
    }

    private fun parseSocks(raw: String): VpnServerConfig? {
        val uri = Uri.parse(raw)
        val host = uri.host?.trim().orEmpty()
        val port = if (uri.port > 0) uri.port else 10808
        if (host.isEmpty()) return null
        val remark = decodeUrlPart(uri.fragment).ifBlank { "SOCKS5 $host:$port" }
        return VpnServerConfig(
            id = UUID.randomUUID().toString(),
            name = remark,
            protocol = VpnProtocol.SOCKS,
            server = host,
            port = port,
            uuidOrPassword = uri.userInfo ?: "",
            rawUri = raw
        )
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int> {
        val clean = hostPort.trim().removeSuffix("/")
        return if (clean.startsWith("[")) {
            val h = clean.substringAfter("[").substringBefore("]")
            val p = clean.substringAfter("]:", "443").toIntOrNull() ?: 443
            h to p
        } else {
            val idx = clean.lastIndexOf(':')
            if (idx > 0) {
                clean.substring(0, idx) to (clean.substring(idx + 1).toIntOrNull() ?: 443)
            } else {
                clean to 443
            }
        }
    }

    private fun queryMap(uri: Uri): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val rawQuery = uri.encodedQuery ?: return out
        rawQuery.split("&").forEach { pair ->
            if (pair.isNotBlank()) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = decodeUrlPart(pair.substring(0, eq))
                    val v = decodeUrlPart(pair.substring(eq + 1))
                    out[k] = v
                }
            }
        }
        return out
    }

    private fun decodeUrlPart(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        return runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)
    }

    fun decodeBase64Flexible(input: String): String? {
        val clean = input.trim().replace("\n", "").replace("\r", "").replace(" ", "")
        if (clean.isEmpty()) return null
        val padded = when (clean.length % 4) {
            2 -> "$clean=="
            3 -> "$clean="
            else -> clean
        }
        return runCatching {
            val flags = if (padded.contains('-') || padded.contains('_')) Base64.URL_SAFE else Base64.DEFAULT
            String(Base64.decode(padded, flags), StandardCharsets.UTF_8)
        }.getOrNull()
    }
}
