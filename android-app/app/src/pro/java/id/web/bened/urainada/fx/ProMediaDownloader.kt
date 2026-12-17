package id.web.bened.urainada.fx

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.pow

/**
 * Pro-only embedded media downloader powered by youtubedl-android (yt-dlp + FFmpeg).
 * 100% local on device (Rp 0 server cost), self-updating yt-dlp cipher extractor,
 * and native FFmpeg rendering for UraiNada audio effects (Slowed + Reverb, Nightcore,
 * Bass Boost, 3-Band EQ, Pitch, Volume, Limiter).
 */
object ProMediaDownloader : MediaDownloaderBackend {

    override val isAvailable: Boolean = true

    @Volatile
    private var engineReady = false

    @Volatile
    private var autoUpdatedThisSession = false

    private val activeFfmpegProcesses = ConcurrentHashMap<String, Process>()
    private val activeYtdlProcessIds = ConcurrentHashMap<String, String>()
    private val cancelledJobs = ConcurrentHashMap.newKeySet<String>()
    private val analysisCache = ConcurrentHashMap<String, Pair<Long, MediaAnalysis>>()

    private data class RequestSnapshot(
        val referer: String? = null,
        val cookie: String? = null,
        val userAgent: String? = null,
        val pageTitle: String? = null
    ) {
        fun origin(): String? {
            val ref = referer ?: return null
            return runCatching {
                val u = java.net.URI(ref)
                if (u.scheme.isNullOrBlank() || u.authority.isNullOrBlank()) null else "${u.scheme}://${u.authority}"
            }.getOrNull()
        }
    }

    private fun cleanHeaderValue(raw: String?): String? =
        raw?.replace("\r", "")?.replace("\n", "")?.trim()?.takeIf { it.isNotEmpty() }

