package id.web.bened.urainada.fx

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.URI
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Foreground mediaPlayback service powering:
 * 1) Native Android global/session Audio DSP (EQ, Bass Boost, Virtualizer 3D, Limiter)
 * 2) Native Lock Screen & Shade 5-button Media Card (Thumbnail, Title, Channel, Seekbar, Efek, Prev/Play/Next, Repeat 1)
 * 3) Optional Quick Search Notification Bar (hidden on Lock Screen via VISIBILITY_SECRET, 1-tap direct open into Search)
 * 4) Modern Floating Bubble & Panel: Tap Outside to Minimize, Drag-to-Trash (x) Dismiss, 3s Auto-Fade, & Auto-Detect Mode
 */
class FloatingFxService : Service() {

    companion object {
        const val ACTION_START_OVERLAY = "id.web.bened.urainada.fx.START_OVERLAY"
        const val ACTION_START_AUDIO_ONLY = "id.web.bened.urainada.fx.START_AUDIO_ONLY"
        const val ACTION_HIDE_OVERLAY = "id.web.bened.urainada.fx.HIDE_OVERLAY"
        const val ACTION_STOP_ALL = "id.web.bened.urainada.fx.STOP_ALL"
        const val ACTION_MEDIA_TOGGLE_FX = "id.web.bened.urainada.fx.MEDIA_TOGGLE_FX"
        const val ACTION_MEDIA_PREV = "id.web.bened.urainada.fx.MEDIA_PREV"
        const val ACTION_MEDIA_PLAY_PAUSE = "id.web.bened.urainada.fx.MEDIA_PLAY_PAUSE"
        const val ACTION_MEDIA_NEXT = "id.web.bened.urainada.fx.MEDIA_NEXT"
        const val ACTION_MEDIA_TOGGLE_LOOP = "id.web.bened.urainada.fx.MEDIA_TOGGLE_LOOP"
        const val ACTION_HIDE_QUICK_SEARCH = "id.web.bened.urainada.fx.HIDE_QUICK_SEARCH"

        private const val CUSTOM_ACTION_TOGGLE_FX = "custom_toggle_fx"
        private const val CUSTOM_ACTION_TOGGLE_LOOP = "custom_toggle_loop"

        private const val CHANNEL_MEDIA_ID = "urainada_media_v2"
        private const val CHANNEL_SEARCH_ID = "urainada_quick_search_v1"
        private const val NOTIF_ID = 9101
        private const val SEARCH_NOTIF_ID = 9102
        private const val BUBBLE_IDLE_FADE_MS = 3000L
        private const val MAX_ARTWORK_BYTES = 2 * 1024 * 1024

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        @Volatile
        var isBubbleVisible: Boolean = false
            private set

        private val runningListeners = LinkedHashSet<() -> Unit>()

        fun addServiceStateListener(cb: () -> Unit) {
            runningListeners.add(cb)
        }

        fun removeServiceStateListener(cb: () -> Unit) {
            runningListeners.remove(cb)
        }

        private fun notifyServiceState() {
            val copy = runningListeners.toList()
            for (cb in copy) cb()
        }

        fun startWithBubble(context: Context) {
            val intent = Intent(context, FloatingFxService::class.java).apply {
                action = ACTION_START_OVERLAY
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun startAudioKeepAlive(context: Context) {
            // Avoid redundant startForegroundService calls on already-running service (prevents Android 12-15 5s FGS timer exception)
            if (isServiceRunning) return
            val intent = Intent(context, FloatingFxService::class.java).apply {
                action = ACTION_START_AUDIO_ONLY
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stopAll(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context, FloatingFxService::class.java).apply {
                action = ACTION_STOP_ALL
            }
            runCatching { context.startService(intent) }
        }
    }

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var dismissTargetView: View? = null
    private var dismissTargetParams: WindowManager.LayoutParams? = null
    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelScrollView: ScrollView? = null
    private var panelBinder: FxPanelBinder? = null
    private var panelPowerBtn: TextView? = null
    private var panelStatusTv: TextView? = null
    private var panelOpenAppBtn: TextView? = null
    private var bubbleStatusDot: View? = null

    private var mediaSession: MediaSessionCompat? = null
    private val artworkExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var cachedArtworkUrl: String = ""

    @Volatile
    private var cachedRawArtworkBitmap: Bitmap? = null

    @Volatile
    private var cachedArtworkBitmap: Bitmap? = null

    @Volatile
    private var cachedArtworkPalette: PaletteTheme? = null

    @Volatile
    private var artworkVersion: Int = 0

    private var lastMetadataSignature: String? = null
    private var lastMediaNotifSignature: String? = null
    private var lastQuickSearchSignature: String? = null

    private val sessionReceiver = AudioSessionReceiver()
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY &&
                BrowserMediaBridge.webMedia.isPlaying
            ) {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Pause)
            }
        }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private var noisyReceiverRegistered = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val releaseWakeLockRunnable = Runnable {
        if (!stopping) {
            val curMedia = BrowserMediaBridge.webMedia
            val curState = FxRepository.getState()
            if (!curMedia.isPlaying && !(curState.enabled && curState.hasAnyFx())) {
                releaseWakeLock()
            }
        }
    }

