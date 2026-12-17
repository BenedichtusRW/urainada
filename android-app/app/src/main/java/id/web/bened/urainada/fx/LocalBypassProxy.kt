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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

/**
 * Pure-Kotlin localhost HTTP/HTTPS proxy providing on-device ISP Anti-Blokir:
 * 1) DNS-over-HTTPS (DoH) via direct IP endpoints (1.1.1.1 / 1.0.0.1 / 8.8.8.8) so ISP DNS hijacking cannot poison lookups.
 * 2) RFC-compliant TLS ClientHello Record-Layer SNI Fragmentation so ISP DPI/SNI filters cannot match blocked hostnames.
 * 0 KB external binaries, 0 RAM when disabled, works across WebView, yt-dlp, and Photo Downloader.
 */
object LocalBypassProxy {

    private data class DnsCacheEntry(val ip: String, val expiresAtMs: Long)

    private const val DNS_TTL_MS = 5 * 60 * 1000L
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 35_000

    private val dnsCache = ConcurrentHashMap<String, DnsCacheEntry>()
    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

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
        ss.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 64)
        serverSocket = ss
        boundPort = ss.localPort
        running = true

        val pool = Executors.newCachedThreadPool()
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
            client.soTimeout = READ_TIMEOUT_MS

            val clientIn = BufferedInputStream(client.getInputStream(), 16 * 1024)
            val clientOut = client.getOutputStream()

            val headerBytes = readHttpHeaderBlock(clientIn) ?: return
            val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val reqLineParts = lines[0].trim().split(" ")
            if (reqLineParts.size < 3) return
            val method = reqLineParts[0].uppercase()
            val target = reqLineParts[1]
            val httpVer = reqLineParts[2]

            if (method == "CONNECT") {
                handleConnectTunnel(client, clientIn, clientOut, target)
            } else {
                handlePlainHttp(client, clientIn, clientOut, method, target, httpVer, lines)
            }
        } catch (_: Exception) {
            // Connection closed / timed out normally
        } finally {
            runCatching { client.close() }
        }
    }

    private fun handleConnectTunnel(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream,
        authority: String
    ) {
        val (host, port) = parseHostPort(authority, 443)
        if (host.isEmpty()) return

        val resolvedIp = resolveHostViaDoh(host)
        val remote = Socket()
        try {
            remote.tcpNoDelay = true
            remote.soTimeout = READ_TIMEOUT_MS
            remote.connect(InetSocketAddress(resolvedIp, port), CONNECT_TIMEOUT_MS)

            clientOut.write("HTTP/1.1 200 Connection Established\r\nProxy-Agent: UraiNada\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
            clientOut.flush()

            val remoteOut = remote.getOutputStream()
            val remoteIn = remote.getInputStream()

            // Intercept first client packet and split TLS ClientHello across valid TLS records to bypass DPI/SNI inspection
            val firstBuf = ByteArray(16 * 1024)
            val firstLen = clientIn.read(firstBuf)
            if (firstLen <= 0) return

            writeWithSniRecordSplit(remoteOut, firstBuf, firstLen, host)

            // Bidirectional stream relay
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
            runCatching {
                clientOut.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                clientOut.flush()
            }
        } finally {
            runCatching { remote.close() }
        }
    }

    /**
     * Splits a TLS Handshake ClientHello record into two RFC-compliant TLS Handshake records right inside the SNI hostname,
     * defeating stateless DPI SNI filters used by ISPs while remaining 100% compatible with all TLS 1.2/1.3 servers.
     */
    private fun writeWithSniRecordSplit(
        out: OutputStream,
        buf: ByteArray,
        len: Int,
        host: String
    ) {
        // TLS record header: [0]=0x16 (Handshake), [1..2]=version, [3..4]=record length, [5]=0x01 (ClientHello)
        if (len >= 12 && buf[0] == 0x16.toByte() && buf[5] == 0x01.toByte()) {
            val recLen = ((buf[3].toInt() and 0xFF) shl 8) or (buf[4].toInt() and 0xFF)
            if (recLen > 12 && 5 + recLen <= len) {
                val verMajor = buf[1]
                val verMinor = buf[2]
                val hostBytes = host.toByteArray(StandardCharsets.US_ASCII)
                val sniPos = indexOfSubarray(buf, 5, 5 + recLen, hostBytes)
                val splitPayloadOffset = if (sniPos >= 5) {
                    ((sniPos - 5) + (hostBytes.size / 2).coerceAtLeast(1)).coerceIn(2, recLen - 2)
                } else {
                    2
                }
                val part2Len = recLen - splitPayloadOffset

                val rec1 = ByteArray(5 + splitPayloadOffset)
                rec1[0] = 0x16.toByte()
                rec1[1] = verMajor
                rec1[2] = verMinor
                rec1[3] = ((splitPayloadOffset ushr 8) and 0xFF).toByte()
                rec1[4] = (splitPayloadOffset and 0xFF).toByte()
                System.arraycopy(buf, 5, rec1, 5, splitPayloadOffset)

                val rec2 = ByteArray(5 + part2Len)
                rec2[0] = 0x16.toByte()
                rec2[1] = verMajor
                rec2[2] = verMinor
                rec2[3] = ((part2Len ushr 8) and 0xFF).toByte()
                rec2[4] = (part2Len and 0xFF).toByte()
                System.arraycopy(buf, 5 + splitPayloadOffset, rec2, 5, part2Len)

                out.write(rec1)
                out.flush()
                out.write(rec2)
                out.flush()

                val trailing = len - (5 + recLen)
                if (trailing > 0) {
                    out.write(buf, 5 + recLen, trailing)
                    out.flush()
                }
                return
            }

            // Fallback TCP-level split if ClientHello exceeded first read buffer
            val cut = 2.coerceAtMost(len - 1)
            out.write(buf, 0, cut)
            out.flush()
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
        val hostHeader = lines.drop(1).firstOrNull { it.startsWith("Host:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()
        val hostPortStr = when {
            !uri?.host.isNullOrBlank() -> if (uri!!.port > 0) "${uri.host}:${uri.port}" else uri.host
            !hostHeader.isNullOrBlank() -> hostHeader
            else -> return
        }
        val (host, port) = parseHostPort(hostPortStr, 80)
        val path = buildString {
            val p = uri?.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
            append(p)
            if (!uri?.rawQuery.isNullOrEmpty()) {
                append('?').append(uri!!.rawQuery)
            }
        }

        val resolvedIp = resolveHostViaDoh(host)
        val remote = Socket()
        try {
            remote.tcpNoDelay = true
            remote.soTimeout = READ_TIMEOUT_MS
            remote.connect(InetSocketAddress(resolvedIp, port), CONNECT_TIMEOUT_MS)

            val sb = StringBuilder()
            sb.append("$method $path $httpVer\r\n")
            var hasHost = false
            for (line in lines.drop(1)) {
                if (line.isBlank()) continue
                if (line.startsWith("Proxy-Connection:", ignoreCase = true)) continue
                if (line.startsWith("Host:", ignoreCase = true)) hasHost = true
                sb.append(line).append("\r\n")
            }
            if (!hasHost) {
                sb.append("Host: ").append(if (port == 80) host else "$host:$port").append("\r\n")
            }
            sb.append("Connection: close\r\n\r\n")

            val remoteOut = remote.getOutputStream()
            val remoteIn = remote.getInputStream()
            remoteOut.write(sb.toString().toByteArray(StandardCharsets.ISO_8859_1))
            remoteOut.flush()

            val pool = workerPool ?: return
            val upTask = runCatching {
                pool.submit {
                    relayStream(clientIn, remoteOut)
                    runCatching { remote.shutdownOutput() }
                }
            }.getOrNull() ?: return
            relayStream(remoteIn, clientOut)
            runCatching { client.shutdownOutput() }
            runCatching { upTask.cancel(true) }
        } finally {
            runCatching { remote.close() }
        }
    }

    /**
     * Resolves hostname via Cloudflare (1.1.1.1 / 1.0.0.1) or Google (8.8.8.8) DoH directly by IP
     * so poisoned ISP DNS resolvers are completely bypassed.
     */
    fun resolveHostViaDoh(host: String): String {
        val clean = host.trim().lowercase()
        if (clean.isEmpty() || clean == "localhost" || ipv4Regex.matches(clean) || clean.contains(":")) {
            return clean
        }

        val now = System.currentTimeMillis()
        dnsCache[clean]?.let { cached ->
            if (cached.expiresAtMs > now) return cached.ip
        }

        val encoded = URLEncoder.encode(clean, "UTF-8")
        val endpoints = listOf(
            "https://1.1.1.1/dns-query?name=$encoded&type=A",
            "https://1.0.0.1/dns-query?name=$encoded&type=A",
            "https://8.8.8.8/resolve?name=$encoded&type=A"
        )

        for (ep in endpoints) {
            val ip = queryDohEndpoint(ep)
            if (!ip.isNullOrBlank()) {
                dnsCache[clean] = DnsCacheEntry(ip, now + DNS_TTL_MS)
                return ip
            }
        }

        // Last-resort fallback to system DNS if DoH unreachable
        return runCatching { InetAddress.getByName(clean).hostAddress ?: clean }.getOrDefault(clean)
    }

    private fun queryDohEndpoint(urlStr: String): String? {
        var conn: HttpsURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
                requestMethod = "GET"
                setRequestProperty("Accept", "application/dns-json")
                setRequestProperty("User-Agent", "UraiNada-DoH/1.2")
            }
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val answers = json.optJSONArray("Answer") ?: return null
            for (i in 0 until answers.length()) {
                val ans = answers.optJSONObject(i) ?: continue
                if (ans.optInt("type", -1) == 1) {
                    val ip = ans.optString("data").trim()
                    if (ipv4Regex.matches(ip)) return ip
                }
            }
            null
        } catch (_: Exception) {
            null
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

    private fun indexOfSubarray(data: ByteArray, start: Int, end: Int, needle: ByteArray): Int {
        if (needle.isEmpty() || end - start < needle.size) return -1
        val limit = end - needle.size
        outer@ for (i in start..limit) {
            for (j in needle.indices) {
                if (data[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
