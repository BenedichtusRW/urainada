package id.web.bened.urainada.fx

import android.content.Context

/**
 * Lite flavor stub: zero downloader libraries bundled (~1 MB APK).
 */
object DownloaderBackendFactory {

    private val stub = object : MediaDownloaderBackend {
        override val isAvailable: Boolean = false

        override fun ensureInitialized(context: Context) = Unit

        override fun getEngineVersion(context: Context): String = "Lite (Tanpa Downloader)"

        override fun updateEngine(context: Context, nightly: Boolean): Pair<Boolean, String> =
            Pair(false, "Fitur unduh hanya tersedia di edisi UraiNada Pro.")

        override fun analyzeUrl(context: Context, url: String): MediaAnalysis {
            throw UnsupportedOperationException("Fitur unduh hanya tersedia di UraiNada Pro.")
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
            throw UnsupportedOperationException("Fitur unduh hanya tersedia di UraiNada Pro.")
        }

        override fun cancelJob(jobId: String) = Unit
    }

    fun get(): MediaDownloaderBackend = stub
}
