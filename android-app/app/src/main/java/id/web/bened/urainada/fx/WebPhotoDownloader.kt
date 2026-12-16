package id.web.bened.urainada.fx

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.util.Locale
import java.util.UUID

/**
 * Pure-Android raw Photo & Direct Web Stream downloader for UraiNada Pro (+0 KB external libs).
 * - Preserves 100% original image format & quality (PNG stays PNG, JPG stays JPG, WEBP stays WEBP, GIF stays GIF)
 * - Detects true file format via HTTP Content-Type + binary Magic Bytes
 * - Routes through NetworkBypassManager (Anti-Blokir DoH/SNI or Custom Proxy) with WebView cookies & referer
 */
object WebPhotoDownloader {

    private const val MAX_THUMB_BYTES = 5 * 1024 * 1024 // 5 MB cap for thumbnail decode safety

    fun estimatePhotoBytesFallback(width: Int, height: Int, ext: String): Long {
        val pixels = if (width > 0 && height > 0) width.toLong() * height.toLong() else 800_000L
        val bytesPerPixel = when (ext.lowercase(Locale.US)) {
            "png" -> 1.15
            "gif" -> 0.85
            "webp" -> 0.18
            "avif" -> 0.14
            else -> 0.24 // jpg
        }
        return (pixels * bytesPerPixel).toLong().coerceIn(24_000L, 18_000_000L)
    }

