package com.sitara.assistant.artex

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * ARTEX-style reconnaissance engine — runs natively on the phone.
 * Real network tools: host discovery, TCP port scan, HTTP fingerprint,
 * DNS enumeration, ICMP-style latency probe.
 *
 * Every result is a "finding" bound to the target, like ARTEX keeps
 * evidence bound to assets.
 */
object ArtexEngine {

    data class Finding(
        val target: String,
        val tool: String,        // e.g. "port-scan", "http-probe", "dns-enum"
        val severity: Severity,
        val title: String,
        val detail: String,
        val evidence: String,
        val at: Long = System.currentTimeMillis()
    )

    enum class Severity { INFO, LOW, MEDIUM, HIGH, CRITICAL }

    private const val TAG = "ArtexEngine"
    private val pool = Executors.newFixedThreadPool(4)

    // ---------- Host discovery (TCP connect on common ports + latency) ----------

    fun probeHost(host: String, onFinding: (Finding) -> Unit, onDone: () -> Unit) {
        pool.execute {
            try {
                val start = System.currentTimeMillis()
                val addr = InetAddress.getByName(host)
                val rtt = System.currentTimeMillis() - start
                onFinding(Finding(
                    target = host, tool = "discovery", severity = Severity.INFO,
                    title = "Host up — $host",
                    detail = "Resolved ${addr.hostAddress} · RTT ${rtt}ms",
                    evidence = "ping-probe → ${addr.hostAddress} (${rtt}ms)"
                ))

                // A couple of quick liveness ports
                val quick = listOf(80, 443, 22)
                val openQuick = quick.filter { tcpOpen(addr, it, 700) }
                if (openQuick.isNotEmpty()) {
                    onFinding(Finding(
                        target = host, tool = "discovery", severity = Severity.LOW,
                        title = "Live ports: ${openQuick.joinToString(", ")}",
                        detail = "Common ports responding",
                        evidence = openQuick.joinToString(" ") { "tcp/$it OPEN" }
                    ))
                }
            } catch (e: Exception) {
                onFinding(Finding(
                    target = host, tool = "discovery", severity = Severity.INFO,
                    title = "Host unreachable", detail = e.message ?: "resolve failed",
                    evidence = "error: ${e.javaClass.simpleName}"
                ))
            }
            onDone()
        }
    }

    // ---------- TCP port scan ----------

    fun portScan(host: String, ports: IntArray, timeoutMs: Int = 400,
                 onFinding: (Finding) -> Unit, onProgress: (Int, Int) -> Unit,
                 onDone: () -> Unit): Future<*> {
        return pool.executeCompat {
            val addr = try { InetAddress.getByName(host) } catch (e: Exception) {
                onFinding(Finding(host, "port-scan", Severity.INFO,
                    "Resolve failed", e.message ?: "", "error"))
                onDone(); return@executeCompat
            }
            val open = mutableListOf<Int>()
            ports.forEachIndexed { i, port ->
                if (tcpOpen(addr, port, timeoutMs)) {
                    open.add(port)
                    val svc = serviceName(port)
                    val sev = when (port) {
                        21, 23, 3389, 5900 -> Severity.MEDIUM   // telnet/ftp/rdp exposed
                        445, 139, 135 -> Severity.HIGH          // smb/rpc
                        22, 3306, 5432, 6379, 27017 -> Severity.MEDIUM // db/redis exposed
                        80, 443, 8080 -> Severity.INFO
                        else -> Severity.LOW
                    }
                    onFinding(Finding(
                        target = host, tool = "port-scan", severity = sev,
                        title = "tcp/$port OPEN — $svc",
                        detail = "$host:$port accepting connections",
                        evidence = "TCP connect $host:$port → OPEN ($svc)"
                    ))
                }
                onProgress(i + 1, ports.size)
            }
            if (open.isEmpty()) {
                onFinding(Finding(host, "port-scan", Severity.INFO,
                    "No open ports in range",
                    "Scanned ${ports.size} ports", "0 open"))
            } else {
                onFinding(Finding(host, "port-scan", Severity.INFO,
                    "Scan complete — ${open.size} open",
                    "Open: ${open.sorted().joinToString(", ")}",
                    "scan done, ${open.size}/${ports.size} open"))
            }
            onDone()
        }
    }