    private fun requireHttpUrl(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            throw IllegalArgumentException("Tautan unduhan wajib diawali http:// atau https://")
        }
        return trimmed
    }

    @Volatile
    private var latestRequestSnapshot = RequestSnapshot()

    override fun setRequestContext(referer: String?, cookie: String?, userAgent: String?, pageTitle: String?) {
        latestRequestSnapshot = RequestSnapshot(
            referer = cleanHeaderValue(referer),
            cookie = cleanHeaderValue(cookie),
            userAgent = cleanHeaderValue(userAgent),
            pageTitle = cleanHeaderValue(pageTitle)
        )
    }

    private fun isHlsUrl(url: String): Boolean =
        url.lowercase(Locale.US).substringBefore('#').contains(".m3u8")

    private fun buildHlsFallbackAnalysis(url: String, snap: RequestSnapshot): MediaAnalysis {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        val videoOpt = FormatOption(
            id = "video_hls_best",
            kind = DownloadMediaKind.VIDEO,
            container = "mp4",
            qualityLabel = "Terbaik (HLS)",
            detailLabel = "Stream langsung · ukuran menyesuaikan",
            selector = "best",
            estimatedBytes = 0L,
            videoHeight = 720
        )
        return MediaAnalysis(
            url = url,
            title = snap.pageTitle ?: "Stream HLS ${host}".trim(),
            uploader = host.ifBlank { "Web Media" },
            durationSec = 0,
            extractor = "HLS Langsung",
            audioOptions = buildAudioOptions(0, 0L),
            videoOptions = listOf(videoOpt),
            requestReferer = snap.referer,
            requestCookie = snap.cookie,
            requestUserAgent = snap.userAgent
        )
    }

    private const val ANALYSIS_CACHE_TTL_MS = 15L * 60L * 1000L
    private const val ANALYSIS_CACHE_MAX = 24

    private fun isYouTubeUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        return low.contains("youtube.com") || low.contains("youtu.be")
    }

    private fun normalizeTargetUrl(rawUrl: String): String {
        val trimmed = requireHttpUrl(rawUrl)
        if (!isYouTubeUrl(trimmed)) return trimmed
        // Strip Mix/Radio &list=RD... params on watch URLs to avoid playlist-radio edge cases
        val vMatch = Regex("[?&]v=([A-Za-z0-9_-]{11})").find(trimmed)
        if (vMatch != null && trimmed.contains("/watch", ignoreCase = true)) {
            return "https://www.youtube.com/watch?v=${vMatch.groupValues[1]}"
        }
        return trimmed
    }

    private fun getYtdlpCacheDir(context: Context): File {
        val dir = File(context.applicationContext.cacheDir, "ytdlp_cache")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun applyCommonOptions(
        context: Context,
        req: YoutubeDLRequest,
        url: String,
        snap: RequestSnapshot,
        playerClient: String? = null
    ) {
        req.addOption("--cache-dir", getYtdlpCacheDir(context).absolutePath)
        req.addOption("--no-playlist")
        req.addOption("--force-ipv4")
        req.addOption("--socket-timeout", 25)
        req.addOption("--retries", 4)
        req.addOption("--fragment-retries", 4)
        req.addOption("--extractor-retries", 3)
        if (isYouTubeUrl(url)) {
            // Required by yt-dlp >= 2025.11 so bundled QuickJS (libqjs.so) solves YouTube n-sig challenges
            req.addOption("--remote-components", "ejs:github")
            if (!playerClient.isNullOrBlank()) {
                req.addOption("--extractor-args", "youtube:player_client=$playerClient")
            }
        }
        if (!isYouTubeUrl(url)) {
            // Non-YouTube sites (HLS .m3u8 / generic players) reject requests without the browser session context
            snap.userAgent?.let { req.addOption("--user-agent", it) }
            snap.referer?.let { req.addOption("--referer", it) }
            snap.origin()?.let { req.addOption("--add-header", "Origin:$it") }
            snap.cookie?.let { req.addOption("--add-header", "Cookie:$it") }
        }
        NetworkBypassManager.getActiveProxyUrl()?.let { proxyUrl ->
            req.addOption("--proxy", proxyUrl)
        }
    }

    private fun isRetryableYouTube403(err: Throwable): Boolean {
        val msg = (err.message.orEmpty() + " " + (err.cause?.message.orEmpty())).lowercase(Locale.US)
        return msg.contains("403") ||
            msg.contains("forbidden") ||
            msg.contains("nsig") ||
            msg.contains("sabr") ||
            msg.contains("requested format is not available") ||
            msg.contains("sign in to confirm")
    }

    @Synchronized
    override fun ensureInitialized(context: Context) {
        if (engineReady) return
        val appCtx = context.applicationContext
        YoutubeDL.getInstance().init(appCtx)
        FFmpeg.getInstance().init(appCtx)
        engineReady = true
    }

    override fun getEngineVersion(context: Context): String {
        return runCatching {
            ensureInitialized(context)
            YoutubeDL.getInstance().version(context.applicationContext)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "Terpasang (Siap)"
        }.getOrElse { "Belum diinisialisasi" }
    }

    override fun updateEngine(context: Context, nightly: Boolean): Pair<Boolean, String> {
        val appCtx = context.applicationContext
        return try {
            ensureInitialized(appCtx)
            val channel = if (nightly) {
                YoutubeDL.UpdateChannel.NIGHTLY
            } else {
                YoutubeDL.UpdateChannel.STABLE
            }
            val status = YoutubeDL.getInstance().updateYoutubeDL(appCtx, channel)
            val ver = YoutubeDL.getInstance().version(appCtx)?.trim().orEmpty()
            val tag = if (nightly) "Nightly" else "Stable"
            when (status) {
                YoutubeDL.UpdateStatus.DONE ->
                    Pair(true, "Mesin yt-dlp ($tag) berhasil diperbarui ke $ver")
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE ->
                    Pair(true, "Mesin yt-dlp ($tag) sudah paling baru ($ver)")
                null ->
                    Pair(false, "Gagal memeriksa pembaruan mesin yt-dlp.")
            }
        } catch (t: Throwable) {
            val root = t.cause ?: t
            val msg = root.message?.take(140) ?: root.javaClass.simpleName
            Pair(false, "Gagal memperbarui yt-dlp: $msg")
        }
    }

    override fun peekCachedAnalysis(url: String): MediaAnalysis? {
        val key = runCatching { normalizeTargetUrl(url) }.getOrNull() ?: return null
        val entry = analysisCache[key] ?: return null
        if (System.currentTimeMillis() - entry.first > ANALYSIS_CACHE_TTL_MS) {
            analysisCache.remove(key)
            return null
        }
        val snap = latestRequestSnapshot
        return if (snap.referer != null || snap.cookie != null) {
            entry.second.copy(
                requestReferer = snap.referer ?: entry.second.requestReferer,
                requestCookie = snap.cookie ?: entry.second.requestCookie,
                requestUserAgent = snap.userAgent ?: entry.second.requestUserAgent
            )
        } else {
            entry.second
        }
    }

    override fun analyzeUrl(context: Context, url: String): MediaAnalysis {
        peekCachedAnalysis(url)?.let { return it }

        val snap = latestRequestSnapshot
        val appCtx = context.applicationContext
        ensureInitialized(appCtx)

        val cleanUrl = normalizeTargetUrl(url)
        fun buildInfoReq(playerClient: String?): YoutubeDLRequest {
            return YoutubeDLRequest(cleanUrl).apply {
                addOption("--no-warnings")
                addOption("--no-write-subs")
                applyCommonOptions(appCtx, this, cleanUrl, snap, playerClient)
            }
        }
        val info = try {
            YoutubeDL.getInstance().getInfo(buildInfoReq(null))
        } catch (err1: Throwable) {
            if (!isYouTubeUrl(cleanUrl) && isHlsUrl(cleanUrl)) {
                return buildHlsFallbackAnalysis(cleanUrl, snap)
            }
            if (!isYouTubeUrl(cleanUrl) || !isRetryableYouTube403(err1)) {
                throw err1
            }
            YoutubeDL.getInstance().getInfo(buildInfoReq("android_vr,tv,web_embedded,mweb"))
        }
        val duration = info.duration.coerceAtLeast(0)
        val title = info.title?.trim()?.takeIf { it.isNotEmpty() }
            ?: info.fulltitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Media UraiNada"
        val uploader = info.uploader?.trim()?.takeIf { it.isNotEmpty() }
            ?: info.extractorKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Web Media"
        val extractor = info.extractorKey?.trim()?.takeIf { it.isNotEmpty() } ?: "Web"

        val formats = info.formats.orEmpty()
        val bestAudioBytes = estimateBestAudioBytes(formats, duration)
        val audioOptions = buildAudioOptions(duration, bestAudioBytes)
        val videoOptions = buildVideoOptions(info, formats, duration, bestAudioBytes)

        val result = MediaAnalysis(
            url = normalizeTargetUrl(info.webpageUrl?.takeIf { it.isNotBlank() } ?: cleanUrl),
            title = title,
            uploader = uploader,
            durationSec = duration,
            extractor = extractor,
            audioOptions = audioOptions,
            videoOptions = videoOptions,
            requestReferer = snap.referer,
            requestCookie = snap.cookie,
            requestUserAgent = snap.userAgent
        )
        val now = System.currentTimeMillis()
        if (analysisCache.size >= ANALYSIS_CACHE_MAX) {
            analysisCache.entries.minByOrNull { it.value.first }?.key?.let { analysisCache.remove(it) }
        }
        analysisCache[cleanUrl] = Pair(now, result)
        analysisCache[result.url] = Pair(now, result)
        return result
    }

    private fun estimateFormatBytes(f: VideoFormat, durationSec: Int): Long {
        if (f.fileSize > 0L) return f.fileSize
        if (f.fileSizeApproximate > 0L) return f.fileSizeApproximate
        val bitrateKbps = when {
            f.tbr > 0 -> f.tbr
            f.abr > 0 -> f.abr
            else -> 0
        }
        return if (bitrateKbps > 0 && durationSec > 0) {
            (bitrateKbps.toLong() * 1000L / 8L) * durationSec.toLong()
        } else {
            0L
        }
    }

    private fun estimateBestAudioBytes(formats: List<VideoFormat>, durationSec: Int): Long {
        val audioOnly = formats.filter {
            val vc = it.vcodec.orEmpty()
            val ac = it.acodec.orEmpty()
            (vc.equals("none", ignoreCase = true) || vc.isEmpty()) &&
                ac.isNotEmpty() && !ac.equals("none", ignoreCase = true)
        }
        val best = audioOnly.maxByOrNull { maxOf(it.abr, it.tbr) }
        val real = best?.let { estimateFormatBytes(it, durationSec) } ?: 0L
        if (real > 0L) return real
        return if (durationSec > 0) 16_000L * durationSec.toLong() else 0L
    }

    private fun buildAudioOptions(durationSec: Int, bestAudioBytes: Long): List<FormatOption> {
        fun kbpsBytes(kbps: Int): Long =
            if (durationSec > 0) (kbps.toLong() * 1000L / 8L) * durationSec.toLong() else 0L

        val m4aBytes = if (bestAudioBytes > 0L) bestAudioBytes else kbpsBytes(128)
        val wavBytes = if (durationSec > 0) 176_400L * durationSec.toLong() else 0L
        val flacBytes = if (durationSec > 0) 105_000L * durationSec.toLong() else 0L

        val list = listOf(
            FormatOption(
                id = "audio_mp3_48",
                kind = DownloadMediaKind.AUDIO,
                container = "mp3",
                qualityLabel = "MP3 48k",
                detailLabel = "Super Hemat · ${DownloadFormatUtils.formatBytes(kbpsBytes(48))}",
                selector = "bestaudio/best",
                estimatedBytes = kbpsBytes(48),
                audioBitrateKbps = 48
            ),
            FormatOption(
                id = "audio_mp3_128",
                kind = DownloadMediaKind.AUDIO,
                container = "mp3",
                qualityLabel = "MP3 128k",
                detailLabel = "Standar Musik · ${DownloadFormatUtils.formatBytes(kbpsBytes(128))}",
                selector = "bestaudio/best",
                estimatedBytes = kbpsBytes(128),
                audioBitrateKbps = 128
            ),
            FormatOption(
                id = "audio_mp3_192",
                kind = DownloadMediaKind.AUDIO,
                container = "mp3",
                qualityLabel = "MP3 192k",
                detailLabel = "Jernih · ${DownloadFormatUtils.formatBytes(kbpsBytes(192))}",
                selector = "bestaudio/best",
                estimatedBytes = kbpsBytes(192),
                audioBitrateKbps = 192
            ),
            FormatOption(
                id = "audio_mp3_256",
                kind = DownloadMediaKind.AUDIO,
                container = "mp3",
                qualityLabel = "MP3 256k",
                detailLabel = "Tinggi · ${DownloadFormatUtils.formatBytes(kbpsBytes(256))}",
                selector = "bestaudio/best",
                estimatedBytes = kbpsBytes(256),
                audioBitrateKbps = 256
            ),
            FormatOption(
                id = "audio_mp3_320",
                kind = DownloadMediaKind.AUDIO,
                container = "mp3",
                qualityLabel = "MP3 320k",
                detailLabel = "Studio Maks · ${DownloadFormatUtils.formatBytes(kbpsBytes(320))}",
                selector = "bestaudio/best",
                estimatedBytes = kbpsBytes(320),
                audioBitrateKbps = 320
            ),
            FormatOption(
                id = "audio_m4a",
                kind = DownloadMediaKind.AUDIO,
                container = "m4a",
                qualityLabel = "M4A AAC",
                detailLabel = "Cepat & Ringan · ${DownloadFormatUtils.formatBytes(m4aBytes)}",
                selector = "bestaudio[ext=m4a]/bestaudio/best",
                estimatedBytes = m4aBytes,
                audioBitrateKbps = 192
            ),
            FormatOption(
                id = "audio_ogg",
                kind = DownloadMediaKind.AUDIO,
                container = "ogg",
                qualityLabel = "OGG 160k",
                detailLabel = "Vorbis · ${DownloadFormatUtils.formatBytes(kbpsBytes(160))}",
                selector = "bestaudio/best",
                estimatedBytes = kbpsBytes(160),
                audioBitrateKbps = 160
            ),
            FormatOption(
                id = "audio_wav",
                kind = DownloadMediaKind.AUDIO,
                container = "wav",
                qualityLabel = "WAV PCM",
                detailLabel = "Lossless Studio · ${DownloadFormatUtils.formatBytes(wavBytes)}",
                selector = "bestaudio/best",
                estimatedBytes = wavBytes,
                audioBitrateKbps = 1411
            ),
            FormatOption(
                id = "audio_flac",
                kind = DownloadMediaKind.AUDIO,
                container = "flac",
                qualityLabel = "FLAC",
                detailLabel = "Lossless Hi-Fi · ${DownloadFormatUtils.formatBytes(flacBytes)}",
                selector = "bestaudio/best",
                estimatedBytes = flacBytes,
                audioBitrateKbps = 840
            )
        )
        return list
    }

    private fun buildVideoOptions(
        info: VideoInfo,
        formats: List<VideoFormat>,
        durationSec: Int,
        bestAudioBytes: Long
    ): List<FormatOption> {
        val standardBuckets = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160)
        val videoStreams = formats.filter {
            val vc = it.vcodec.orEmpty()
            it.height > 0 && !vc.equals("none", ignoreCase = true)
        }

        val options = ArrayList<FormatOption>()
        if (videoStreams.isNotEmpty()) {
            val byBucket = LinkedHashMap<Int, VideoFormat>()
            for (vf in videoStreams) {
                val bucket = standardBuckets.minByOrNull { abs(it - vf.height) } ?: vf.height
                if (abs(bucket - vf.height) > 120 && vf.height <= 2160) continue
                val existing = byBucket[bucket]
                if (existing == null || scoreVideoFormat(vf) > scoreVideoFormat(existing)) {
                    byBucket[bucket] = vf
                }
            }

            for (height in standardBuckets) {
                val vf = byBucket[height] ?: continue
                val vBytes = estimateFormatBytes(vf, durationSec)
                val needsAudio = vf.acodec.isNullOrBlank() || vf.acodec.equals("none", ignoreCase = true)
                val totalBytes = if (vBytes > 0L) {
                    vBytes + if (needsAudio) bestAudioBytes else 0L
                } else {
                    estimateFallbackVideoBytes(height, durationSec)
                }
                val label = when {
                    height >= 2160 -> "2160p 4K"
                    height >= 1440 -> "1440p 2K"
                    height >= 1080 -> "1080p HD"
                    height >= 720 -> "720p HD"
                    else -> "${height}p"
                }
                val fpsTag = if (vf.fps >= 50) " ${vf.fps}fps" else ""
                options.add(
                    FormatOption(
                        id = "video_$height",
                        kind = DownloadMediaKind.VIDEO,
                        container = "mp4",
                        qualityLabel = "$label$fpsTag",
                        detailLabel = "${DownloadFormatUtils.formatBytes(totalBytes)}",
                        selector = "bestvideo[vcodec^=avc1][height<=$height]+bestaudio[ext=m4a]/bestvideo[height<=$height]+bestaudio/best[height<=$height]/best",
                        estimatedBytes = totalBytes,
                        videoHeight = height
                    )
                )
            }
        }

        // Only synthesize fallback video resolutions if source actually has video (skip audio-only sites like SoundCloud)
        val hasAnyVideoTrack = info.height > 0 || formats.any {
            val vc = it.vcodec.orEmpty()
            vc.isNotBlank() && !vc.equals("none", ignoreCase = true)
        }
        if (options.isEmpty() && hasAnyVideoTrack) {
            val maxH = info.height.takeIf { it > 0 } ?: 1080
            val fallbackHeights = listOf(144, 360, 720, 1080).filter { it <= maxH || it == 360 }
            for (h in fallbackHeights) {
                val est = estimateFallbackVideoBytes(h, durationSec)
                val label = if (h >= 720) "${h}p HD" else "${h}p"
                options.add(
                    FormatOption(
                        id = "video_fb_$h",
                        kind = DownloadMediaKind.VIDEO,
                        container = "mp4",
                        qualityLabel = label,
                        detailLabel = DownloadFormatUtils.formatBytes(est),
                        selector = "bestvideo[vcodec^=avc1][height<=$h]+bestaudio[ext=m4a]/bestvideo[height<=$h]+bestaudio/best[height<=$h]/best",
                        estimatedBytes = est,
                        videoHeight = h
                    )
                )
            }
        }

        return options.sortedBy { it.videoHeight }
    }

    private fun scoreVideoFormat(vf: VideoFormat): Int {
        var score = 0
        if (vf.ext.equals("mp4", ignoreCase = true)) score += 30
        if (vf.vcodec.orEmpty().startsWith("avc1", ignoreCase = true)) score += 25
        if (vf.fileSize > 0L || vf.fileSizeApproximate > 0L) score += 10
        score += (vf.fps.coerceAtMost(60) / 10)
        return score
    }

    private fun estimateFallbackVideoBytes(height: Int, durationSec: Int): Long {
        if (durationSec <= 0) return 0L
        val kbps = when {
            height <= 144 -> 180L
            height <= 240 -> 350L
            height <= 360 -> 650L
            height <= 480 -> 1100L
            height <= 720 -> 2200L
            height <= 1080 -> 4200L
            height <= 1440 -> 7500L
            else -> 14000L
        }
        return (kbps * 1000L / 8L) * durationSec.toLong()
    }

    override fun downloadMedia(
        context: Context,
        analysis: MediaAnalysis,
        option: FormatOption,
        videoContainer: String,
        applyFx: Boolean,
        fxState: FxState,
        fxLabel: String,
        jobId: String,
        onProgress: (percent: Int, stage: String, detail: String) -> Unit
    ): DownloadRecord {
        val appCtx = context.applicationContext
        cancelledJobs.remove(jobId)
        ensureInitialized(appCtx)

        val targetExt = if (option.kind == DownloadMediaKind.AUDIO) {
            option.container.lowercase(Locale.US)
        } else {
            videoContainer.lowercase(Locale.US).ifBlank { "mp4" }
        }
        val activeFx = fxState.copy(enabled = true, bypassed = false)
        val shouldApplyFx = applyFx && activeFx.hasAnyFx()

        val workDir = File(appCtx.cacheDir, "urainada_dl/$jobId")
        if (workDir.exists()) workDir.deleteRecursively()
        workDir.mkdirs()

        try {
            onProgress(-1, "Menyiapkan stream media...", option.qualityLabel)

            val dlUrl = normalizeTargetUrl(analysis.url)
            val jobSnap = RequestSnapshot(
                referer = cleanHeaderValue(analysis.requestReferer) ?: latestRequestSnapshot.referer,
                cookie = cleanHeaderValue(analysis.requestCookie) ?: latestRequestSnapshot.cookie,
                userAgent = cleanHeaderValue(analysis.requestUserAgent) ?: latestRequestSnapshot.userAgent,
                pageTitle = analysis.title
            )
            val outTemplate = File(workDir, "source.%(ext)s").absolutePath
            val dlWeight = if (shouldApplyFx || option.kind == DownloadMediaKind.AUDIO || targetExt == "mov") {
                0.68f
            } else {
                0.92f
            }

            fun buildDlReq(selector: String, playerClient: String?): YoutubeDLRequest {
                return YoutubeDLRequest(dlUrl).apply {
                    addOption("-o", outTemplate)
                    addOption("-f", selector)
                    addOption("--no-part")
                    addOption("--no-mtime")
                    addOption("--concurrent-fragments", 4)
                    applyCommonOptions(appCtx, this, dlUrl, jobSnap, playerClient)
                    if (option.kind == DownloadMediaKind.VIDEO) {
                        val mergeFmt = when (targetExt) {
                            "mkv" -> "mkv"
                            "webm" -> "webm"
                            else -> "mp4"
                        }
                        addOption("--merge-output-format", mergeFmt)
                    }
                }
            }

            fun executeAttempt(procId: String, req: YoutubeDLRequest) {
                workDir.listFiles()?.forEach { it.delete() }
                activeYtdlProcessIds[jobId] = procId
                YoutubeDL.getInstance().execute(req, procId) { progress, etaSec, _ ->
                    if (progress >= 0f) {
                        val pct = (3 + (progress.coerceIn(0f, 100f) * dlWeight)).toInt().coerceIn(3, 92)
                        val etaText = if (etaSec > 0) " · sisa ~${etaSec}d" else ""
                        onProgress(pct, "Mengunduh ${progress.toInt()}%$etaText", option.qualityLabel)
                    }
                }
            }

            val activeProxy = NetworkBypassManager.getActiveProxyUrl()
            val isSocksProxy = activeProxy?.startsWith("socks", ignoreCase = true) == true
            val directHls = !isYouTubeUrl(dlUrl) && isHlsUrl(dlUrl) && !isSocksProxy
            if (directHls) {
                // HLS (.m3u8) on non-YouTube sites: FFmpeg with per-job browser Referer/Cookie/User-Agent + HTTP proxy
                onProgress(-1, "Mengunduh stream HLS...", option.qualityLabel)
                try {
                    runFfmpegHlsCapture(
                        context = appCtx,
                        jobId = jobId,
                        url = dlUrl,
                        snap = jobSnap,
                        httpProxyUrl = activeProxy?.takeIf {
                            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
                        },
                        outputFile = File(workDir, "source.mp4"),
                        audioOnly = option.kind == DownloadMediaKind.AUDIO
                    ) { detail -> onProgress(-1, "Mengunduh stream HLS...", detail) }
                } catch (hlsErr: Throwable) {
                    if (cancelledJobs.contains(jobId)) throw hlsErr
                    onProgress(-1, "Mencoba jalur yt-dlp...", option.qualityLabel)
                    executeAttempt(jobId, buildDlReq(option.selector, null))
                }
            } else try {
                executeAttempt(jobId, buildDlReq(option.selector, null))
            } catch (err1: Throwable) {
                if (cancelledJobs.contains(jobId) || !isYouTubeUrl(dlUrl) || !isRetryableYouTube403(err1)) {
                    throw err1
                }
                // Stage 2: Automatic alternate YouTube client fallback (android_vr / tv / web_embedded / mweb)
                onProgress(-1, "Mencoba jalur alternatif YouTube...", option.qualityLabel)
                val fallbackSelector = if (option.kind == DownloadMediaKind.AUDIO) {
                    "bestaudio/best"
                } else {
                    val h = option.videoHeight.takeIf { it > 0 } ?: 720
                    "bestvideo[height<=$h]+bestaudio/best[height<=$h]/best"
                }
                try {
                    executeAttempt(
                        "${jobId}_alt",
                        buildDlReq(fallbackSelector, "android_vr,tv,web_embedded,mweb")
                    )
                } catch (err2: Throwable) {
                    if (cancelledJobs.contains(jobId) || autoUpdatedThisSession || !isRetryableYouTube403(err2)) {
                        throw err2
                    }
                    // Stage 3: Self-heal by silently updating yt-dlp to latest Nightly and retrying once
                    onProgress(-1, "Memperbarui mesin unduh YouTube...", "Otomatis")
                    autoUpdatedThisSession = true
                    val (updatedOk, _) = updateEngine(appCtx, nightly = true)
                    if (!updatedOk || cancelledJobs.contains(jobId)) {
                        throw err2
                    }
                    onProgress(-1, "Mengulang unduhan dengan mesin terbaru...", option.qualityLabel)
                    executeAttempt("${jobId}_upd", buildDlReq(fallbackSelector, null))
                }
            }

            if (cancelledJobs.contains(jobId)) {
                throw InterruptedException("Unduhan dibatalkan.")
            }

            val downloadedFile = workDir.listFiles()
                ?.filter { it.isFile && it.length() > 0L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: throw IllegalStateException("File hasil unduhan tidak ditemukan.")

            val downloadedExt = downloadedFile.extension.lowercase(Locale.US)
            val forceLowBitrateMp3 = option.kind == DownloadMediaKind.AUDIO &&
                targetExt == "mp3" &&
                option.audioBitrateKbps in 1..64
            val needsFfmpeg = shouldApplyFx ||
                forceLowBitrateMp3 ||
                (option.kind == DownloadMediaKind.AUDIO && downloadedExt != targetExt) ||
                (option.kind == DownloadMediaKind.VIDEO && downloadedExt != targetExt)

            val finalTempFile = if (!needsFfmpeg) {
                downloadedFile
            } else {
                val renderedFile = File(workDir, "output.$targetExt")
                val stageTitle = if (shouldApplyFx) {
                    "Merender Efek UraiNada ($fxLabel)..."
                } else {
                    "Mengonversi ke ${targetExt.uppercase(Locale.US)}..."
                }
                onProgress(70, stageTitle, "Memproses lokal via FFmpeg")
                runFfmpegPipeline(
                    context = appCtx,
                    jobId = jobId,
                    inputFile = downloadedFile,
                    outputFile = renderedFile,
                    kind = option.kind,
                    targetExt = targetExt,
                    audioBitrateKbps = option.audioBitrateKbps.takeIf { it > 0 }?.coerceIn(32, 320) ?: 128,
                    applyFx = shouldApplyFx,
                    fxState = activeFx,
                    durationSec = analysis.durationSec
                ) { ffPct ->
                    val mapped = (70 + (ffPct * 0.25f)).toInt().coerceIn(70, 95)
                    onProgress(mapped, stageTitle, "FFmpeg $ffPct%")
                }
                renderedFile
            }

            if (cancelledJobs.contains(jobId)) {
                throw InterruptedException("Unduhan dibatalkan.")
            }

            val saveLabel = DownloadHistoryStore.displayLocationLabel(FxRepository.getState().downloadLocation)
            onProgress(96, "Menyimpan ke $saveLabel...", finalTempFile.name)

            val cleanTitle = DownloadFormatUtils.sanitizeFileName(analysis.title)
            val tagParts = ArrayList<String>()
            if (option.kind == DownloadMediaKind.VIDEO && option.videoHeight > 0) {
                tagParts.add("${option.videoHeight}p")
            } else if (targetExt == "mp3" && option.audioBitrateKbps > 0) {
                tagParts.add("${option.audioBitrateKbps}k")
            }
            if (shouldApplyFx) {
                tagParts.add(DownloadFormatUtils.sanitizeFileName(fxLabel, 24).replace(" ", "_"))
            }
            val suffix = if (tagParts.isEmpty()) "" else "_" + tagParts.joinToString("_")
            val finalFileName = "$cleanTitle$suffix.$targetExt"
            val mimeType = DownloadFormatUtils.mimeTypeForExt(targetExt)

            val (contentUri, savedFolder) = DownloadHistoryStore.exportToPublicDownloads(
                context = appCtx,
                sourceFile = finalTempFile,
                desiredFileName = finalFileName,
                mimeType = mimeType
            )

            val formatBadge = if (option.kind == DownloadMediaKind.AUDIO) {
                option.qualityLabel
            } else {
                "${targetExt.uppercase(Locale.US)} ${option.qualityLabel}"
            }

            val record = DownloadRecord(
                id = jobId,
                title = analysis.title,
                sourceUrl = analysis.url,
                fileName = finalFileName,
                formatBadge = formatBadge,
                fxSummary = if (shouldApplyFx) fxLabel else "Asli",
                sizeBytes = finalTempFile.length(),
                savedPathLabel = savedFolder,
                contentUri = contentUri,
                mimeType = mimeType,
                timestampMs = System.currentTimeMillis()
            )
            DownloadHistoryStore.addRecord(appCtx, record)
            onProgress(100, "Selesai disimpan!", "$savedFolder/$finalFileName")
            return record
        } finally {
            activeYtdlProcessIds.remove(jobId)
            activeFfmpegProcesses.remove(jobId)
            cancelledJobs.remove(jobId)
            runCatching { workDir.deleteRecursively() }
        }
    }

    override fun cancelJob(jobId: String) {
        cancelledJobs.add(jobId)
        val ytdlProcId = activeYtdlProcessIds.remove(jobId) ?: jobId
        runCatching { YoutubeDL.getInstance().destroyProcessById(ytdlProcId) }
        runCatching { YoutubeDL.getInstance().destroyProcessById(jobId) }
        activeFfmpegProcesses.remove(jobId)?.let { proc ->
            runCatching { proc.destroy() }
        }
    }

    private fun buildAudioFilterGraph(fx: FxState): String {
        val filters = ArrayList<String>()

        if (!fx.preservesPitch) {
            // Vinyl / Slowed + Reverb / Nightcore: natural pitch + speed coupled shift
            val rate = fx.effectiveRate().toDouble().coerceIn(0.45, 1.90)
            if (abs(rate - 1.0) > 0.004) {
                val targetSr = (44100.0 * rate).toInt().coerceIn(16000, 96000)
                filters.add("asetrate=$targetSr")
                filters.add("aresample=44100")
            }
        } else {
            // Independent tempo & pitch shift
            val speed = fx.speed.toDouble().coerceIn(0.50, 1.50)
            val pitchSt = fx.pitch.toDouble().coerceIn(-6.0, 6.0)
            if (abs(pitchSt) >= 0.05) {
                val pitchFactor = 2.0.pow(pitchSt / 12.0)
                val targetSr = (44100.0 * pitchFactor).toInt().coerceIn(22050, 88200)
                val compTempo = (speed / pitchFactor).coerceIn(0.50, 2.00)
                filters.add("asetrate=$targetSr")
                filters.add("aresample=44100")
                if (abs(compTempo - 1.0) > 0.004) {
                    filters.add(String.format(Locale.US, "atempo=%.4f", compTempo))
                }
            } else if (abs(speed - 1.0) > 0.004) {
                filters.add(String.format(Locale.US, "atempo=%.4f", speed))
            }
        }

        // 3-Band Studio EQ
        if (fx.bass != 0) {
            filters.add("bass=g=${fx.bass}:f=120:w=0.6")
        }
        if (fx.mid != 0) {
            filters.add("equalizer=f=1000:t=q:w=1.0:g=${fx.mid}")
        }
        if (fx.treble != 0) {
            filters.add("treble=g=${fx.treble}:f=8000:w=0.6")
        }

        // Smooth multi-tap Studio Hall Reverb
        if (fx.reverbWet > 0) {
            val w = (fx.reverbWet / 100.0).coerceIn(0.05, 0.85)
            val inGain = (1.0 - w * 0.22).coerceIn(0.68, 0.95)
            val d1 = (w * 0.45).coerceIn(0.10, 0.45)
            val d2 = (w * 0.30).coerceIn(0.08, 0.32)
            val d3 = (w * 0.18).coerceIn(0.05, 0.22)
            filters.add(
                String.format(
                    Locale.US,
                    "aecho=%.2f:0.88:42|95|168:%.2f|%.2f|%.2f",
                    inGain, d1, d2, d3
                )
            )
        }

        // Master output volume
        if (fx.volumePct != 100) {
            val gain = (fx.volumePct / 100.0).coerceIn(0.50, 1.50)
            filters.add(String.format(Locale.US, "volume=%.2f", gain))
        }

        // Anti-clipping studio limiter
        if (fx.limiterEnabled) {
            filters.add("alimiter=limit=0.95:attack=5:release=50")
        }

        return filters.joinToString(",")
    }

    private fun runFfmpegHlsCapture(
        context: Context,
        jobId: String,
        url: String,
        snap: RequestSnapshot,
        httpProxyUrl: String?,
        outputFile: File,
        audioOnly: Boolean,
        onDetail: (String) -> Unit
    ) {
        val safeUrl = requireHttpUrl(url)
        val binDir = File(context.applicationInfo.nativeLibraryDir)
        val ffmpegBin = File(binDir, "libffmpeg.so")
        val baseDir = File(context.noBackupFilesDir, YoutubeDL.baseName)
        val packagesDir = File(baseDir, "packages")
        val ldLibPath = listOf(
            File(packagesDir, "ffmpeg/usr/lib").absolutePath,
            File(packagesDir, "python/usr/lib").absolutePath
        ).joinToString(":")

        val headerBlock = StringBuilder()
        snap.referer?.let { headerBlock.append("Referer: $it\r\n") }
        snap.origin()?.let { headerBlock.append("Origin: $it\r\n") }
        snap.cookie?.let { headerBlock.append("Cookie: $it\r\n") }
        val timeRegex = Regex("time=(\\d+):(\\d+):(\\d+)")

        fun attempt(withAdtsFix: Boolean): Pair<Int, String> {
            if (outputFile.exists()) outputFile.delete()
            val cmd = ArrayList<String>()
            cmd.add(ffmpegBin.absolutePath)
            // Keep 'data' for inline base64 AES-128 HLS keys, forbid 'file' on network input to block local file exfiltration
            cmd.addAll(listOf("-y", "-protocol_whitelist", "http,https,tcp,tls,crypto,data"))
            if (!httpProxyUrl.isNullOrBlank()) {
                cmd.addAll(listOf("-http_proxy", httpProxyUrl))
            }
            snap.userAgent?.let { cmd.addAll(listOf("-user_agent", it)) }
            if (headerBlock.isNotEmpty()) cmd.addAll(listOf("-headers", headerBlock.toString()))
            cmd.addAll(listOf("-i", safeUrl))
            if (audioOnly) cmd.add("-vn")
            cmd.addAll(listOf("-c", "copy"))
            if (withAdtsFix) cmd.addAll(listOf("-bsf:a", "aac_adtstoasc"))
            if (!audioOnly) cmd.addAll(listOf("-movflags", "+faststart"))
            cmd.add(outputFile.absolutePath)

            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            pb.environment().apply {
                this["LD_LIBRARY_PATH"] = ldLibPath
                this["TMPDIR"] = context.cacheDir.absolutePath
                if (!httpProxyUrl.isNullOrBlank()) {
                    this["http_proxy"] = httpProxyUrl
                    this["https_proxy"] = httpProxyUrl
                    this["HTTP_PROXY"] = httpProxyUrl
                    this["HTTPS_PROXY"] = httpProxyUrl
                    this["no_proxy"] = "127.0.0.1,localhost"
                }
            }
            val proc = pb.start()
            activeFfmpegProcesses[jobId] = proc
            val tail = StringBuilder()
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line: String? = reader.readLine()
                while (line != null) {
                    if (tail.length > 2000) tail.delete(0, 1000)
                    tail.append(line).append('\n')
                    timeRegex.find(line)?.let { m ->
                        val h = m.groupValues[1].toInt()
                        val mi = m.groupValues[2].toInt()
                        val s = m.groupValues[3].toInt()
                        onDetail(String.format(Locale.US, "%02d:%02d:%02d diunduh", h, mi, s))
                    }
                    line = reader.readLine()
                }
            }
            val code = proc.waitFor()
            activeFfmpegProcesses.remove(jobId)
            return Pair(code, tail.toString())
        }

        var result = attempt(withAdtsFix = true)
        if (cancelledJobs.contains(jobId)) throw InterruptedException("Unduhan dibatalkan.")
        if (result.first != 0 || !outputFile.exists() || outputFile.length() == 0L) {
            result = attempt(withAdtsFix = false)
        }
        if (cancelledJobs.contains(jobId)) throw InterruptedException("Unduhan dibatalkan.")
        if (result.first != 0 || !outputFile.exists() || outputFile.length() == 0L) {
            throw IllegalStateException("Stream HLS gagal (kode ${result.first}): ${result.second.takeLast(220).trim()}")
        }
    }

    private fun runFfmpegPipeline(
        context: Context,
        jobId: String,
        inputFile: File,
        outputFile: File,
        kind: DownloadMediaKind,
        targetExt: String,
        audioBitrateKbps: Int,
        applyFx: Boolean,
        fxState: FxState,
        durationSec: Int,
        onPercent: (Int) -> Unit
    ) {
        val binDir = File(context.applicationInfo.nativeLibraryDir)
        val ffmpegBin = File(binDir, "libffmpeg.so")
        val baseDir = File(context.noBackupFilesDir, YoutubeDL.baseName)
        val packagesDir = File(baseDir, "packages")
        val ldLibPath = listOf(
            File(packagesDir, "ffmpeg/usr/lib").absolutePath,
            File(packagesDir, "python/usr/lib").absolutePath
        ).joinToString(":")

        fun buildCmd(useFallbackCodecs: Boolean): ArrayList<String> {
            val cmd = ArrayList<String>()
            cmd.add(ffmpegBin.absolutePath)
            cmd.add("-y")
            cmd.add("-i")
            cmd.add(inputFile.absolutePath)

            val audioFilter = if (applyFx) buildAudioFilterGraph(fxState) else ""

            if (kind == DownloadMediaKind.AUDIO) {
                cmd.add("-vn")
                if (audioFilter.isNotEmpty()) {
                    cmd.add("-af")
                    cmd.add(audioFilter)
                }
                when (targetExt) {
                    "mp3" -> {
                        cmd.addAll(listOf("-c:a", "libmp3lame", "-b:a", "${audioBitrateKbps}k", "-ar", "44100"))
                    }
                    "m4a" -> {
                        cmd.addAll(listOf("-c:a", "aac", "-b:a", "192k", "-ar", "44100", "-movflags", "+faststart"))
                    }
                    "ogg" -> {
                        if (useFallbackCodecs) {
                            cmd.addAll(listOf("-c:a", "libopus", "-b:a", "160k", "-ar", "48000"))
                        } else {
                            cmd.addAll(listOf("-c:a", "libvorbis", "-b:a", "160k", "-ar", "44100"))
                        }
                    }
                    "wav" -> {
                        cmd.addAll(listOf("-c:a", "pcm_s16le", "-ar", "44100"))
                    }
                    "flac" -> {
                        cmd.addAll(listOf("-c:a", "flac", "-ar", "44100"))
                    }
                    else -> {
                        cmd.addAll(listOf("-c:a", "aac", "-b:a", "192k"))
                    }
                }
            } else {
                val tempoFactor = if (applyFx) {
                    if (!fxState.preservesPitch) fxState.effectiveRate().toDouble() else fxState.speed.toDouble()
                } else {
                    1.0
                }
                val tempoChanged = applyFx && abs(tempoFactor - 1.0) > 0.005

                val inputExtLow = inputFile.extension.lowercase(Locale.US)
                if (tempoChanged) {
                    cmd.add("-vf")
                    cmd.add(String.format(Locale.US, "setpts=PTS/%.4f", tempoFactor))
                    if (targetExt == "webm") {
                        if (useFallbackCodecs) {
                            cmd.addAll(listOf("-c:v", "libvpx-vp9", "-b:v", "1500k", "-deadline", "realtime", "-cpu-used", "8"))
                        } else {
                            cmd.addAll(listOf("-c:v", "libvpx", "-b:v", "1500k", "-deadline", "realtime", "-cpu-used", "6"))
                        }
                    } else if (useFallbackCodecs) {
                        cmd.addAll(listOf("-c:v", "mpeg4", "-q:v", "4", "-pix_fmt", "yuv420p"))
                    } else {
                        cmd.addAll(listOf("-c:v", "libx264", "-preset", "ultrafast", "-crf", "23", "-pix_fmt", "yuv420p"))
                    }
                } else {
                    // Fast zero-loss video stream copy when video speed is unchanged (re-encode on container fallback)
                    if (targetExt == "webm" && inputExtLow != "webm") {
                        if (useFallbackCodecs) {
                            cmd.addAll(listOf("-c:v", "libvpx-vp9", "-b:v", "1500k", "-deadline", "realtime", "-cpu-used", "8"))
                        } else {
                            cmd.addAll(listOf("-c:v", "libvpx", "-b:v", "1500k", "-deadline", "realtime", "-cpu-used", "6"))
                        }
                    } else if (useFallbackCodecs && (targetExt == "mp4" || targetExt == "mov")) {
                        cmd.addAll(listOf("-c:v", "mpeg4", "-q:v", "4", "-pix_fmt", "yuv420p"))
                    } else {
                        cmd.addAll(listOf("-c:v", "copy"))
                    }
                }

                if (audioFilter.isNotEmpty()) {
                    cmd.add("-af")
                    cmd.add(audioFilter)
                    if (targetExt == "webm") {
                        if (useFallbackCodecs) {
                            cmd.addAll(listOf("-c:a", "libopus", "-b:a", "160k"))
                        } else {
                            cmd.addAll(listOf("-c:a", "libvorbis", "-b:a", "160k"))
                        }
                    } else {
                        cmd.addAll(listOf("-c:a", "aac", "-b:a", "192k"))
                    }
                } else {
                    when (targetExt) {
                        "mov" -> cmd.addAll(listOf("-c:a", "aac", "-b:a", "192k"))
                        "mp4" -> {
                            // Transcode WebM/MKV audio (e.g. Opus) to AAC so stock Android players never mute MP4
                            if (useFallbackCodecs || inputExtLow == "webm" || inputExtLow == "mkv") {
                                cmd.addAll(listOf("-c:a", "aac", "-b:a", "192k"))
                            } else {
                                cmd.addAll(listOf("-c:a", "copy"))
                            }
                        }
                        "webm" -> {
                            if (useFallbackCodecs) {
                                cmd.addAll(listOf("-c:a", "libopus", "-b:a", "160k"))
                            } else {
                                cmd.addAll(listOf("-c:a", "libvorbis", "-b:a", "160k"))
                            }
                        }
                        else -> cmd.addAll(listOf("-c:a", "copy"))
                    }
                }

                if (targetExt == "mp4" || targetExt == "mov") {
                    cmd.addAll(listOf("-movflags", "+faststart"))
                }
            }

            cmd.add(outputFile.absolutePath)
            return cmd
        }

        val timeRegex = Regex("time=(\\d+):(\\d+):(\\d+(?:\\.\\d+)?)")
        val targetDuration = if (durationSec > 0) {
            val tempo = if (applyFx) {
                if (!fxState.preservesPitch) fxState.effectiveRate().toDouble() else fxState.speed.toDouble()
            } else 1.0
            (durationSec.toDouble() / tempo.coerceIn(0.45, 1.90)).coerceAtLeast(1.0)
        } else 0.0

        fun executeOnce(cmd: List<String>): Pair<Int, String> {
            if (outputFile.exists()) outputFile.delete()
            val pb = ProcessBuilder(cmd)
            pb.redirectErrorStream(true)
            pb.environment().apply {
                this["LD_LIBRARY_PATH"] = ldLibPath
                this["TMPDIR"] = context.cacheDir.absolutePath
            }
            val proc = pb.start()
            activeFfmpegProcesses[jobId] = proc
            val logTail = StringBuilder()

            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line: String? = reader.readLine()
                while (line != null) {
                    if (logTail.length > 2000) logTail.delete(0, 1000)
                    logTail.append(line).append('\n')
                    if (targetDuration > 0.0) {
                        val m = timeRegex.find(line)
                        if (m != null) {
                            val hh = m.groupValues[1].toDoubleOrNull() ?: 0.0
                            val mm = m.groupValues[2].toDoubleOrNull() ?: 0.0
                            val ss = m.groupValues[3].toDoubleOrNull() ?: 0.0
                            val curSec = hh * 3600.0 + mm * 60.0 + ss
                            val pct = ((curSec / targetDuration) * 100.0).toInt().coerceIn(0, 99)
                            onPercent(pct)
                        }
                    }
                    line = reader.readLine()
                }
            }
            val code = proc.waitFor()
            activeFfmpegProcesses.remove(jobId)
            return Pair(code, logTail.toString())
        }

        var (exitCode, fullLog) = executeOnce(buildCmd(useFallbackCodecs = false))
        if (cancelledJobs.contains(jobId)) {
            throw InterruptedException("Unduhan dibatalkan.")
        }
        // Auto-retry with universal built-in codecs if primary encoder or container stream-copy fails
        if (exitCode != 0 && (
                fullLog.contains("Unknown encoder", ignoreCase = true) ||
                fullLog.contains("Encoder", ignoreCase = true) ||
                fullLog.contains("Could not write header", ignoreCase = true) ||
                fullLog.contains("not currently supported", ignoreCase = true) ||
                fullLog.contains("Invalid data", ignoreCase = true)
            )
        ) {
            val retry = executeOnce(buildCmd(useFallbackCodecs = true))
            exitCode = retry.first
            fullLog = retry.second
        }

        if (cancelledJobs.contains(jobId)) {
            throw InterruptedException("Unduhan dibatalkan.")
        }
        if (exitCode != 0 || !outputFile.exists() || outputFile.length() == 0L) {
            val snippet = fullLog.takeLast(240).trim()
            throw IllegalStateException("Konversi FFmpeg gagal (kode $exitCode): $snippet")
        }
        onPercent(100)
    }
}