    @Volatile
    private var stopping = false

    private val fadeBubbleRunnable = Runnable {
        bubbleView?.animate()?.alpha(0.55f)?.setDuration(260L)?.start()
    }

    private val stateListener: (FxState) -> Unit = { state ->
        if (!stopping) {
            AudioDspManager.applyState(state)
            syncWakeLock(state, BrowserMediaBridge.webMedia)
            mainHandler.post {
                if (!stopping) {
                    val rawBmp = cachedRawArtworkBitmap
                    if (rawBmp != null && cachedArtworkPalette != state.palette) {
                        cachedArtworkBitmap = stampWatermarkOnSquareArtwork(rawBmp, state.palette)
                        cachedArtworkPalette = state.palette
                        artworkVersion++
                    }
                    updateOverlayVisuals(state)
                    syncNotifications(state, BrowserMediaBridge.webMedia)
                }
            }
        }
    }

    private val mediaListener: (ActiveWebMedia) -> Unit = { media ->
        if (!stopping) {
            maybeLoadArtwork(media.artworkUrl)
            syncWakeLock(FxRepository.getState(), media)
            mainHandler.post {
                if (!stopping) {
                    val st = FxRepository.getState()
                    updateOverlayVisuals(st)
                    syncNotifications(st, media)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        FxRepository.init(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        setupMediaSession()
        createNotificationChannels()
        startAsForeground(FxRepository.getState(), BrowserMediaBridge.webMedia)

        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            }
            ContextCompat.registerReceiver(
                this,
                sessionReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }

        if (!noisyReceiverRegistered) {
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    noisyReceiver,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                noisyReceiverRegistered = true
            }
        }

        AudioDspManager.start(FxRepository.getState())
        syncWakeLock(FxRepository.getState(), BrowserMediaBridge.webMedia)
        FxRepository.addListener(stateListener)
        BrowserMediaBridge.addListener(mediaListener)
        maybeLoadArtwork(BrowserMediaBridge.webMedia.artworkUrl)
        syncQuickSearchNotification(FxRepository.getState())
        isServiceRunning = true
        notifyServiceState()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hideDismissTarget()
        reclampOverlaysForCurrentScreen()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALL -> {
                stopping = true
                removeOverlayViews()
                cancelQuickSearchNotification()
                mediaSession?.isActive = false
                AudioDspManager.stopAll()
                FxRepository.update(this) { it.copy(enabled = false, bypassed = false) }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_HIDE_OVERLAY -> {
                removeOverlayViews()
            }
            ACTION_START_OVERLAY -> {
                if (Settings.canDrawOverlays(this)) {
                    showBubble()
                }
            }
            ACTION_MEDIA_TOGGLE_FX -> {
                FxRepository.update(this) { cur ->
                    if (!cur.hasAnyFx()) cur.copy(enabled = false, bypassed = false)
                    else cur.copy(enabled = !cur.enabled, bypassed = false)
                }
            }
            ACTION_MEDIA_PREV -> {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Previous)
            }
            ACTION_MEDIA_PLAY_PAUSE -> {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.TogglePlayPause)
            }
            ACTION_MEDIA_NEXT -> {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Next)
            }
            ACTION_MEDIA_TOGGLE_LOOP -> {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.ToggleLoopOne)
            }
            ACTION_HIDE_QUICK_SEARCH -> {
                FxRepository.update(this) { it.copy(quickSearchNotif = false) }
                cancelQuickSearchNotification()
            }
            ACTION_START_AUDIO_ONLY, null -> {
                // Keep foreground media session & background playback alive
            }
        }
        val st = FxRepository.getState()
        AudioDspManager.applyState(st)
        // Always satisfy Android 12-15 5-second startForegroundService contract on every onStartCommand invocation
        runCatching { startAsForeground(st, BrowserMediaBridge.webMedia) }
        syncQuickSearchNotification(st)
        notifyServiceState()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val st = FxRepository.getState()
        val keepAliveForExternal = isBubbleVisible || (st.enabled && st.hasAnyFx())
        if (!keepAliveForExternal) {
            stopping = true
            removeOverlayViews()
            cancelQuickSearchNotification()
            mediaSession?.isActive = false
            releaseWakeLock()
            AudioDspManager.stopAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            // MainActivity & its WebViews were swiped away: clear stale web track so no dead Lock Screen card remains
            BrowserMediaBridge.clearWebMedia()
            syncNotifications(st, BrowserMediaBridge.webMedia, forceMediaNotif = true)
        }
    }

    override fun onDestroy() {
        stopping = true
        mainHandler.removeCallbacks(fadeBubbleRunnable)
        mainHandler.removeCallbacks(releaseWakeLockRunnable)
        FxRepository.removeListener(stateListener)
        BrowserMediaBridge.removeListener(mediaListener)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(sessionReceiver) }
            receiverRegistered = false
        }
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(noisyReceiver) }
            noisyReceiverRegistered = false
        }
        removeOverlayViews()
        cancelQuickSearchNotification()
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        artworkExecutor.shutdownNow()
        releaseWakeLock()
        AudioDspManager.stopAll()
        isServiceRunning = false
        isBubbleVisible = false
        notifyServiceState()
        super.onDestroy()
    }

    private fun setupMediaSession() {
        val session = MediaSessionCompat(this, "UraiNadaMediaSession")
        session.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Play)
            }

            override fun onPause() {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Pause)
            }

            override fun onStop() {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Pause)
            }

            override fun onSkipToNext() {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Next)
            }

            override fun onSkipToPrevious() {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.Previous)
            }

            override fun onSeekTo(pos: Long) {
                BrowserMediaBridge.dispatchCommand(WebMediaCommand.SeekTo(pos))
            }

            override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
                when (action) {
                    CUSTOM_ACTION_TOGGLE_FX -> {
                        FxRepository.update(this@FloatingFxService) { cur ->
                            if (!cur.hasAnyFx()) cur.copy(enabled = false, bypassed = false)
                            else cur.copy(enabled = !cur.enabled, bypassed = false)
                        }
                    }
                    CUSTOM_ACTION_TOGGLE_LOOP -> {
                        BrowserMediaBridge.dispatchCommand(WebMediaCommand.ToggleLoopOne)
                    }
                }
            }
        })
        mediaSession = session
    }

    /**
     * Center-crops artwork to a crisp 480x480 1:1 square so Android's Media Card never clips corners,
     * then stamps a subtle translucent 'ben_dev' pill cleanly in the top-right corner (Opsi A — diagonal
     * opposite of Android's bottom-left app badge).
     */
    private fun stampWatermarkOnSquareArtwork(src: Bitmap, pal: PaletteTheme): Bitmap {
        val targetSize = 480
        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        // 1. Center-crop source bitmap into 1:1 square
        val sw = src.width
        val sh = src.height
        val cropSide = minOf(sw, sh).coerceAtLeast(1)
        val left = ((sw - cropSide) / 2).coerceAtLeast(0)
        val top = ((sh - cropSide) / 2).coerceAtLeast(0)
        val srcRect = Rect(left, top, left + cropSide, top + cropSide)
        val dstRect = Rect(0, 0, targetSize, targetSize)
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, srcRect, dstRect, bmpPaint)

        // 2. Draw sleek top-right 'ben_dev' micro-tag pill
        val wmText = "ben_dev"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.accentTextColor
            textSize = targetSize * 0.082f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val textW = textPaint.measureText(wmText)
        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent

        val padX = targetSize * 0.036f
        val padY = targetSize * 0.018f
        val marginRight = targetSize * 0.052f
        val marginTop = targetSize * 0.055f

        val pillW = textW + padX * 2f
        val pillH = textH + padY * 2f
        val pillLeft = targetSize - marginRight - pillW
        val pillTop = marginTop
        val pillRect = RectF(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        val radius = pillH * 0.42f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(198, 14, 15, 20)
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(
                185,
                Color.red(pal.accentColor),
                Color.green(pal.accentColor),
                Color.blue(pal.accentColor)
            )
            style = Paint.Style.STROKE
            strokeWidth = targetSize * 0.010f
        }
        canvas.drawRoundRect(pillRect, radius, radius, fillPaint)
        canvas.drawRoundRect(pillRect, radius, radius, strokePaint)

        val textX = pillLeft + padX
        val textY = pillTop + padY - fm.ascent
        canvas.drawText(wmText, textX, textY, textPaint)
        return out
    }

    private fun isSafePublicArtworkUrl(urlStr: String): Boolean {
        if (!urlStr.startsWith("https://", ignoreCase = true) && !urlStr.startsWith("http://", ignoreCase = true)) {
            return false
        }
        val host = runCatching { URI(urlStr).host?.trim()?.lowercase(Locale.US) }.getOrNull().orEmpty()
        if (host.isEmpty() || host == "localhost" || host.endsWith(".local")) return false
        val addrs = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return false
        if (addrs.isEmpty()) return false
        for (addr in addrs) {
            if (addr.isLoopbackAddress ||
                addr.isSiteLocalAddress ||
                addr.isLinkLocalAddress ||
                addr.isAnyLocalAddress ||
                addr.isMulticastAddress
            ) {
                return false
            }
            val raw = addr.address
            // Block IPv6 Unique Local Addresses (fc00::/7)
            if (raw != null && raw.size == 16 && ((raw[0].toInt() and 0xFE) == 0xFC)) {
                return false
            }
        }
        return true
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int = MAX_ARTWORK_BYTES): ByteArray? {
        val out = ByteArrayOutputStream(32 * 1024)
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun maybeLoadArtwork(url: String) {
        val clean = url.trim()
        if (clean == cachedArtworkUrl) return
        cachedArtworkUrl = clean
        if (clean.isEmpty()) {
            if (cachedArtworkBitmap != null || cachedRawArtworkBitmap != null) {
                cachedRawArtworkBitmap = null
                cachedArtworkBitmap = null
                cachedArtworkPalette = null
                artworkVersion++
            }
            return
        }
        // Clear old song artwork immediately so previous track thumbnail never lingers on a new song
        if (cachedArtworkBitmap != null || cachedRawArtworkBitmap != null) {
            cachedRawArtworkBitmap = null
            cachedArtworkBitmap = null
            cachedArtworkPalette = null
            artworkVersion++
        }
        artworkExecutor.execute {
            val bmp = runCatching {
                if (!isSafePublicArtworkUrl(clean)) return@runCatching null
                val conn = NetworkBypassManager.openProxiedConnection(
                    urlStr = clean,
                    connectTimeoutMs = 5_000,
                    readTimeoutMs = 6_000
                )
                conn.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val len = conn.contentLengthLong
                    if (len > MAX_ARTWORK_BYTES) return@runCatching null
                    val raw = conn.inputStream.use { readBoundedBytes(it, MAX_ARTWORK_BYTES) }
                        ?: return@runCatching null
                    if (raw.isEmpty()) return@runCatching null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 640) {
                        sample *= 2
                    }
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
                } finally {
                    runCatching { conn.disconnect() }
                }
            }.getOrNull()

            if (bmp != null && clean == cachedArtworkUrl && !stopping) {
                val pal = FxRepository.getState().palette
                val decorated = runCatching { stampWatermarkOnSquareArtwork(bmp, pal) }.getOrElse { bmp }
                cachedRawArtworkBitmap = bmp
                cachedArtworkBitmap = decorated
                cachedArtworkPalette = pal
                artworkVersion++
                mainHandler.post {
                    if (!stopping) {
                        syncNotifications(FxRepository.getState(), BrowserMediaBridge.webMedia, forceMediaNotif = true)
                    }
                }
            }
        }
    }

    private fun screenMetrics(): DisplayMetrics = resources.displayMetrics

    private fun syncWakeLock(state: FxState, media: ActiveWebMedia = BrowserMediaBridge.webMedia) {
        mainHandler.removeCallbacks(releaseWakeLockRunnable)
        val activelyNeeded = state.backgroundPlay && (
            media.isPlaying ||
                (state.enabled && state.hasAnyFx())
            )
        if (activelyNeeded) {
            acquireWakeLock()
        } else if (state.backgroundPlay && media.hasMedia) {
            // Keep CPU awake briefly (25s) during track transition / auto-next, then release cleanly to save battery
            acquireWakeLock()
            mainHandler.postDelayed(releaseWakeLockRunnable, 25_000L)
        } else {
            releaseWakeLock()
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "UraiNadaFX::BackgroundAudioLock"
                ).apply { setReferenceCounted(false) }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val mediaChannel = NotificationChannel(
                CHANNEL_MEDIA_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(false)
            }
            val searchChannel = NotificationChannel(
                CHANNEL_SEARCH_ID,
                getString(R.string.notif_search_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_search_channel_desc)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
            }
            mgr.createNotificationChannel(mediaChannel)
            mgr.createNotificationChannel(searchChannel)
        }
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        return PendingIntent.getService(
            this,
            reqCode,
            Intent(this, FloatingFxService::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateMediaSessionState(state: FxState, media: ActiveWebMedia) {
        val session = mediaSession ?: return
        if (!media.hasMedia) {
            lastMetadataSignature = null
            session.isActive = false
            return
        }

        val appName = getString(R.string.app_name)
        val title = media.title.ifBlank { appName }
        val artist = media.artist.ifBlank { appName }
        // Only send MediaMetadataCompat (including 480x480 cover bitmap) over Binder when track or artwork changes!
        val metaSig = "$title|$artist|${media.durationMs}|$artworkVersion"
        if (metaSig != lastMetadataSignature) {
            lastMetadataSignature = metaSig
            val metaBuilder = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            if (media.durationMs > 0L) {
                metaBuilder.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, media.durationMs)
            }
            cachedArtworkBitmap?.let { bmp ->
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
                metaBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, bmp)
            }
            session.setMetadata(metaBuilder.build())
        }

        val pbState = if (media.isPlaying) {
            PlaybackStateCompat.STATE_PLAYING
        } else {
            PlaybackStateCompat.STATE_PAUSED
        }
        val speed = if (media.isPlaying) state.effectiveRate() else 0f
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SEEK_TO

        val fxOn = state.enabled && state.hasAnyFx()
        val fxAction = PlaybackStateCompat.CustomAction.Builder(
            CUSTOM_ACTION_TOGGLE_FX,
            if (fxOn) "Efek ON" else "Efek Mati",
            if (fxOn) R.drawable.ic_media_fx_on else R.drawable.ic_media_fx_off
        ).build()

        val loopAction = PlaybackStateCompat.CustomAction.Builder(
            CUSTOM_ACTION_TOGGLE_LOOP,
            if (media.loopOne) "Ulang 1 Aktif" else "Ulang 1 Lagu",
            if (media.loopOne) R.drawable.ic_media_repeat_one else R.drawable.ic_media_repeat
        ).build()

        val playbackState = PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(pbState, media.positionMs.coerceAtLeast(0L), speed)
            .addCustomAction(fxAction)
            .addCustomAction(loopAction)
            .build()

        session.setPlaybackState(playbackState)
        session.isActive = true
    }

    private fun buildNotification(state: FxState, media: ActiveWebMedia): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_BROWSER, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val appName = getString(R.string.app_name)

        val fxOn = state.enabled && state.hasAnyFx()
        val session = mediaSession
        // Rich Lock Screen + Notification Shade 5-Button Media Card when Browser media is active
        if (media.hasMedia && session != null) {
            val title = media.title.ifBlank { appName }
            val artist = media.artist.ifBlank { appName }
            val builder = NotificationCompat.Builder(this, CHANNEL_MEDIA_ID)
                .setSmallIcon(R.drawable.ic_stat_urainada)
                .setContentTitle(title)
                .setContentText(artist)
                .setContentIntent(openIntent)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(media.isPlaying)
                .setSilent(true)
                .addAction(
                    if (fxOn) R.drawable.ic_media_fx_on else R.drawable.ic_media_fx_off,
                    if (fxOn) "Efek ON" else "Efek Mati",
                    servicePendingIntent(ACTION_MEDIA_TOGGLE_FX, 11)
                )
                .addAction(
                    R.drawable.ic_media_prev,
                    "Sebelumnya",
                    servicePendingIntent(ACTION_MEDIA_PREV, 12)
                )
                .addAction(
                    if (media.isPlaying) R.drawable.ic_media_pause else R.drawable.ic_media_play,
                    if (media.isPlaying) "Jeda" else "Putar",
                    servicePendingIntent(ACTION_MEDIA_PLAY_PAUSE, 13)
                )
                .addAction(
                    R.drawable.ic_media_next,
                    "Berikutnya",
                    servicePendingIntent(ACTION_MEDIA_NEXT, 14)
                )
                .addAction(
                    if (media.loopOne) R.drawable.ic_media_repeat_one else R.drawable.ic_media_repeat,
                    if (media.loopOne) "Ulang 1 Aktif" else "Ulang 1 Lagu",
                    servicePendingIntent(ACTION_MEDIA_TOGGLE_LOOP, 15)
                )
                .setStyle(
                    MediaNotificationCompat.MediaStyle()
                        .setMediaSession(session.sessionToken)
                        .setShowActionsInCompactView(1, 2, 3)
                )
            cachedArtworkBitmap?.let { builder.setLargeIcon(it) }
            return builder.build()
        }

        // Clean minimal 1-line standby notification (no developer DSP jargon)
        val standbyTitle = if (fxOn) "$appName Aktif" else "$appName Siap"
        val standbySub = if (isBubbleVisible) "Jendela mengambang aktif" else "Ketuk untuk buka"
        return NotificationCompat.Builder(this, CHANNEL_MEDIA_ID)
            .setSmallIcon(R.drawable.ic_stat_urainada)
            .setContentTitle(standbyTitle)
            .setContentText(standbySub)
            .setContentIntent(openIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Matikan", servicePendingIntent(ACTION_STOP_ALL, 2))
            .build()
    }

    private fun startAsForeground(state: FxState, media: ActiveWebMedia) {
        updateMediaSessionState(state, media)
        lastMediaNotifSignature = mediaNotifSignature(state, media)
        val notif = buildNotification(state, media)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun mediaNotifSignature(state: FxState, media: ActiveWebMedia): String {
        val fxOn = state.enabled && state.hasAnyFx()
        return "${media.hasMedia}|${media.isPlaying}|${media.title}|${media.artist}|$artworkVersion|${media.loopOne}|$fxOn|$isBubbleVisible"
    }

    private fun syncNotifications(state: FxState, media: ActiveWebMedia, forceMediaNotif: Boolean = false) {
        updateMediaSessionState(state, media)
        val sig = mediaNotifSignature(state, media)
        if (forceMediaNotif || sig != lastMediaNotifSignature) {
            lastMediaNotifSignature = sig
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.notify(NOTIF_ID, buildNotification(state, media))
        }
        syncQuickSearchNotification(state)
    }

    private fun syncQuickSearchNotification(state: FxState, force: Boolean = false) {
        if (!state.quickSearchNotif || !NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            cancelQuickSearchNotification()
            return
        }

        val activeSite = BrowserMediaBridge.detectActiveSite()
        val searchSig = "on|${activeSite.name}"
        if (!force && searchSig == lastQuickSearchSignature) return
        lastQuickSearchSignature = searchSig

        // Launches lightweight translucent floating search bar over current app (0% SystemUI crash!)
        val openSearchPi = PendingIntent.getActivity(
            this,
            21,
            Intent(this, QuickSearchActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hidePi = servicePendingIntent(ACTION_HIDE_QUICK_SEARCH, 22)

        val remoteViews = RemoteViews(packageName, R.layout.notif_quick_search).apply {
            setTextViewText(R.id.notifSearchHint, activeSite.notifHint)
            setOnClickPendingIntent(R.id.notifSearchRoot, openSearchPi)
            setOnClickPendingIntent(R.id.notifSearchBox, openSearchPi)
            setOnClickPendingIntent(R.id.notifSearchClose, hidePi)
        }

        // Sleek 1-row GoTube-style search bar (no DecoratedCustomViewStyle header, no RemoteInput crash on XOS/Android 14-15)
        val searchNotif = NotificationCompat.Builder(this, CHANNEL_SEARCH_ID)
            .setSmallIcon(R.drawable.ic_stat_urainada)
            .setCustomContentView(remoteViews)
            .setCustomBigContentView(remoteViews)
            .setContentIntent(openSearchPi)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET) // Hidden on Lock Screen!
            .setOngoing(true)
            .setSilent(true)
            .build()

        runCatching {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.notify(SEARCH_NOTIF_ID, searchNotif)
        }
    }

    private fun cancelQuickSearchNotification() {
        lastQuickSearchSignature = null
        runCatching {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.cancel(SEARCH_NOTIF_ID)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun scheduleBubbleAutoFade() {
        mainHandler.removeCallbacks(fadeBubbleRunnable)
        bubbleView?.animate()?.cancel()
        bubbleView?.alpha = 1.0f
        mainHandler.postDelayed(fadeBubbleRunnable, BUBBLE_IDLE_FADE_MS)
    }

    private fun showDismissTarget() {
        val wm = windowManager ?: return
        if (dismissTargetView != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_dismiss_target, null)
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(200, 32, 18, 22))
            setStroke(dp(2), Color.parseColor("#F87171"))
        }
        val size = dp(56)
        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(40)
        }
        runCatching {
            wm.addView(view, params)
            dismissTargetView = view
            dismissTargetParams = params
            view.alpha = 0f
            view.scaleX = 0.7f
            view.scaleY = 0.7f
            view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150L).start()
        }
    }

    private fun updateDismissTargetHover(hovering: Boolean) {
        val v = dismissTargetView ?: return
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (hovering) Color.parseColor("#DC2626") else Color.argb(200, 32, 18, 22))
            setStroke(dp(2), if (hovering) Color.WHITE else Color.parseColor("#F87171"))
        }
        val scale = if (hovering) 1.18f else 1.0f
        v.animate().scaleX(scale).scaleY(scale).setDuration(110L).start()
    }

    private fun hideDismissTarget() {
        val wm = windowManager
        dismissTargetView?.let { runCatching { wm?.removeView(it) } }
        dismissTargetView = null
        dismissTargetParams = null
    }

    private fun isBubbleOverDismissTarget(bubbleX: Int, bubbleY: Int, bubbleSize: Int, dm: DisplayMetrics): Boolean {
        val bView = bubbleView
        val dView = dismissTargetView
        if (bView != null && dView != null && bView.width > 0 && dView.width > 0) {
            val bLoc = IntArray(2)
            val dLoc = IntArray(2)
            bView.getLocationOnScreen(bLoc)
            dView.getLocationOnScreen(dLoc)
            val bCx = bLoc[0] + bView.width / 2f
            val bCy = bLoc[1] + bView.height / 2f
            val dCx = dLoc[0] + dView.width / 2f
            val dCy = dLoc[1] + dView.height / 2f
            return hypot((bCx - dCx).toDouble(), (bCy - dCy).toDouble()) <= dp(64)
        }
        val bCx = bubbleX + bubbleSize / 2f
        val bCy = bubbleY + bubbleSize / 2f
        val targetCx = dm.widthPixels / 2f
        val targetCy = dm.heightPixels - dp(40) - dp(28)
        return hypot((bCx - targetCx).toDouble(), (bCy - targetCy).toDouble()) <= dp(62)
    }

    private fun showBubble() {
        val wm = windowManager ?: return
        if (bubbleView != null) {
            bubbleView?.visibility = if (panelView == null) View.VISIBLE else View.GONE
            isBubbleVisible = true
            reclampOverlaysForCurrentScreen()
            if (panelView == null) scheduleBubbleAutoFade()
            notifyServiceState()
            return
        }

        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_bubble, null)
        bubbleStatusDot = view.findViewById(R.id.bubbleStatusDot)

        val dm = screenMetrics()
        val bubbleSize = dp(52)
        val params = WindowManager.LayoutParams(
            bubbleSize,
            bubbleSize,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - bubbleSize - dp(12)
            y = (dm.heightPixels * 0.34f).toInt().coerceIn(
                dp(24),
                (dm.heightPixels - bubbleSize - dp(32)).coerceAtLeast(dp(24))
            )
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var wasOverDismiss = false

        view.setOnTouchListener { _, event ->
            val curDm = screenMetrics()
            val maxX = (curDm.widthPixels - bubbleSize).coerceAtLeast(0)
            val maxY = (curDm.heightPixels - bubbleSize - dp(24)).coerceAtLeast(dp(20))
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    mainHandler.removeCallbacks(fadeBubbleRunnable)
                    view.animate().cancel()
                    view.alpha = 1.0f
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    wasOverDismiss = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > dp(6) || abs(dy) > dp(6))) {
                        moved = true
                        showDismissTarget()
                    }
                    params.x = (startX + dx).coerceIn(0, maxX)
                    params.y = (startY + dy).coerceIn(dp(16), maxY)
                    runCatching { wm.updateViewLayout(view, params) }
                    if (moved) {
                        val over = isBubbleOverDismissTarget(params.x, params.y, bubbleSize, curDm)
                        if (over != wasOverDismiss) {
                            wasOverDismiss = over
                            updateDismissTargetHover(over)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dropDismiss = moved && isBubbleOverDismissTarget(params.x, params.y, bubbleSize, curDm)
                    hideDismissTarget()
                    if (dropDismiss) {
                        removeOverlayViews()
                        syncNotifications(FxRepository.getState(), BrowserMediaBridge.webMedia)
                    } else if (!moved) {
                        toggleExpandedPanel()
                    } else {
                        val mid = curDm.widthPixels / 2
                        params.x = if (params.x + bubbleSize / 2 < mid) dp(10) else (maxX - dp(10)).coerceAtLeast(0)
                        runCatching { wm.updateViewLayout(view, params) }
                        scheduleBubbleAutoFade()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(view, params)
            bubbleView = view
            bubbleParams = params
            isBubbleVisible = true
            updateOverlayVisuals(FxRepository.getState())
            scheduleBubbleAutoFade()
            syncNotifications(FxRepository.getState(), BrowserMediaBridge.webMedia)
            notifyServiceState()
        }
    }

    private fun toggleExpandedPanel() {
        if (panelView != null) {
            collapsePanel()
        } else {
            showExpandedPanel()
        }
    }

    private fun applyPanelDimensions(params: WindowManager.LayoutParams) {
        val dm = screenMetrics()
        val isLand = dm.widthPixels > dm.heightPixels
        val targetWidth = if (isLand) {
            minOf(dp(580), dm.widthPixels - dp(28))
        } else {
            minOf(dp(336), dm.widthPixels - dp(20))
        }
        val scrollHeight = if (isLand) {
            (dm.heightPixels - dp(136)).coerceIn(dp(118), dp(210))
        } else {
            (dm.heightPixels * 0.60f).toInt().coerceIn(dp(220), dp(410))
        }

        params.width = targetWidth
        params.y = if (isLand) dp(6) else dp(44)
        params.x = 0

        panelScrollView?.let { sv ->
            val lp = sv.layoutParams
            lp.height = scrollHeight
            sv.layoutParams = lp
        }
        panelBinder?.setLandscapeLayout(isLand)
    }

    private fun reclampOverlaysForCurrentScreen() {
        val wm = windowManager ?: return
        val dm = screenMetrics()
        val bubbleSize = dp(52)

        val bView = bubbleView
        val bParams = bubbleParams
        if (bView != null && bParams != null) {
            val maxX = (dm.widthPixels - bubbleSize).coerceAtLeast(0)
            val maxY = (dm.heightPixels - bubbleSize - dp(24)).coerceAtLeast(dp(16))
            val onLeft = bParams.x + bubbleSize / 2 < dm.widthPixels / 2
            bParams.x = if (onLeft) dp(10) else (maxX - dp(10)).coerceAtLeast(0)
            bParams.y = bParams.y.coerceIn(dp(16), maxY)
            runCatching { wm.updateViewLayout(bView, bParams) }
        }

        val pView = panelView
        val pParams = panelParams
        if (pView != null && pParams != null) {
            applyPanelDimensions(pParams)
            runCatching { wm.updateViewLayout(pView, pParams) }
        }
    }

    private fun showExpandedPanel() {
        val wm = windowManager ?: return
        if (panelView != null) return

        mainHandler.removeCallbacks(fadeBubbleRunnable)
        val themedCtx = ContextThemeWrapper(this, R.style.Theme_UraiNadaFX)
        val inflater = LayoutInflater.from(themedCtx)
        val view = inflater.inflate(R.layout.overlay_panel, null)
        val binder = FxPanelBinder(themedCtx, view)
        panelBinder = binder
        panelScrollView = view.findViewById(R.id.overlayScrollView)
        panelPowerBtn = view.findViewById(R.id.btnOverlayPower)
        panelStatusTv = view.findViewById(R.id.tvOverlayStatus)
        panelOpenAppBtn = view.findViewById(R.id.btnOverlayOpenApp)

        // Modern AssistiveTouch gesture: tapping outside panel minimizes it back to the floating bubble
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                collapsePanel()
                true
            } else {
                false
            }
        }

        panelPowerBtn?.setOnClickListener {
            FxRepository.update(this) { cur ->
                if (!cur.hasAnyFx()) cur.copy(enabled = false, bypassed = false)
                else cur.copy(enabled = !cur.enabled, bypassed = false)
            }
        }
        view.findViewById<View>(R.id.btnOverlayCollapse).setOnClickListener {
            collapsePanel()
        }
        view.findViewById<View>(R.id.btnOverlayClose).setOnClickListener {
            removeOverlayViews()
            syncNotifications(FxRepository.getState(), BrowserMediaBridge.webMedia)
        }
        view.findViewById<View>(R.id.btnOverlayOpenApp).setOnClickListener {
            collapsePanel()
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra(MainActivity.EXTRA_OPEN_BROWSER, true)
                }
            )
        }

        val params = WindowManager.LayoutParams(
            dp(336),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }

        applyPanelDimensions(params)

        val dragHandle = view.findViewById<View>(R.id.overlayDragHandle)
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        dragHandle.setOnTouchListener { _, event ->
            val curDm = screenMetrics()
            val maxY = (curDm.heightPixels - dp(120)).coerceAtLeast(dp(10))
            val halfSpanX = ((curDm.widthPixels - params.width) / 2).coerceAtLeast(0)
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = (startX + (event.rawX - touchX).toInt()).coerceIn(-halfSpanX, halfSpanX)
                    params.y = (startY + (event.rawY - touchY).toInt()).coerceIn(dp(6), maxY)
                    runCatching { wm.updateViewLayout(view, params) }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(view, params)
            panelView = view
            panelParams = params
            bubbleView?.visibility = View.GONE
            updateOverlayVisuals(FxRepository.getState())
        }
    }

    private fun collapsePanel() {
        val wm = windowManager ?: return
        panelView?.let { runCatching { wm.removeView(it) } }
        panelView = null
        panelParams = null
        panelScrollView = null
        panelBinder = null
        panelPowerBtn = null
        panelStatusTv = null
        panelOpenAppBtn = null
        bubbleView?.visibility = View.VISIBLE
        reclampOverlaysForCurrentScreen()
        scheduleBubbleAutoFade()
    }

    private fun removeOverlayViews() {
        mainHandler.removeCallbacks(fadeBubbleRunnable)
        hideDismissTarget()
        val wm = windowManager
        panelView?.let { runCatching { wm?.removeView(it) } }
        bubbleView?.let { runCatching { wm?.removeView(it) } }
        panelView = null
        panelParams = null
        panelScrollView = null
        panelBinder = null
        panelPowerBtn = null
        panelStatusTv = null
        panelOpenAppBtn = null
        bubbleView = null
        bubbleParams = null
        bubbleStatusDot = null
        isBubbleVisible = false
        notifyServiceState()
    }

    private fun updateOverlayVisuals(state: FxState) {
        val pal = state.palette
        val canToggleFx = state.hasAnyFx()
        val fxActive = state.enabled && canToggleFx
        bubbleStatusDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(
                when {
                    fxActive && !state.bypassed -> Color.parseColor("#10B981")
                    fxActive && state.bypassed -> pal.accentTextColor
                    else -> Color.parseColor("#6B7280")
                }
            )
        }
        bubbleView?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#18181B"))
            setStroke(dp(2), if (fxActive) pal.accentTextColor else Color.parseColor("#353B47"))
        }

        val tempoAvailable = BrowserMediaBridge.isTempoControlAvailable(inFloatingOverlay = true)
        panelBinder?.render(state, isTempoAvailable = tempoAvailable)
        panelOpenAppBtn?.setTextColor(pal.accentTextColor)
        panelStatusTv?.text = if (tempoAvailable) {
            "Browser UraiNada · Semua Efek Aktif"
        } else {
            "Aplikasi Luar · EQ/Bass/Reverb Aktif (Tempo di Browser)"
        }
        panelPowerBtn?.let { btn ->
            btn.isEnabled = canToggleFx
            btn.isClickable = canToggleFx
            btn.alpha = if (canToggleFx) 1.0f else 0.42f
            btn.text = if (fxActive) "Aktif" else "Mati"
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                if (fxActive) {
                    setColor(pal.accentColor)
                    setStroke(dp(1), pal.accentColor)
                } else {
                    setColor(Color.parseColor("#1E2128"))
                    setStroke(dp(1), Color.parseColor("#353B47"))
                }
            }
            btn.setTextColor(if (fxActive) Color.WHITE else Color.parseColor("#9CA3AF"))
        }
    }
}
