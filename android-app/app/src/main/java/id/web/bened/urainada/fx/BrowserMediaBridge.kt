package id.web.bened.urainada.fx

import java.net.URI
import java.util.Locale

/**
 * Thread-safe bridge connecting MainActivity's WebView media playback state,
 * active site context, and background controls with FloatingFxService & QuickSearchActivity.
 */
enum class ActiveSiteKind(
    val label: String,
    val notifHint: String,
    val supportsAutoPlay: Boolean
) {
    YT_MUSIC("YT Music", "Cari lagu di YT Music...", true),
    YOUTUBE("YouTube", "Cari di YouTube...", true),
    SOUNDCLOUD("SoundCloud", "Cari di SoundCloud...", true),
    TIKTOK("TikTok", "Cari di TikTok...", false),
    INSTAGRAM("Instagram", "Cari di Instagram...", false),
    WEB("Google / Web", "Cari di Google atau situs...", false);

    companion object {
        fun fromName(raw: String?): ActiveSiteKind =
            entries.firstOrNull { it.name == raw } ?: WEB
    }
}

data class ActiveWebMedia(
    val hasMedia: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val loopOne: Boolean = false,
    val pageUrl: String = "",
    val updatedAtMs: Long = 0L
)

sealed class WebMediaCommand {
    object Play : WebMediaCommand()
    object Pause : WebMediaCommand()
    object TogglePlayPause : WebMediaCommand()
    object Next : WebMediaCommand()
    object Previous : WebMediaCommand()
    object ToggleLoopOne : WebMediaCommand()
    data class SeekTo(val positionMs: Long) : WebMediaCommand()
    data class SearchInSite(
        val query: String,
        val site: ActiveSiteKind,
        val autoPlayTop: Boolean
    ) : WebMediaCommand()
}

object BrowserMediaBridge {

    @Volatile
    var webMedia: ActiveWebMedia = ActiveWebMedia()
        private set

    @Volatile
    var currentBrowserUrl: String = ""
        private set

    @Volatile
    var isAppForeground: Boolean = false
        private set

    @Volatile
    private var commandHandler: ((WebMediaCommand) -> Unit)? = null

    private val listeners = LinkedHashSet<(ActiveWebMedia) -> Unit>()

    @Synchronized
    fun addListener(listener: (ActiveWebMedia) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (ActiveWebMedia) -> Unit) {
        listeners.remove(listener)
    }

    @Synchronized
    fun setCommandHandler(handler: ((WebMediaCommand) -> Unit)?) {
        commandHandler = handler
    }

    fun hasCommandHandler(): Boolean = commandHandler != null

    fun dispatchCommand(cmd: WebMediaCommand): Boolean {
        val h = commandHandler ?: return false
        h.invoke(cmd)
        return true
    }

    fun setAppForeground(foreground: Boolean) {
        if (isAppForeground == foreground) return
        isAppForeground = foreground
        notifyListeners()
    }

    fun updateBrowserUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty() || clean == currentBrowserUrl) return
        val prevSite = detectActiveSite()
        currentBrowserUrl = clean
        val nextSite = detectActiveSite()
        if (prevSite != nextSite) {
            notifyListeners()
        }
    }

    private fun classifyUrlSite(url: String?): ActiveSiteKind {
        val host = runCatching { URI(url.orEmpty()).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        return when {
            host == "music.youtube.com" -> ActiveSiteKind.YT_MUSIC
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> ActiveSiteKind.YOUTUBE
            host == "soundcloud.com" || host.endsWith(".soundcloud.com") -> ActiveSiteKind.SOUNDCLOUD
            host == "tiktok.com" || host.endsWith(".tiktok.com") -> ActiveSiteKind.TIKTOK
            host == "instagram.com" || host.endsWith(".instagram.com") -> ActiveSiteKind.INSTAGRAM
            else -> ActiveSiteKind.WEB
        }
    }

    fun detectActiveSite(explicitUrl: String? = null): ActiveSiteKind {
        if (!explicitUrl.isNullOrBlank()) return classifyUrlSite(explicitUrl)
        // If a music tab is actively playing in background while another tab is on Google, prioritize the playing music site
        val media = webMedia
        if (media.isPlaying && media.pageUrl.isNotBlank()) {
            val playingSite = classifyUrlSite(media.pageUrl)
            if (playingSite != ActiveSiteKind.WEB) return playingSite
        }
        val candidate = currentBrowserUrl.takeIf { it.isNotBlank() } ?: media.pageUrl
        return classifyUrlSite(candidate)
    }

    fun updateWebMedia(next: ActiveWebMedia) {
        webMedia = next
        if (next.pageUrl.isNotBlank() && currentBrowserUrl.isBlank()) {
            currentBrowserUrl = next.pageUrl
        }
        notifyListeners()
    }

    fun clearWebMedia() {
        webMedia = ActiveWebMedia()
        notifyListeners()
    }

    /**
     * Auto-detect whether Tempo / Pitch / Slowed Reverb / Nightcore / Lo-Fi can operate:
     * - TRUE whenever UraiNada Browser is actively playing audio/video (foreground OR background)
     * - TRUE while user is inside UraiNada app preparing controls
     * - FALSE when user is in an external native app (Spotify, YouTube Play Store, TikTok, MP3 player)
     *   and UraiNada Browser is not playing (Android OS locks playback speed on third-party apps).
     */
    fun isTempoControlAvailable(inFloatingOverlay: Boolean): Boolean {
        if (!inFloatingOverlay) return true
        return webMedia.isPlaying || isAppForeground
    }

    private fun notifyListeners() {
        val snap = webMedia
        val copy = synchronized(this) { listeners.toList() }
        for (cb in copy) {
            cb(snap)
        }
    }
}
