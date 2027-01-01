package ir.zamansaz.pro.vpn.slipnet

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import kotlin.random.Random

object SlipNetDnsScanner {

    val DEFAULT_RESOLVERS: List<Pair<String, String>> = listOf(
        "1.1.1.1" to "Cloudflare 1",
        "1.0.0.1" to "Cloudflare 2",
        "8.8.8.8" to "Google 1",
        "8.8.4.4" to "Google 2",
        "9.9.9.9" to "Quad9 1",
        "149.112.112.112" to "Quad9 2",
        "208.67.222.222" to "OpenDNS 1",
        "208.67.220.220" to "OpenDNS 2",
        "94.140.14.14" to "AdGuard 1",
        "94.140.15.15" to "AdGuard 2",
        "185.228.168.9" to "CleanBrowsing 1",
        "185.228.169.9" to "CleanBrowsing 2",
        "76.76.2.0" to "ControlD 1",
        "76.76.10.0" to "ControlD 2",
        "4.2.2.4" to "Level3 1",
        "4.2.2.2" to "Level3 2",
        "4.2.2.1" to "Level3 3",
        "4.2.2.3" to "Level3 4",
        "77.88.8.8" to "Yandex 1",
        "77.88.8.1" to "Yandex 2",
        "8.26.56.26" to "Comodo 1",
        "8.20.247.20" to "Comodo 2",
        "195.46.39.39" to "SafeDNS 1",
        "195.46.39.40" to "SafeDNS 2",
        "64.6.64.6" to "Verisign 1",
        "64.6.65.6" to "Verisign 2",
        "156.154.70.1" to "Neustar 1",
        "156.154.71.1" to "Neustar 2",
        "84.200.69.80" to "DNS.Watch 1",
        "84.200.70.40" to "DNS.Watch 2",
        "74.82.42.42" to "Hurricane Electric",
        "199.85.126.10" to "Norton 1",
        "178.22.122.100" to "Shecan 1 (IR)",
        "185.51.200.2" to "Shecan 2 (IR)",
        "78.157.42.100" to "Electro 1 (IR)",
        "78.157.42.101" to "Electro 2 (IR)",
        "10.202.10.202" to "403 Online 1 (IR)",
        "10.202.10.102" to "403 Online 2 (IR)",
        "10.202.10.10" to "Radar Game 1 (IR)",
        "10.202.10.11" to "Radar Game 2 (IR)",
        "185.55.226.26" to "Begzar 1 (IR)",
        "185.55.225.25" to "Begzar 2 (IR)",
        "185.231.182.126" to "HostIran (IR)",
        "172.29.0.100" to "Pishgaman (IR)",
        "217.218.155.155" to "TCI 1 (IR)",
        "217.218.127.127" to "TCI 2 (IR)",
        "217.218.155.105" to "TCI 3 (IR)",
        "85.15.1.14" to "Shatel 1 (IR)",
        "85.15.1.15" to "Shatel 2 (IR)",
        "91.99.101.12" to "ParsOnline 1 (IR)",
        "91.99.101.13" to "ParsOnline 2 (IR)",
        "194.225.62.80" to "IPM (IR)",
        "2.189.44.44" to "AsiaTech 1 (IR)",
        "2.188.21.131" to "AsiaTech 2 (IR)",
        "5.200.200.200" to "MobinNet (IR)",
        "192.95.54.3" to "OpenNIC 1",
        "185.121.177.177" to "OpenNIC 2",
        "91.239.100.100" to "UncensoredDNS",
        "194.242.2.2" to "Mullvad DNS",
        "45.90.28.0" to "NextDNS"
    )

    data class ResolverTarget(val ip: String, val port: Int, val label: String)