    // ---------- HTTP fingerprint ----------

    fun httpProbe(rawUrl: String, onFinding: (Finding) -> Unit, onDone: () -> Unit) {
        pool.execute {
            val urlStr = if (rawUrl.startsWith("http")) rawUrl else "https://$rawUrl"
            try {
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.connectTimeout = 6000
                conn.readTimeout = 6000
                conn.instanceFollowRedirects = true
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) Artex-Recon/1.0")
                val code = conn.responseCode
                val server = conn.getHeaderField("Server") ?: "unknown"
                val powered = conn.getHeaderField("X-Powered-By") ?: "-"
                val ctype = conn.getHeaderField("Content-Type") ?: "-"
                val hsts = conn.getHeaderField("Strict-Transport-Security")
                val csp = conn.getHeaderField("Content-Security-Policy")
                val xfo = conn.getHeaderField("X-Frame-Options")

                // page title (first 8KB); error bodies come from errorStream
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                val body = stream?.bufferedReader()?.use { r ->
                    val sb = StringBuilder()
                    var line = r.readLine()
                    while (line != null && sb.length < 8192) { sb.append(line); line = r.readLine() }
                    sb.toString()
                } ?: ""
                val title = Regex("<title[^>]*>(.*?)</title>", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.get(1)?.trim()?.take(80) ?: "(no title)"

                onFinding(Finding(
                    target = urlStr, tool = "http-probe", severity = Severity.INFO,
                    title = "HTTP $code · $server",
                    detail = "Title: $title · Powered-By: $powered · Content-Type: $ctype",
                    evidence = buildString {
                        append("GET $urlStr → $code\n")
                        append("Server: $server\nX-Powered-By: $powered\n")
                        append("Content-Type: $ctype")
                    }
                ))

                // Security header findings
                if (hsts == null && urlStr.startsWith("https")) {
                    onFinding(Finding(urlStr, "http-probe", Severity.MEDIUM,
                        "Missing HSTS", "No Strict-Transport-Security header",
                        "GET $urlStr → no Strict-Transport-Security"))
                }
                if (csp == null) {
                    onFinding(Finding(urlStr, "http-probe", Severity.LOW,
                        "Missing CSP", "No Content-Security-Policy header",
                        "GET $urlStr → no Content-Security-Policy"))
                }
                if (xfo == null) {
                    onFinding(Finding(urlStr, "http-probe", Severity.LOW,
                        "Missing X-Frame-Options", "Clickjacking protection absent",
                        "GET $urlStr → no X-Frame-Options"))
                }
                if (!powered.equals("-", ignoreCase = true)) {
                    onFinding(Finding(urlStr, "http-probe", Severity.LOW,
                        "Tech stack disclosed: $powered",
                        "X-Powered-By reveals backend technology",
                        "X-Powered-By: $powered"))
                }
                if (code in 400..499 && code != 404) {
                    onFinding(Finding(urlStr, "http-probe", Severity.INFO,
                        "Error response $code", "Server returned $code",
                        "GET → $code"))
                }
                conn.disconnect()
            } catch (e: Exception) {
                onFinding(Finding(urlStr, "http-probe", Severity.INFO,
                    "Probe failed", e.message ?: "connection error",
                    "error: ${e.javaClass.simpleName}"))
            }
            onDone()
        }
    }

    // ---------- DNS enumeration ----------

