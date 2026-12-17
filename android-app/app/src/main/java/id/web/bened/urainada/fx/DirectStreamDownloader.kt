package id.web.bened.urainada.fx

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.util.Locale
import java.util.UUID

/**
 * Direct HTML5 Audio/Video stream downloader fallback for generic websites
 * when yt-dlp doesn't natively support a custom web player.
 * Routes automatically through NetworkBypassManager (Anti-Blokir DoH/SNI or Custom Proxy).
 */
object DirectStreamDownloader {

    fun downloadDirectStream(
        context: Context,
        media: DetectedDirectMedia,
        pageTitle: String,
        referer: String?,
        cookie: String?,
        userAgent: String?,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, stage: String, detail: String) -> Unit
    ): DownloadRecord {
        val appCtx = context.applicationContext
        val tmpDir = File(appCtx.cacheDir, "urainada_direct_${UUID.randomUUID().toString().take(8)}")
        tmpDir.mkdirs()
        val ext = media.ext.lowercase(Locale.US)
            .ifBlank { if (media.kind == DownloadMediaKind.AUDIO) "mp3" else "mp4" }
        val tmpFile = File(tmpDir, "stream.$ext")

        var conn: HttpURLConnection? = null
        val cleanRef = referer?.replace("\r", "")?.replace("\n", "")?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCookie = cookie?.replace("\r", "")?.replace("\n", "")?.trim()?.takeIf { it.isNotEmpty() }
        val cleanUa = userAgent?.replace("\r", "")?.replace("\n", "")?.trim()?.takeIf { it.isNotEmpty() }
        try {
            onProgress(3, "Menghubungkan ke stream media...", media.label)
            var currentUrl = media.url.trim()
            if (!currentUrl.startsWith("http://", true) && !currentUrl.startsWith("https://", true)) {
                throw IllegalArgumentException("Skema URL stream tidak didukung.")
            }
            var redirects = 0
            while (true) {
                val c = NetworkBypassManager.openProxiedConnection(
                    urlStr = currentUrl,
                    referer = cleanRef,
                    cookie = cleanCookie,
                    userAgent = cleanUa,
                    method = "GET",
                    connectTimeoutMs = 15_000,
                    readTimeoutMs = 30_000
                ).apply { instanceFollowRedirects = false }
                conn = c

                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308) && redirects < 5) {
                    val loc = c.getHeaderField("Location")?.trim().orEmpty()
                    runCatching { c.disconnect() }
                    if (loc.isEmpty()) throw IllegalStateException("Redirect stream kosong (HTTP $code)")
                    val nextUrl = runCatching { java.net.URL(java.net.URL(currentUrl), loc).toString() }
                        .getOrElse { loc }
                    if (!nextUrl.startsWith("http://", true) && !nextUrl.startsWith("https://", true)) {
                        throw IllegalStateException("Redirect stream tidak valid.")
                    }
                    currentUrl = nextUrl
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("Gagal mengunduh stream langsung (HTTP $code)")
                }
                break
            }
            val activeConn = conn ?: throw IllegalStateException("Koneksi stream gagal.")
            val totalBytes = activeConn.contentLengthLong
            var downloaded = 0L
            val buf = ByteArray(32 * 1024)
            var lastReportedPct = -1

            activeConn.inputStream.use { inp ->
                FileOutputStream(tmpFile).use { out ->
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Unduhan dibatalkan.")
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val pct = if (totalBytes > 0L) {
                            ((downloaded * 94L) / totalBytes).toInt().coerceIn(3, 94)
                        } else {
                            ((downloaded / (256 * 1024L)).toInt() % 80 + 10).coerceIn(10, 90)
                        }
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            onProgress(
                                pct,
                                "Mengunduh langsung...",
                                DownloadFormatUtils.formatExactBytes(downloaded)
                            )
                        }
                    }
                }
            }

            if (tmpFile.length() == 0L) throw IllegalStateException("Stream media kosong.")
            val saveLabel = DownloadHistoryStore.displayLocationLabel(FxRepository.getState().downloadLocation)
            onProgress(96, "Menyimpan ke $saveLabel...", ext.uppercase(Locale.US))

            val mime = DownloadFormatUtils.mimeTypeForExt(ext)
            val cleanTitle = DownloadFormatUtils.sanitizeFileName(pageTitle.ifBlank { "Media_Web" }, 64)
            val finalName = "$cleanTitle.$ext"
            val (contentUri, savedFolder) = DownloadHistoryStore.exportToPublicDownloads(
                context = appCtx,
                sourceFile = tmpFile,
                desiredFileName = finalName,
                mimeType = mime
            )

            val record = DownloadRecord(
                id = "dir_${UUID.randomUUID().toString().take(8)}",
                title = pageTitle,
                sourceUrl = media.url,
                fileName = finalName,
                formatBadge = ext.uppercase(Locale.US),
                fxSummary = "Asli",
                sizeBytes = tmpFile.length(),
                savedPathLabel = savedFolder,
                contentUri = contentUri,
                mimeType = mime,
                timestampMs = System.currentTimeMillis()
            )
            DownloadHistoryStore.addRecord(appCtx, record)
            onProgress(100, "Selesai disimpan!", "$savedFolder/$finalName")
            return record
        } finally {
            runCatching { conn?.disconnect() }
            runCatching { tmpDir.deleteRecursively() }
        }
    }
}
