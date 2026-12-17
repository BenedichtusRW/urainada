package id.web.bened.urainada.fx

/**
 * Thread-safe bridge connecting MainActivity's WebView media playback state & controls
 * with FloatingFxService (Lock Screen MediaSession, 5-button Media Card, and auto-detect
 * disabled/enabled tempo controls in the Floating Overlay Panel).
 */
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
}

object BrowserMediaBridge {

    @Volatile
    var webMedia: ActiveWebMedia = ActiveWebMedia()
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

    fun dispatchCommand(cmd: WebMediaCommand) {
        commandHandler?.invoke(cmd)
    }

    fun setAppForeground(foreground: Boolean) {
        if (isAppForeground == foreground) return
        isAppForeground = foreground
        notifyListeners()
    }

    fun updateWebMedia(next: ActiveWebMedia) {
        webMedia = next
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
