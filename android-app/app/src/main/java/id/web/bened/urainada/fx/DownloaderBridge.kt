package id.web.bened.urainada.fx

import android.content.Context
import java.util.Locale
import kotlin.math.abs

enum class DownloadMediaKind {
    AUDIO,
    VIDEO
}

data class FormatOption(
    val id: String,
    val kind: DownloadMediaKind,
    val container: String,
    val qualityLabel: String,
    val detailLabel: String,
    val selector: String,
    val estimatedBytes: Long,
    val audioBitrateKbps: Int = 0,
    val videoHeight: Int = 0
)

data class MediaAnalysis(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Int,
    val extractor: String,
    val audioOptions: List<FormatOption>,
    val videoOptions: List<FormatOption>,
    val requestReferer: String? = null,
    val requestCookie: String? = null,
    val requestUserAgent: String? = null
)

data class DownloadRecord(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val fileName: String,
    val formatBadge: String,
    val fxSummary: String,
    val sizeBytes: Long,
    val savedPathLabel: String,
    val contentUri: String,
    val mimeType: String,
    val timestampMs: Long
)

interface MediaDownloaderBackend {
    val isAvailable: Boolean

    fun ensureInitialized(context: Context)

    fun getEngineVersion(context: Context): String

    fun updateEngine(context: Context, nightly: Boolean): Pair<Boolean, String>

    fun peekCachedAnalysis(url: String): MediaAnalysis? = null

    /** Browser session context (Referer / Cookie / User-Agent / page title) so non-YouTube sites accept the request. */
    fun setRequestContext(referer: String?, cookie: String?, userAgent: String?, pageTitle: String?) = Unit

    fun analyzeUrl(context: Context, url: String): MediaAnalysis

    fun downloadMedia(
        context: Context,
        analysis: MediaAnalysis,
        option: FormatOption,
        videoContainer: String,
        applyFx: Boolean,
        fxState: FxState,
        fxLabel: String,
        jobId: String,
        onProgress: (percent: Int, stage: String, detail: String) -> Unit
    ): DownloadRecord

    fun cancelJob(jobId: String)
}

object DownloadFormatUtils {

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "Ukuran menyesuaikan"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "~%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "~%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "~%.2f GB", gb)
    }

    fun formatExactBytes(bytes: Long): String {
        if (bytes <= 0L) return "-"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDuration(sec: Int): String {
        if (sec <= 0) return "--:--"
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    fun mimeTypeForExt(ext: String): String {
        return when (ext.lowercase(Locale.US)) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            else -> "application/octet-stream"
        }
    }

    fun sanitizeFileName(raw: String, maxLen: Int = 72): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val safe = if (cleaned.isEmpty()) "UraiNada_Media" else cleaned
        return if (safe.length > maxLen) safe.substring(0, maxLen).trim() else safe
    }

    fun describeFxShort(fx: FxState): String {
        val active = fx.copy(enabled = true, bypassed = false)
        if (!active.hasAnyFx()) return "Asli"

        val matched = FxCatalog.FX_PRESETS.firstOrNull {
            it.id != "normal" && FxCatalog.matchesFxPreset(active, it)
        }
        if (matched != null) return matched.label

        val parts = ArrayList<String>()
        val rate = active.effectiveRate()
        if (abs(rate - 1.0f) > 0.005f) {
            parts.add(String.format(Locale.US, "%.2fx", rate))
        }
        if (!active.preservesPitch) {
            val st = active.effectivePitchSemitones()
            if (abs(st) >= 0.1f) {
                parts.add(String.format(Locale.US, "%+.1fst", st))
            }
        } else if (abs(active.pitch) >= 0.1f) {
            parts.add(String.format(Locale.US, "%+.1fst", active.pitch))
        }
        if (active.reverbWet > 0) parts.add("Rev ${active.reverbWet}%")
        if (active.bass != 0) parts.add("Bass ${if (active.bass > 0) "+" else ""}${active.bass}dB")
        if (active.mid != 0) parts.add("Mid ${if (active.mid > 0) "+" else ""}${active.mid}dB")
        if (active.treble != 0) parts.add("Treb ${if (active.treble > 0) "+" else ""}${active.treble}dB")
        if (active.volumePct != 100) parts.add("Vol ${active.volumePct}%")
        return if (parts.isEmpty()) "Efek Kustom" else parts.take(3).joinToString(" · ")
    }

    fun extractFirstHttpUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = Regex("https?://[^\\s<>\"'\\)\\]]+", RegexOption.IGNORE_CASE).find(rawText)
        return match?.value?.trimEnd('.', ',', ';', '!', '?')
    }
}
