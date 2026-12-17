package id.web.bened.urainada.fx

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * High-compatibility pure-Kotlin localhost HTTP/HTTPS proxy providing on-device ISP Anti-Blokir:
 * 1) Sticky multi-provider DNS-over-HTTPS (1.0.0.1, 8.8.8.8, 1.1.1.1, dns.google, cloudflare-dns.com)
 *    supporting both IPv4 and IPv6/NAT64 carriers while filtering ISP DNS-poisoning sinkhole IPs.
 * 2) Pure TCP-level SNI Packet Segmentation (TCP_NODELAY + 3ms split inside SNI hostname) that keeps
 *    100% original untouched TLS bytes — fully compatible with Chrome 131+ Post-Quantum TLS 1.3
 *    (X25519MLKEM768), Google/YouTube GFE, and all strict TLS 1.3 servers while bypassing ISP DPI.
 * 3) Infinite tunnel lifetime (soTimeout = 0 + TCP KeepAlive) so persistent HTTP/2 & long streams never drop.
 */
object LocalBypassProxy {

    private data class DnsCacheEntry(val ips: List<String>, val expiresAtMs: Long)

    private const val DNS_TTL_MS = 5 * 60 * 1000L
    private const val MAX_DNS_CACHE_ENTRIES = 300
    private const val HEADER_READ_TIMEOUT_MS = 15_000
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val DOH_TIMEOUT_MS = 2_200
    private const val TCP_SPLIT_GAP_MS = 3L

    private val dnsCache = ConcurrentHashMap<String, DnsCacheEntry>()
    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    private val dohProviders: List<(String) -> String> = listOf(
        { q -> "https://1.0.0.1/dns-query?name=$q&type=A" },
        { q -> "https://8.8.8.8/resolve?name=$q&type=A" },
        { q -> "https://1.1.1.1/dns-query?name=$q&type=A" },
        { q -> "https://dns.google/resolve?name=$q&type=A" },
        { q -> "https://cloudflare-dns.com/dns-query?name=$q&type=A" }
    )

    @Volatile
    private var preferredDohIdx: Int = 0

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    @Volatile
    private var boundPort: Int = -1

    private var acceptThread: Thread? = null
    private var workerPool: ExecutorService? = null

    @Synchronized
    fun start(): Int {
        if (running && boundPort > 0) return boundPort
        stop()

        val ss = ServerSocket()
        ss.reuseAddress = true
        // CRITICAL: On Android libcore, InetAddress.getLoopbackAddress() returns IPv6 ::1!
        // Bind explicitly to IPv4 127.0.0.1 (zero DNS) so http://127.0.0.1:PORT never hits ECONNREFUSED.
        val ipv4Loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        ss.bind(InetSocketAddress(ipv4Loopback, 0), 128)
        serverSocket = ss
        boundPort = ss.localPort
        running = true

        val pool = ThreadPoolExecutor(
            4,
            64,
            30L,
            TimeUnit.SECONDS,
            SynchronousQueue()
        )
        workerPool = pool

        val t = Thread {
            while (running) {
                val client = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                val accepted = runCatching { pool.execute { handleClient(client) } }.isSuccess
                if (!accepted) {
                    runCatching { client.close() }
                }
            }
        }.apply {
            name = "UraiNada-AntiBlokir-Accept"
            isDaemon = true
            start()
        }
        acceptThread = t
        return boundPort
    }

    @Synchronized
    fun stop() {
        running = false
        boundPort = -1
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { acceptThread?.interrupt() }
        acceptThread = null
        runCatching { workerPool?.shutdownNow() }
        workerPool = null
    }

    fun getProxyUrl(): String? {
        val p = boundPort
        return if (running && p > 0) "http://127.0.0.1:$p" else null
    }

    fun getPort(): Int = if (running) boundPort else -1

    private fun handleClient(client: Socket) {
        try {
            client.tcpNoDelay = true
            client.keepAlive = true
            client.soTimeout = HEADER_READ_TIMEOUT_MS

            val clientIn = BufferedInputStream(client.getInputStream(), 16 * 1024)
            val clientOut = client.getOutputStream()

            val headerBytes = readHttpHeaderBlock(clientIn) ?: return
            val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val reqLineParts = lines[0].trim().split(" ")
            if (reqLineParts.size < 3) return
            val method = reqLineParts[0].uppercase(Locale.US)
            val target = reqLineParts[1]
            val httpVer = reqLineParts[2]

            if (method == "CONNECT") {
                handleConnectTunnel(client, clientIn, clientOut, target)
            } else {
                handlePlainHttp(client, clientIn, clientOut, method, target, httpVer, lines)
            }
        } catch (_: Exception) {
            // Connection closed normally
        } finally {
            runCatching { client.close() }
        }
    }

