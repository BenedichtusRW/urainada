package id.web.bened.urainada.fx

/**
 * Pro flavor factory: exposes the full embedded yt-dlp + FFmpeg downloader backend.
 */
object DownloaderBackendFactory {
    fun get(): MediaDownloaderBackend = ProMediaDownloader
}