    fun dnsEnum(host: String, onFinding: (Finding) -> Unit, onDone: () -> Unit) {
        pool.execute {
            try {
                val addr = InetAddress.getByName(host)
                onFinding(Finding(host, "dns-enum", Severity.INFO,
                    "A record → ${addr.hostAddress}",
                    "Canonical: ${addr.canonicalHostName}",
                    "resolve $host → ${addr.hostAddress}"))

                // Reverse lookup
                try {
                    val rev = addr.canonicalHostName
                    if (rev != addr.hostAddress && rev != host) {
                        onFinding(Finding(host, "dns-enum", Severity.INFO,
                            "PTR → $rev", "Reverse DNS confirmed",
                            "ptr $addr → $rev"))
                    }
                } catch (_: Exception) {}

                // Common subdomains (brute with resolution)
                val subs = listOf("www", "mail", "ftp", "admin", "api", "dev",
                    "staging", "test", "vpn", "portal", "webmail", "cdn")
                val found = mutableListOf<String>()
                subs.forEach { s ->
                    try {
                        InetAddress.getByName("$s.$host")
                        found.add("$s.$host")
                    } catch (_: Exception) {}
                }
                if (found.isNotEmpty()) {
                    onFinding(Finding(host, "dns-enum",
                        if (found.any { it.startsWith("admin") || it.startsWith("dev") || it.startsWith("staging") }
                        ) Severity.MEDIUM else Severity.LOW,
                        "Subdomains found: ${found.size}",
                        found.joinToString(", "),
                        found.joinToString("\n") { "resolve $it → OK" }))
                } else {
                    onFinding(Finding(host, "dns-enum", Severity.INFO,
                        "No common subdomains resolved",
                        "Tried ${subs.size} names", "0 hits / ${subs.size}"))
                }
            } catch (e: Exception) {
                onFinding(Finding(host, "dns-enum", Severity.INFO,
                    "DNS lookup failed", e.message ?: "", "error"))
            }
            onDone()
        }
    }

    // ---------- UDP service probe (coarse) ----------

    fun udpProbe(host: String, port: Int, onFinding: (Finding) -> Unit, onDone: () -> Unit) {
        pool.execute {
            try {
                val addr = InetAddress.getByName(host)
                val sock = DatagramSocket()
                sock.soTimeout = 2500
                // DNS query for port 53, generic junk for others
                val payload = if (port == 53) dnsQuery(host) else byteArrayOf(0x00)
                sock.send(DatagramPacket(payload, payload.size, addr, port))
                val buf = ByteArray(512)
                val pkt = DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                onFinding(Finding(host, "udp-probe", Severity.MEDIUM,
                    "udp/$port OPEN (UDP)",
                    "Got ${pkt.length} bytes reply from ${pkt.address.hostAddress}",
                    "UDP $host:$port → ${pkt.length} bytes response"))
                sock.close()
            } catch (e: Exception) {
                onFinding(Finding(host, "udp-probe", Severity.INFO,
                    "udp/$port no reply", "Filtered or closed",
                    "UDP $host:$port → timeout"))
            }
            onDone()
        }
    }

    // ---------- helpers ----------

    private fun tcpOpen(addr: InetAddress, port: Int, timeoutMs: Int): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(addr, port), timeoutMs)
            true
        }
    } catch (_: Exception) { false }

    fun serviceName(port: Int) = when (port) {
        21 -> "FTP"; 22 -> "SSH"; 23 -> "Telnet"; 25 -> "SMTP"; 53 -> "DNS"
        80 -> "HTTP"; 110 -> "POP3"; 143 -> "IMAP"; 443 -> "HTTPS"; 445 -> "SMB"
        3306 -> "MySQL"; 3389 -> "RDP"; 5432 -> "PostgreSQL"; 5900 -> "VNC"
        6379 -> "Redis"; 8080 -> "HTTP-Alt"; 8443 -> "HTTPS-Alt"; 27017 -> "MongoDB"
        else -> "unknown"
    }

    fun defaultPorts(): IntArray = intArrayOf(
        21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 993, 995,
        1433, 1521, 3306, 3389, 5432, 5900, 6379, 8000, 8080, 8443, 8888, 27017
    )

    fun quickPorts(): IntArray = intArrayOf(21, 22, 23, 25, 53, 80, 110, 443, 445, 3306, 3389, 8080)

    private fun dnsQuery(host: String): ByteArray {
        // Minimal DNS A-query for host
        val parts = host.split(".")
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
        parts.forEach { p ->
            out.write(p.length)
            out.write(p.toByteArray(Charsets.US_ASCII))
        }
        out.write(0)
        out.write(byteArrayOf(0x00, 0x01, 0x00, 0x01))
        return out.toByteArray()
    }

    private fun java.util.concurrent.ExecutorService.executeCompat(block: () -> Unit): Future<*> =
        submit(block)
}