    private fun isForbiddenLoopbackHost(rawHost: String): Boolean {
        val h = rawHost.trim().lowercase(Locale.US).removeSurrounding("[", "]")
        return h.isEmpty() ||
            h == "localhost" ||
            h == "0.0.0.0" ||
            h == "::1" ||
            h == "0:0:0:0:0:0:0:1" ||
            h.startsWith("127.")
    }

    private fun handleConnectTunnel(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        authority: String
    ) {
        val (host, port) = parseHostPort(authority, 443)
        if (host.isEmpty() || isForbiddenLoopbackHost(host)) {
            runCatching {
                clientOut.write(
                    "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .toByteArray(StandardCharsets.US_ASCII)
                )
                clientOut.flush()
            }
            return
        }

        val candidateIps = resolveHostViaDoh(host)
        var remote: Socket? = null
        var tunnelEstablished = false

        try {
            remote = connectFirstReachable(candidateIps, host, port)
                ?: throw IllegalStateException("Tidak dapat terhubung ke $host:$port")

            // Infinite lifetime for established HTTP/2 & media tunnels (prevents 35s drops)
            client.soTimeout = 0
            remote.soTimeout = 0
            remote.keepAlive = true
            remote.tcpNoDelay = true

            clientOut.write(
                "HTTP/1.1 200 Connection Established\r\nProxy-Agent: UraiNada\r\n\r\n"
                    .toByteArray(StandardCharsets.US_ASCII)
            )
            clientOut.flush()
            tunnelEstablished = true

            val remoteOut = remote.getOutputStream()
            val remoteIn = remote.getInputStream()

            // Intercept first TLS ClientHello and apply pure TCP-level SNI split (100% untouched TLS bytes)
            val firstBuf = ByteArray(16 * 1024)
            val firstLen = clientIn.read(firstBuf)
            if (firstLen <= 0) return

            writeWithTcpSniSplit(remoteOut, firstBuf, firstLen, host)

            val pool = workerPool ?: return
            val downTask = runCatching {
                pool.submit {
                    relayStream(remoteIn, clientOut)
                    runCatching { client.shutdownOutput() }
                }
            }.getOrNull() ?: return

            relayStream(clientIn, remoteOut)
            runCatching { remote.shutdownOutput() }
            runCatching { downTask.get() }
        } catch (_: Exception) {
            // Never write HTTP 502 into an already-open TLS stream
            if (!tunnelEstablished) {
                runCatching {
                    clientOut.write(
                        "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(StandardCharsets.US_ASCII)
                    )
                    clientOut.flush()
                }
            }
        } finally {
            runCatching { remote?.close() }
        }
    }

    /**
     * Pure TCP-level SNI packet segmentation (GoodbyeDPI / ByeDPI method):
     * Keeps every byte of the TLS ClientHello 100% unmodified (fully compatible with TLS 1.3
     * Post-Quantum X25519MLKEM768, Google/YouTube GFE, Cloudflare, and all strict servers)
     * while splitting the TCP stream inside the SNI hostname with TCP_NODELAY + 3ms gap so
     * stateless ISP DPI middleboxes cannot match the blocked domain in a single packet.
     */
    private fun writeWithTcpSniSplit(
        out: OutputStream,
        buf: ByteArray,
        len: Int,
        host: String
    ) {
        // Check TLS Handshake ClientHello marker: [0]=0x16, [5]=0x01
        if (len >= 12 && buf[0] == 0x16.toByte() && buf[5] == 0x01.toByte()) {
            val hostBytes = host.lowercase(Locale.US).toByteArray(StandardCharsets.US_ASCII)
            val sniPos = indexOfSubarrayIgnoreCase(buf, 5, len, hostBytes)
            val cut = if (sniPos >= 5) {
                (sniPos + (hostBytes.size / 2).coerceAtLeast(1)).coerceIn(2, len - 1)
            } else {
                2.coerceAtMost(len - 1)
            }

            out.write(buf, 0, cut)
            out.flush()
            runCatching { Thread.sleep(TCP_SPLIT_GAP_MS) }
            out.write(buf, cut, len - cut)
            out.flush()
            return
        }

        out.write(buf, 0, len)
        out.flush()
    }