    fun expandIpList(rawText: String, defaultPort: Int = 53, maxCount: Int = 5000): List<ResolverTarget> {
        val out = ArrayList<ResolverTarget>()
        val seen = HashSet<String>()
        val tokens = rawText.split("\n", ",", ";", " ", "\t").map { it.trim() }.filter { it.isNotBlank() }
        for (tok in tokens) {
            if (out.size >= maxCount) break
            if (tok.contains("/24")) {
                val base = tok.substringBefore("/").split(".")
                if (base.size == 4) {
                    val prefix = "${base[0]}.${base[1]}.${base[2]}"
                    for (host in 1..254) {
                        if (out.size >= maxCount) break
                        val ip = "$prefix.$host"
                        val key = "$ip:$defaultPort"
                        if (seen.add(key)) out.add(ResolverTarget(ip, defaultPort, "CIDR"))
                    }
                }
            } else {
                val ip = tok.substringBefore(":")
                val port = tok.substringAfter(":", "").toIntOrNull()?.coerceIn(1, 65535) ?: defaultPort
                if (ip.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))) {
                    val key = "$ip:$port"
                    if (seen.add(key)) out.add(ResolverTarget(ip, port, "سفارشی"))
                }
            }
        }
        return out
    }

    fun probeResolver(
        ip: String,
        port: Int = 53,
        label: String,
        testDomain: String,
        tryTcpFallback: Boolean,
        timeoutMs: Int = 1800
    ): DnsScanResult {
        val domain = testDomain.trim().ifBlank { "example.com" }
        val udpRes = runSixPointProbe(ip, port, label, domain, useTcp = false, timeoutMs = timeoutMs)
        if (udpRes.score >= 3 || !tryTcpFallback) {
            return udpRes
        }
        val tcpRes = runSixPointProbe(ip, port, label, domain, useTcp = true, timeoutMs = timeoutMs + 500)
        return if (tcpRes.score > udpRes.score) {
            tcpRes.copy(udpOk = udpRes.udpOk)
        } else {
            udpRes.copy(tcpOk = tcpRes.tcpOk)
        }
    }

    /**
     * Real End-to-End Tunnel Test: launches libslipnet.so on an ephemeral local SOCKS5 port
     * through [resolverIp]:[resolverPort] and performs a real HTTP 204 request through the tunnel.
     */
    fun runE2eTunnelTest(
        context: Context,
        profile: SlipNetProfile,
        resolverIp: String,
        resolverPort: Int = 53,
        timeoutMs: Int = 12_000
    ): Pair<Boolean, Int> {
        val nativeDir = context.applicationInfo.nativeLibraryDir ?: return false to -1
        val slipBin = File(nativeDir, "libslipnet.so")
        if (!slipBin.exists()) return false to -1

        val testPort = Random.nextInt(24000, 39000)
        val uri = SlipNetUriCodec.encode(profile)
        val dnsArg = if (resolverPort == 53) resolverIp else "$resolverIp:$resolverPort"
        val cmd = listOf(slipBin.absolutePath, "--port", testPort.toString(), "--dns", dnsArg, uri)

        val t0 = System.currentTimeMillis()
        var proc: Process? = null
        return try {
            proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            // Wait up to 4s for SOCKS5 listener to bind
            val bindDeadline = System.currentTimeMillis() + 4000L
            var bound = false
            while (System.currentTimeMillis() < bindDeadline) {
                if (runCatching {
                        Socket().use { s -> s.connect(InetSocketAddress("127.0.0.1", testPort), 150); true }
                    }.getOrDefault(false)
                ) {
                    bound = true
                    break
                }
                Thread.sleep(150L)
            }
            if (!bound) return false to -1

            // Real HTTP 204 through live SOCKS5 DNS tunnel
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", testPort))
            val remaining = (timeoutMs - (System.currentTimeMillis() - t0)).toInt().coerceIn(2500, 12_000)
            val conn = (URI("http://connectivitycheck.gstatic.com/generate_204").toURL().openConnection(proxy) as HttpURLConnection).apply {
                connectTimeout = remaining
                readTimeout = remaining
                instanceFollowRedirects = false
            }
            try {
                val code = conn.responseCode
                val ok = code in 200..399
                val elapsed = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
                ok to if (ok) elapsed else -1
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            false to -1
        } finally {
            runCatching { proc?.destroyForcibly() }
        }
    }

    /**
     * Prism (Server-Verified Scan): executes `libslipnet.so scan --config <uri> --ips <file> --verify`
     * against a SlipGate server to cryptographically verify resolvers are not hijacked.
     */
    fun runPrismScan(
        context: Context,
        profile: SlipNetProfile,
        targets: List<ResolverTarget>,
        rounds: Int = 5,
        threshold: Int = 2
    ): Map<String, Pair<Boolean, String>> {
        val nativeDir = context.applicationInfo.nativeLibraryDir ?: return emptyMap()
        val slipBin = File(nativeDir, "libslipnet.so")
        if (!slipBin.exists() || targets.isEmpty()) return emptyMap()

        val ipsFile = File(context.cacheDir, "slipnet_prism_ips.txt")
        ipsFile.writeText(targets.joinToString("\n") { if (it.port == 53) it.ip else "${it.ip}:${it.port}" })

        val uri = SlipNetUriCodec.encode(profile)
        val cmd = listOf(
            slipBin.absolutePath, "scan",
            "--config", uri,
            "--ips", ipsFile.absolutePath,
            "--verify",
            "--rounds", rounds.toString(),
            "--threshold", threshold.toString()
        )
        val out = HashMap<String, Pair<Boolean, String>>()
        var proc: Process? = null
        try {
            proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val ipRegex = Regex("""(\d{1,3}(?:\.\d{1,3}){3})""")
            val probeRegex = Regex("""(\d+/\d+)""")
            proc.inputStream.bufferedReader().forEachLine { line ->
                val ip = ipRegex.find(line)?.groupValues?.get(1) ?: return@forEachLine
                val probes = probeRegex.find(line)?.groupValues?.get(1) ?: "$threshold/$rounds"
                val verified = line.contains("verified", true) || line.contains("pass", true) || line.contains("✓")
                if (verified) {
                    out[ip] = true to probes
                }
            }
            proc.waitFor()
        } catch (_: Exception) {
        } finally {
            runCatching { proc?.destroyForcibly() }
            runCatching { ipsFile.delete() }
        }
        return out
    }

    private fun runSixPointProbe(
        ip: String,
        port: Int,
        label: String,
        domain: String,
        useTcp: Boolean,
        timeoutMs: Int
    ): DnsScanResult {
        val t0 = System.currentTimeMillis()
        val aResp = sendDnsQuery(ip, port, "example.com", qType = 1, withEdns = false, useTcp = useTcp, timeoutMs = timeoutMs)
            ?: return DnsScanResult(ip = ip, port = port, label = label)
        val latency = (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1)
        val nsOk = aResp.rcode == 0 && aResp.answerCount > 0
        val dpiClean = !aResp.containsIranSinkhole

        val txtResp = sendDnsQuery(ip, port, domain, qType = 16, withEdns = true, useTcp = useTcp, timeoutMs = timeoutMs)
        val txtOk = txtResp != null && (txtResp.rcode == 0 || txtResp.rcode == 3)
        val ednsOk = txtResp != null && txtResp.hasOptRecord

        val rndLabel = "z${Random.nextInt(100000, 999999)}.$domain"
        val rndResp = sendDnsQuery(ip, port, rndLabel, qType = 16, withEdns = true, useTcp = useTcp, timeoutMs = timeoutMs)
        val rndOk = rndResp != null && (rndResp.rcode == 0 || rndResp.rcode == 3)

        val nxdDomain = "nonexistent-${Random.nextInt(100000, 999999)}.invalid"
        val nxdResp = sendDnsQuery(ip, port, nxdDomain, qType = 1, withEdns = false, useTcp = useTcp, timeoutMs = timeoutMs)
        val nxdOk = nxdResp != null && nxdResp.rcode == 3

        var score = 0
        if (nsOk) score++
        if (txtOk) score++
        if (rndOk) score++
        if (ednsOk) score++
        if (nxdOk) score++
        if (dpiClean) score++

        return DnsScanResult(
            ip = ip,
            port = port,
            label = label,
            udpOk = !useTcp && score > 0,
            tcpOk = useTcp && score > 0,
            latencyMs = latency,
            score = score,
            nsOk = nsOk,
            txtOk = txtOk,
            rndOk = rndOk,
            ednsOk = ednsOk,
            nxdOk = nxdOk,
            dpiClean = dpiClean
        )
    }

    private data class ParsedDnsReply(
        val rcode: Int,
        val answerCount: Int,
        val hasOptRecord: Boolean,
        val containsIranSinkhole: Boolean
    )

    private fun sendDnsQuery(
        serverIp: String,
        serverPort: Int,
        domain: String,
        qType: Int,
        withEdns: Boolean,
        useTcp: Boolean,
        timeoutMs: Int
    ): ParsedDnsReply? {
        val txId = Random.nextInt(1, 65535)
        val packet = buildDnsPacket(txId, domain, qType, withEdns)
        return try {
            val replyBytes = if (useTcp) {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(serverIp, serverPort), timeoutMs)
                    sock.soTimeout = timeoutMs
                    val out = DataOutputStream(sock.getOutputStream())
                    out.writeShort(packet.size)
                    out.write(packet)
                    out.flush()
                    val inp = DataInputStream(sock.getInputStream())
                    val len = inp.readUnsignedShort()
                    if (len < 12 || len > 4096) return null
                    val buf = ByteArray(len)
                    inp.readFully(buf)
                    buf
                }
            } else {
                DatagramSocket().use { sock ->
                    sock.soTimeout = timeoutMs
                    val addr = InetAddress.getByName(serverIp)
                    sock.send(DatagramPacket(packet, packet.size, addr, serverPort))
                    val buf = ByteArray(1500)
                    val resp = DatagramPacket(buf, buf.size)
                    sock.receive(resp)
                    if (resp.length < 12) return null
                    buf.copyOf(resp.length)
                }
            }
            parseDnsReply(replyBytes, txId)
        } catch (_: Exception) {
            null
        }
    }

    private fun buildDnsPacket(txId: Int, domain: String, qType: Int, withEdns: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((txId shr 8) and 0xFF)
        out.write(txId and 0xFF)
        out.write(0x01)
        out.write(0x00)
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(if (withEdns) 0x01 else 0x00)

        for (lbl in domain.trim('.').split(".")) {
            val bytes = lbl.toByteArray(Charsets.US_ASCII)
            if (bytes.isEmpty() || bytes.size > 63) continue
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0x00)
        out.write((qType shr 8) and 0xFF); out.write(qType and 0xFF)
        out.write(0x00); out.write(0x01)

        if (withEdns) {
            out.write(0x00)
            out.write(0x00); out.write(0x29)
            out.write(0x04); out.write(0xD0)
            out.write(0x00); out.write(0x00); out.write(0x00); out.write(0x00)
            out.write(0x00); out.write(0x00)
        }
        return out.toByteArray()
    }

    private fun parseDnsReply(buf: ByteArray, expectedTxId: Int): ParsedDnsReply? {
        if (buf.size < 12) return null
        val id = ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
        if (id != expectedTxId) return null
        val rcode = buf[3].toInt() and 0x0F
        val anCount = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
        val arCount = ((buf[10].toInt() and 0xFF) shl 8) or (buf[11].toInt() and 0xFF)
        var sinkhole = false
        for (i in 12 until (buf.size - 3)) {
            if (buf[i] == 10.toByte() && buf[i + 1] == 10.toByte() && buf[i + 2] == 34.toByte()) {
                sinkhole = true
                break
            }
        }
        return ParsedDnsReply(
            rcode = rcode,
            answerCount = anCount,
            hasOptRecord = arCount > 0,
            containsIranSinkhole = sinkhole
        )
    }
}