    /**
     * Lightweight HTTP HEAD probe for real file size (Content-Length) and format (Content-Type)
     * without downloading the image body.
     */
    fun probeImageSizeAndExt(
        url: String,
        referer: String?,
        cookie: String?,
        userAgent: String?
    ): Pair<Long, String?> {
        if (url.startsWith("data:image/", ignoreCase = true)) {
            val comma = url.indexOf(',')
            val approx = if (comma > 0) ((url.length - comma) * 3L / 4L) else 0L
            return Pair(approx, WebPageMediaScanner.guessImageExtFromUrl(url))
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = NetworkBypassManager.openProxiedConnection(
                urlStr = url,
                referer = referer,
                cookie = cookie,
                userAgent = userAgent,
                method = "HEAD",
                connectTimeoutMs = 5000,
                readTimeoutMs = 5000
            )
            val code = conn.responseCode
            if (code in 200..399) {
                val len = conn.contentLengthLong
                val ct = conn.contentType
                Pair(if (len > 0L) len else 0L, extFromMime(ct))
            } else {
                Pair(0L, null)
            }
        } catch (_: Exception) {
            Pair(0L, null)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /**
     * Loads a memory-safe downsampled thumbnail bitmap for the Photo Gallery dialog.
     */
    fun loadThumbnail(
        url: String,
        referer: String?,
        cookie: String?,
        userAgent: String?,
        maxDimPx: Int = 240
    ): Bitmap? {
        return try {
            val bytes = if (url.startsWith("data:image/", ignoreCase = true)) {
                decodeDataUri(url) ?: return null
            } else {
                var conn: HttpURLConnection? = null
                try {
                    conn = NetworkBypassManager.openProxiedConnection(
                        urlStr = url,
                        referer = referer,
                        cookie = cookie,
                        userAgent = userAgent,
                        method = "GET",
                        connectTimeoutMs = 7000,
                        readTimeoutMs = 10000
                    )
                    if (conn.responseCode !in 200..299) return null
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    conn.inputStream.use { inp ->
                        while (total < MAX_THUMB_BYTES) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            total += n
                        }
                    }
                    out.toByteArray()
                } finally {
                    runCatching { conn?.disconnect() }
                }
            }

            if (bytes.isEmpty()) return null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

            var sample = 1
            while (opts.outWidth / sample > maxDimPx * 2 || opts.outHeight / sample > maxDimPx * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Downloads raw image bytes unmodified, verifies true format via Magic Bytes + Content-Type,
     * saves into Download/UraiNada (visible in Gallery), and records in DownloadHistoryStore.
     */
    fun downloadOriginalPhoto(
        context: Context,
        imageUrl: String,
        pageTitle: String,
        indexSuffix: String,
        referer: String?,
        cookie: String?,
        userAgent: String?
    ): DownloadRecord {
        val appCtx = context.applicationContext
        val tmpDir = File(appCtx.cacheDir, "urainada_img_${UUID.randomUUID().toString().take(8)}")
        tmpDir.mkdirs()
        val tmpFile = File(tmpDir, "raw.bin")

        try {
            var headerMime: String? = null
            if (imageUrl.startsWith("data:image/", ignoreCase = true)) {
                val raw = decodeDataUri(imageUrl) ?: throw IllegalStateException("Data gambar tidak valid.")
                FileOutputStream(tmpFile).use { it.write(raw) }
                headerMime = imageUrl.substringAfter("data:").substringBefore(';')
            } else {
                var conn: HttpURLConnection? = null
                try {
                    conn = NetworkBypassManager.openProxiedConnection(
                        urlStr = imageUrl,
                        referer = referer,
                        cookie = cookie,
                        userAgent = userAgent,
                        method = "GET",
                        connectTimeoutMs = 12_000,
                        readTimeoutMs = 25_000
                    )
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        throw IllegalStateException("Server menolak unduhan gambar (HTTP $code)")
                    }
                    headerMime = conn.contentType
                    conn.inputStream.use { inp ->
                        FileOutputStream(tmpFile).use { out ->
                            inp.copyTo(out, 32 * 1024)
                        }
                    }
                } finally {
                    runCatching { conn?.disconnect() }
                }
            }

            if (!tmpFile.exists() || tmpFile.length() == 0L) {
                throw IllegalStateException("File gambar kosong.")
            }

            val headBytes = ByteArray(16)
            val headLen = tmpFile.inputStream().use { it.read(headBytes) }.coerceAtLeast(0)
            val (ext, mime) = detectTrueImageFormat(headBytes, headLen, headerMime, imageUrl)

            val cleanTitle = DownloadFormatUtils.sanitizeFileName(pageTitle.ifBlank { "Foto_UraiNada" }, 56)
            val tag = if (indexSuffix.isNotBlank()) "_$indexSuffix" else ""
            val finalName = "${cleanTitle}${tag}_${System.currentTimeMillis() % 10000}.$ext"

            val (contentUri, savedFolder) = DownloadHistoryStore.exportToPublicDownloads(
                context = appCtx,
                sourceFile = tmpFile,
                desiredFileName = finalName,
                mimeType = mime
            )

            val record = DownloadRecord(
                id = "img_${UUID.randomUUID().toString().take(8)}",
                title = if (indexSuffix.isNotBlank()) "$pageTitle ($indexSuffix)" else pageTitle,
                sourceUrl = imageUrl,
                fileName = finalName,
                formatBadge = "FOTO ${ext.uppercase(Locale.US)}",
                fxSummary = "Asli",
                sizeBytes = tmpFile.length(),
                savedPathLabel = savedFolder,
                contentUri = contentUri,
                mimeType = mime,
                timestampMs = System.currentTimeMillis()
            )
            DownloadHistoryStore.addRecord(appCtx, record)
            return record
        } finally {
            runCatching { tmpDir.deleteRecursively() }
        }
    }

    /**
     * Direct HTTP stream downloader fallback for generic websites with <video>/<audio> tags
     * when yt-dlp doesn't support that site.
     */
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
        val ext = media.ext.lowercase(Locale.US).ifBlank { if (media.kind == DownloadMediaKind.AUDIO) "mp3" else "mp4" }
        val tmpFile = File(tmpDir, "stream.$ext")

        var conn: HttpURLConnection? = null
        try {
            onProgress(3, "Menghubungkan ke stream media...", media.label)
            conn = NetworkBypassManager.openProxiedConnection(
                urlStr = media.url,
                referer = referer,
                cookie = cookie,
                userAgent = userAgent,
                method = "GET",
                connectTimeoutMs = 15_000,
                readTimeoutMs = 30_000
            )
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Gagal mengunduh stream langsung (HTTP $code)")
            }
            val totalBytes = conn.contentLengthLong
            var downloaded = 0L
            val buf = ByteArray(32 * 1024)
            var lastReportedPct = -1

            conn.inputStream.use { inp ->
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
            onProgress(96, "Menyimpan ke Download/UraiNada...", ext.uppercase(Locale.US))

            val mime = DownloadFormatUtils.mimeTypeForExt(ext)
            val cleanTitle = DownloadFormatUtils.sanitizeFileName(pageTitle.ifBlank { "Media_Web" }, 64)
            val finalName = "${cleanTitle}.${ext}"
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

    private fun decodeDataUri(dataUri: String): ByteArray? {
        val comma = dataUri.indexOf(',')
        if (comma < 0) return null
        val payload = dataUri.substring(comma + 1)
        return runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull()
    }

    private fun extFromMime(mime: String?): String? {
        val m = mime?.lowercase(Locale.US)?.substringBefore(';')?.trim() ?: return null
        return when (m) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/avif" -> "avif"
            else -> null
        }
    }

    private fun detectTrueImageFormat(
        head: ByteArray,
        len: Int,
        contentType: String?,
        url: String
    ): Pair<String, String> {
        // 1. Magic Bytes (100% authoritative)
        if (len >= 4 &&
            head[0] == 0x89.toByte() &&
            head[1] == 0x50.toByte() &&
            head[2] == 0x4E.toByte() &&
            head[3] == 0x47.toByte()
        ) {
            return Pair("png", "image/png")
        }
        if (len >= 3 &&
            head[0] == 0xFF.toByte() &&
            head[1] == 0xD8.toByte() &&
            head[2] == 0xFF.toByte()
        ) {
            return Pair("jpg", "image/jpeg")
        }
        if (len >= 12 &&
            head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'E'.code.toByte() &&
            head[10] == 'B'.code.toByte() && head[11] == 'P'.code.toByte()
        ) {
            return Pair("webp", "image/webp")
        }
        if (len >= 4 &&
            head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == '8'.code.toByte()
        ) {
            return Pair("gif", "image/gif")
        }
        if (len >= 12 &&
            head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte() &&
            head[8] == 'a'.code.toByte() && head[9] == 'v'.code.toByte() &&
            head[10] == 'i'.code.toByte() && head[11] == 'f'.code.toByte()
        ) {
            return Pair("avif", "image/avif")
        }

        // 2. Fallback to HTTP Content-Type -> URL extension -> jpg
        val ext = extFromMime(contentType) ?: WebPageMediaScanner.guessImageExtFromUrl(url)
        val mime = when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "avif" -> "image/avif"
            else -> "image/jpeg"
        }
        return Pair(ext, mime)
    }
}