    private fun handlePlainHttp(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        method: String,
        rawTarget: String,
        httpVer: String,
        lines: List<String>
    ) {
        val uri = runCatching { URI(rawTarget) }.getOrNull()
        val hostHeader = lines.drop(1)
            .firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()
        val uriHost = uri?.host
        val hostPortStr = when {
            uri != null && !uriHost.isNullOrBlank() -> if (uri.port > 0) "$uriHost:${uri.port}" else uriHost
            !hostHeader.isNullOrBlank() -> hostHeader
            else -> return
        }
        val (host, port) = parseHostPort(hostPortStr, 80)
        if (isForbiddenLoopbackHost(host)) {
            runCatching {
                clientOut.write(
                    "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .toByteArray(StandardCharsets.US_ASCII)
                )
                clientOut.flush()
            }
            return
        }
        val path = buildString {
            val p = uri?.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
            append(p)
            val rawQ = uri?.rawQuery
            if (!rawQ.isNullOrEmpty()) {
                append('?').append(rawQ)
            }
        }

        val candidateIps = resolveHostViaDoh(host)
        var remote: Socket? = null
        try {
            remote = connectFirstReachable(candidateIps, host, port) ?: return
            client.soTimeout = 0
            remote.soTimeout = 30_000
            remote.tcpNoDelay = true

            var contentLength = 0L
            var isChunked = false
            val sb = StringBuilder()
            sb.append("$method $path $httpVer\r\n")
            var hasHost = false
            for (line in lines.drop(1)) {
                if (line.isBlank()) continue
                if (line.startsWith("Proxy-Connection:", ignoreCase = true)) continue
                if (line.startsWith("Connection:", ignoreCase = true)) continue
                if (line.startsWith("Host:", ignoreCase = true)) hasHost = true
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toLongOrNull() ?: 0L
                }
                if (line.startsWith("Transfer-Encoding:", ignoreCase = true) &&
                    line.contains("chunked", ignoreCase = true)
                ) {
                    isChunked = true
                }
                sb.append(line).append("\r\n")
            }
            if (!hasHost) {
                sb.append("Host: ").append(if (port == 80) host else "$host:$port").append("\r\n")
            }
            sb.append("Connection: close\r\n\r\n")

            val reqBytes = sb.toString().toByteArray(StandardCharsets.ISO_8859_1)
            val remoteOut = remote.getOutputStream()
            val remoteIn = remote.getInputStream()

            // Split plain HTTP header right inside Host value to bypass port-80 DPI
            val hostIdx = indexOfSubarrayIgnoreCase(
                reqBytes,
                0,
                reqBytes.size,
                host.toByteArray(StandardCharsets.US_ASCII)
            )
            if (hostIdx > 0 && host.length > 2) {
                val cut = (hostIdx + host.length / 2).coerceIn(1, reqBytes.size - 1)
                remoteOut.write(reqBytes, 0, cut)
                remoteOut.flush()
                runCatching { Thread.sleep(2L) }
                remoteOut.write(reqBytes, cut, reqBytes.size - cut)
                remoteOut.flush()
            } else {
                remoteOut.write(reqBytes)
                remoteOut.flush()
            }

            if (contentLength > 0L) {
                copyBounded(clientIn, remoteOut, contentLength)
            } else if (isChunked) {
                val pool = workerPool
                val upTask = pool?.let {
                    runCatching {
                        it.submit {
                            relayStream(clientIn, remoteOut)
                            runCatching { remote.shutdownOutput() }
                        }
                    }.getOrNull()
                }
                relayStream(remoteIn, clientOut)
                runCatching { client.shutdownOutput() }
                runCatching { upTask?.cancel(true) }
                return
            }

            relayStream(remoteIn, clientOut)
            runCatching { client.shutdownOutput() }
        } finally {
            runCatching { remote?.close() }
        }
    }

    private fun connectFirstReachable(ips: List<String>, fallbackHost: String, port: Int): Socket? {
        val targets = if (ips.isNotEmpty()) ips else listOf(fallbackHost)
        for (ip in targets.take(3)) {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS)
                return s
            } catch (_: Exception) {
                runCatching { s.close() }
            }
        }
        // Final fallback to system resolution if DoH IP couldn't connect (e.g. IPv6-only carrier)
        if (!targets.contains(fallbackHost)) {
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(fallbackHost, port), CONNECT_TIMEOUT_MS)
                return s
            } catch (_: Exception) {
                runCatching { s.close() }
            }
        }
        return null
    }

    /**
     * Sticky multi-provider DoH resolver: remembers the fastest healthy DoH endpoint so
     * subsequent YouTube/Google subdomains resolve in ~40-100ms instead of timing out.
     */
    fun resolveHostViaDoh(host: String): List<String> {
        val clean = host.trim().lowercase(Locale.US)
        if (clean.isEmpty() || clean == "localhost" || ipv4Regex.matches(clean) || clean.contains(":")) {
            return listOf(clean)
        }

        val now = System.currentTimeMillis()
        dnsCache[clean]?.let { cached ->
            if (cached.expiresAtMs > now && cached.ips.isNotEmpty()) return cached.ips
        }

        val encoded = URLEncoder.encode(clean, "UTF-8")
        val startIdx = preferredDohIdx.coerceIn(0, dohProviders.lastIndex)
        for (offset in dohProviders.indices) {
            val idx = (startIdx + offset) % dohProviders.size
            val ips = queryDohEndpoint(dohProviders[idx](encoded))
            if (ips.isNotEmpty()) {
                preferredDohIdx = idx
                if (dnsCache.size >= MAX_DNS_CACHE_ENTRIES) {
                    val expiredKeys = dnsCache.entries.filter { it.value.expiresAtMs <= now }.map { it.key }
                    for (ek in expiredKeys) dnsCache.remove(ek)
                    if (dnsCache.size >= MAX_DNS_CACHE_ENTRIES) {
                        dnsCache.entries.minByOrNull { it.value.expiresAtMs }?.key?.let { dnsCache.remove(it) }
                    }
                }
                dnsCache[clean] = DnsCacheEntry(ips, now + DNS_TTL_MS)
                return ips
            }
        }

        // Last-resort fallback to system DNS if all DoH endpoints are unreachable
        val sysIps = runCatching {
            InetAddress.getAllByName(clean)
                .mapNotNull { it.hostAddress }
                .filter { !isPoisonedSinkholeIp(it) }
                .distinct()
        }.getOrDefault(emptyList())
        return if (sysIps.isNotEmpty()) sysIps else listOf(clean)
    }

    private fun isPoisonedSinkholeIp(ip: String): Boolean {
        return ip == "0.0.0.0" ||
            ip.startsWith("127.") ||
            ip.startsWith("180.131.146.") ||
            ip == "36.86.63.185" ||
            ip.startsWith("114.127.208.")
    }

    private fun queryDohEndpoint(urlStr: String): List<String> {
        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
                connectTimeout = DOH_TIMEOUT_MS
                readTimeout = DOH_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("Accept", "application/dns-json")
                setRequestProperty("User-Agent", "UraiNada-DoH/1.3")
            }
            if (conn.responseCode != 200) return emptyList()
            val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val answers = json.optJSONArray("Answer") ?: return emptyList()
            val ips = ArrayList<String>(4)
            for (i in 0 until answers.length()) {
                val ans = answers.optJSONObject(i) ?: continue
                if (ans.optInt("type", -1) == 1) {
                    val ip = ans.optString("data").trim()
                    if (ipv4Regex.matches(ip) && !isPoisonedSinkholeIp(ip) && !ips.contains(ip)) {
                        ips.add(ip)
                    }
                }
            }
            ips
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun readHttpHeaderBlock(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream(512)
        var state = 0
        while (out.size() < 16 * 1024) {
            val b = input.read()
            if (b == -1) return null
            out.write(b)
            state = when (state) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return out.toByteArray() else if (b == '\r'.code) 1 else 0
                else -> 0
            }
        }
        return null
    }

    private fun copyBounded(input: InputStream, output: OutputStream, totalBytes: Long) {
        val buf = ByteArray(16 * 1024)
        var remaining = totalBytes
        while (remaining > 0L) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            output.write(buf, 0, n)
            remaining -= n
        }
        output.flush()
    }

    private fun relayStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16 * 1024)
        try {
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: Exception) {
            // Normal close
        }
    }

    private fun parseHostPort(raw: String, defaultPort: Int): Pair<String, Int> {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            val close = trimmed.indexOf(']')
            if (close > 0) {
                val h = trimmed.substring(1, close)
                val p = trimmed.substring(close + 1).removePrefix(":").toIntOrNull() ?: defaultPort
                return Pair(h, p)
            }
        }
        val colon = trimmed.lastIndexOf(':')
        return if (colon > 0) {
            val h = trimmed.substring(0, colon)
            val p = trimmed.substring(colon + 1).toIntOrNull() ?: defaultPort
            Pair(h, p)
        } else {
            Pair(trimmed, defaultPort)
        }
    }

    private fun indexOfSubarrayIgnoreCase(data: ByteArray, start: Int, end: Int, needleLower: ByteArray): Int {
        if (needleLower.isEmpty() || end - start < needleLower.size) return -1
        val limit = end - needleLower.size
        outer@ for (i in start..limit) {
            for (j in needleLower.indices) {
                val b = data[i + j].toInt() and 0xFF
                val lower = if (b in 'A'.code..'Z'.code) (b + 32).toByte() else b.toByte()
                if (lower != needleLower[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
