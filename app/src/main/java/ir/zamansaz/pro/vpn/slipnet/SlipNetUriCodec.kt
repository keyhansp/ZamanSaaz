package ir.zamansaz.pro.vpn.slipnet

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object SlipNetUriCodec {
    private const val PREFIX = "slipnet://"
    private const val ENC_PREFIX = "slipnet-enc://"
    private const val ZURVAN_ENC_TAG = "z1."

    fun isSlipNetUri(text: String): Boolean {
        val t = text.trim()
        return t.startsWith(PREFIX, ignoreCase = true) || t.startsWith(ENC_PREFIX, ignoreCase = true)
    }

    fun isZurvanEncryptedUri(text: String): Boolean =
        text.trim().startsWith(ENC_PREFIX + ZURVAN_ENC_TAG, ignoreCase = true)

    /**
     * Encrypts a SlipNetProfile into `slipnet-enc://z1.<base64url(salt16 + iv12 + aes256gcm)>`
     * using PBKDF2WithHmacSHA256 + AES/GCM/NoPadding so users can share encrypted profiles safely.
     */
    fun encodeEncrypted(profile: SlipNetProfile, passphrase: String): String {
        val plainUri = encode(profile.copy(rawUri = "", isEncryptedUri = false))
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = deriveAesKey(passphrase.ifBlank { "zurvan-slipnet" }, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plainUri.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(salt.size + iv.size + ct.size)
        System.arraycopy(salt, 0, combined, 0, salt.size)
        System.arraycopy(iv, 0, combined, salt.size, iv.size)
        System.arraycopy(ct, 0, combined, salt.size + iv.size, ct.size)
        val b64 = Base64.encodeToString(combined, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        return "$ENC_PREFIX$ZURVAN_ENC_TAG$b64"
    }

    fun decodeEncrypted(uri: String, passphrase: String): SlipNetProfile? {
        val trimmed = uri.trim()
        if (!trimmed.startsWith(ENC_PREFIX + ZURVAN_ENC_TAG, ignoreCase = true)) return null
        val b64 = trimmed.substring((ENC_PREFIX + ZURVAN_ENC_TAG).length).trim()
        return runCatching {
            val combined = Base64.decode(b64, Base64.URL_SAFE or Base64.NO_PADDING)
            if (combined.size < 44) return null
            val salt = combined.copyOfRange(0, 16)
            val iv = combined.copyOfRange(16, 28)
            val ct = combined.copyOfRange(28, combined.size)
            val key = deriveAesKey(passphrase.ifBlank { "zurvan-slipnet" }, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val plain = String(cipher.doFinal(ct), Charsets.UTF_8)
            decode(plain)?.copy(isEncryptedUri = false)
        }.getOrNull()
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, 65536, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    fun encode(profile: SlipNetProfile): String {
        if (profile.isEncryptedUri && profile.rawUri.startsWith(ENC_PREFIX, ignoreCase = true)) {
            return profile.rawUri
        }
        if (profile.rawUri.startsWith(PREFIX, ignoreCase = true) && profile.rawUri.length > PREFIX.length + 8) {
            return profile.rawUri
        }
        val json = JSONObject().apply {
            put("v", 2)
            put("name", profile.name)
            put("type", profile.tunnelType.id)
            put("domain", profile.domain)
            put("resolvers", profile.resolvers)
            put("resolverPort", profile.resolverPort)
            put("resolverStrategy", profile.resolverStrategy)
            put("transport", profile.dnsTransport.id)
            put("direct", profile.directMode)
            put("port", profile.localProxyPort)
            put("utls", profile.utlsFingerprint)
            if (profile.publicKey.isNotBlank()) put("pubkey", profile.publicKey)
            put("stealth", profile.stealthMode)
            if (profile.maxQuerySize > 0) put("maxQuerySize", profile.maxQuerySize)
            put("recordType", profile.recordType.id)
            put("maxQnameLength", profile.maxQnameLength)
            if (profile.rateLimitRps > 0) put("rateLimitRps", profile.rateLimitRps)
            put("idleTimeout", profile.idleTimeoutSec)
            put("keepAlive", profile.keepAliveSec)
            put("clientIdSize", profile.clientIdSize)
            put("congestionControl", profile.congestionControl)
            put("keepAliveMs", profile.keepAliveMs)
            put("authoritative", profile.authoritativeMode)
            put("gso", profile.gsoEnabled)
            if (profile.sshHost.isNotBlank()) put("sshHost", profile.sshHost)
            put("sshPort", profile.sshPort)
            if (profile.sshUsername.isNotBlank()) put("sshUser", profile.sshUsername)
            if (profile.sshPassword.isNotBlank()) put("sshPass", profile.sshPassword)
            if (profile.sshPrivateKey.isNotBlank()) put("sshKey", profile.sshPrivateKey)
            put("sshCipher", profile.sshCipher)
            put("sshWsEnabled", profile.sshWsEnabled)
            put("sshWsPath", profile.sshWsPath)
            put("sshWsUseTls", profile.sshWsUseTls)
            if (profile.sshHttpProxyHost.isNotBlank()) {
                put("sshHttpProxyHost", profile.sshHttpProxyHost)
                put("sshHttpProxyPort", profile.sshHttpProxyPort)
            }
            if (profile.sshCustomHost.isNotBlank()) put("sshCustomHost", profile.sshCustomHost)
            if (profile.sshPayload.isNotBlank()) put("sshPayload", profile.sshPayload)
            if (profile.tunnelType == SlipNetTunnelType.NAIVEPROXY || profile.tunnelType == SlipNetTunnelType.NAIVEPROXY_SSH) {
                put("naivePort", profile.naivePort)
                put("naiveUser", profile.naiveUser)
                put("naivePass", profile.naivePass)
            }
            if (profile.tunnelType == SlipNetTunnelType.VLESS_CDN) {
                put("vlessUuid", profile.vlessUuid)
                put("vlessWsPath", profile.vlessWsPath)
                put("vlessCdnIp", profile.vlessCdnIp)
                put("vlessPort", profile.vlessPort)
                put("vlessTls", profile.vlessTls)
            }
            if (profile.tunnelType == SlipNetTunnelType.DOH) {
                put("dohUrl", profile.dohUrl)
            }
            if (profile.tunnelType == SlipNetTunnelType.TOR) {
                put("torBridgeType", profile.torBridgeType)
                if (profile.torCustomBridges.isNotBlank()) put("torCustomBridges", profile.torCustomBridges)
            }
        }
        val b64 = Base64.encodeToString(json.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return "$PREFIX$b64"
    }

    fun decode(rawInput: String): SlipNetProfile? {
        val trimmed = rawInput.trim()
        if (trimmed.startsWith(ENC_PREFIX, ignoreCase = true)) {
            val payload = trimmed.substring(ENC_PREFIX.length).trim()
            if (payload.length < 8) return null
            val tag = payload.take(6).uppercase()
            return SlipNetProfile(
                name = "SlipNet Encrypted ($tag)",
                tunnelType = SlipNetTunnelType.NOIZDNS,
                rawUri = trimmed,
                isEncryptedUri = true
            )
        }
        if (!trimmed.startsWith(PREFIX, ignoreCase = true)) return null
        val payloadB64 = trimmed.substring(PREFIX.length).trim()
        if (payloadB64.isBlank()) return null

        val decodedStr = decodeFlexibleBase64(payloadB64) ?: return null
        val clean = decodedStr.trim()

        if (clean.startsWith("{")) {
            return runCatching {
                val o = JSONObject(clean)
                val typeStr = o.optString("type", o.optString("tunnelType", "dnstt"))
                val name = o.optString("name", o.optString("remark", o.optString("domain", "SlipNet"))).ifBlank { "SlipNet" }
                val resolversField = when {
                    o.optJSONArray("resolvers") != null -> {
                        val arr = o.getJSONArray("resolvers")
                        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }.joinToString(",")
                    }
                    else -> o.optString("resolvers", o.optString("dns", "8.8.8.8,1.1.1.1"))
                }
                SlipNetProfile(
                    name = name,
                    tunnelType = SlipNetTunnelType.fromId(typeStr),
                    domain = o.optString("domain", o.optString("host", "")),
                    resolvers = resolversField.ifBlank { "8.8.8.8,1.1.1.1" },
                    resolverPort = o.optInt("resolverPort", 53).coerceIn(1, 65535),
                    resolverStrategy = o.optString("resolverStrategy", "fastest"),
                    dnsTransport = SlipNetDnsTransport.fromId(o.optString("transport", o.optString("dnsTransport", "udp"))),
                    directMode = o.optBoolean("direct", o.optBoolean("directMode", false)),
                    localProxyPort = o.optInt("port", o.optInt("localProxyPort", 10809)).coerceIn(1024, 65535),
                    utlsFingerprint = o.optString("utls", o.optString("utlsFingerprint", "Chrome_120")),
                    publicKey = o.optString("pubkey", o.optString("publicKey", o.optString("key", ""))),
                    stealthMode = o.optBoolean("stealth", o.optBoolean("stealthMode", typeStr.contains("noiz", true))),
                    maxQuerySize = o.optInt("maxQuerySize", 0),
                    recordType = SlipNetRecordType.fromId(o.optString("recordType", "TXT")),
                    maxQnameLength = o.optInt("maxQnameLength", 101),
                    rateLimitRps = o.optInt("rateLimitRps", 0),
                    idleTimeoutSec = o.optInt("idleTimeout", 120),
                    keepAliveSec = o.optInt("keepAlive", 10),
                    clientIdSize = o.optInt("clientIdSize", 2),
                    congestionControl = o.optString("congestionControl", "BBR"),
                    keepAliveMs = o.optInt("keepAliveMs", 25000),
                    authoritativeMode = o.optBoolean("authoritative", false),
                    gsoEnabled = o.optBoolean("gso", false),
                    sshHost = o.optString("sshHost", ""),
                    sshPort = o.optInt("sshPort", 22),
                    sshUsername = o.optString("sshUser", o.optString("sshUsername", "")),
                    sshPassword = o.optString("sshPass", o.optString("sshPassword", "")),
                    sshPrivateKey = o.optString("sshKey", o.optString("sshPrivateKey", "")),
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
                    vlessUuid = o.optString("vlessUuid", o.optString("uuid", "")),
                    vlessWsPath = o.optString("vlessWsPath", o.optString("wsPath", "/")),
                    vlessCdnIp = o.optString("vlessCdnIp", o.optString("cdnIp", "")),
                    vlessPort = o.optInt("vlessPort", 443),
                    vlessTls = o.optBoolean("vlessTls", true),
                    dohUrl = o.optString("dohUrl", "https://1.1.1.1/dns-query"),
                    torBridgeType = o.optString("torBridgeType", "snowflake"),
                    torCustomBridges = o.optString("torCustomBridges", ""),
                    rawUri = trimmed,
                    isEncryptedUri = false
                )
            }.getOrNull()
        }

        if (clean.contains("|")) {
            val parts = clean.split("|")
            val typeCandidate = parts.firstOrNull { p ->
                val l = p.lowercase()
                l in listOf("dnstt", "dnstt+ssh", "noizdns", "noizdns+ssh", "vaydns", "vaydns+ssh", "slipstream", "slipstream+ssh", "soar", "soar+ssh", "ssh", "naiveproxy", "naiveproxy+ssh", "vless", "doh", "tor")
            } ?: "dnstt"
            val domainCandidate = parts.firstOrNull { it.contains(".") && !it.contains(" ") && it.length > 3 && !it.matches(Regex("""^\d+\.\d+\.\d+\.\d+.*""")) }.orEmpty()
            val pubKeyCandidate = parts.firstOrNull { it.matches(Regex("""^[0-9a-fA-F]{64}$""")) }.orEmpty()
            val resolverCandidate = parts.firstOrNull { it.matches(Regex("""^\d+\.\d+\.\d+\.\d+.*""")) } ?: "8.8.8.8,1.1.1.1"
            val nameCandidate = parts.getOrNull(2)?.takeIf { it.isNotBlank() && it != domainCandidate } ?: domainCandidate.ifBlank { "SlipNet" }
            return SlipNetProfile(
                name = nameCandidate,
                tunnelType = SlipNetTunnelType.fromId(typeCandidate),
                domain = domainCandidate,
                resolvers = resolverCandidate,
                publicKey = pubKeyCandidate,
                stealthMode = typeCandidate.contains("noiz", true),
                rawUri = trimmed
            )
        }

        return SlipNetProfile(
            name = "SlipNet Imported",
            tunnelType = SlipNetTunnelType.DNSTT,
            rawUri = trimmed
        )
    }

    private fun decodeFlexibleBase64(input: String): String? {
        val clean = input.replace("\n", "").replace("\r", "").replace(" ", "")
        val flagsToTry = listOf(Base64.DEFAULT, Base64.URL_SAFE, Base64.NO_PADDING, Base64.URL_SAFE or Base64.NO_PADDING)
        for (flags in flagsToTry) {
            try {
                val bytes = Base64.decode(clean, flags)
                if (bytes.isNotEmpty()) return String(bytes, Charsets.UTF_8)
            } catch (_: Exception) {}
        }
        return null
    }
}
