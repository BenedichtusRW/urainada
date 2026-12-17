package id.web.bened.urainada.fx

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * Foreground mediaPlayback service powering:
 * 1) Native Android global/session Audio DSP (EQ, Bass Boost, Reverb, Limiter)
 * 2) Draggable D1 floating button overlay over Spotify / YouTube / TikTok / any app
 * 3) Responsive Portrait (1-col) & Landscape (2-col) floating panel with collapse (-) & stop (X)
 * 4) Background playback keep-alive when screen locks
 */
class FloatingFxService : Service() {

    companion object {
        const val ACTION_START_OVERLAY = "id.web.bened.urainada.fx.START_OVERLAY"
        const val ACTION_START_AUDIO_ONLY = "id.web.bened.urainada.fx.START_AUDIO_ONLY"
        const val ACTION_HIDE_OVERLAY = "id.web.bened.urainada.fx.HIDE_OVERLAY"
        const val ACTION_STOP_ALL = "id.web.bened.urainada.fx.STOP_ALL"

        private const val CHANNEL_ID = "urainada_fx_service_v1"
        private const val NOTIF_ID = 9101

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
            ContextCompat.startForegroundService(context, intent)
        }

        fun startAudioKeepAlive(context: Context) {
            val intent = Intent(context, FloatingFxService::class.java).apply {
                action = ACTION_START_AUDIO_ONLY
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopAll(context: Context) {
            val intent = Intent(context, FloatingFxService::class.java).apply {
                action = ACTION_STOP_ALL
            }
            context.startService(intent)
        }
    }

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelScrollView: ScrollView? = null
    private var panelBinder: FxPanelBinder? = null
    private var panelPowerBtn: TextView? = null
    private var panelStatusTv: TextView? = null
    private var bubbleStatusDot: View? = null

    private val sessionReceiver = AudioSessionReceiver()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile
    private var stopping = false

    private val stateListener: (FxState) -> Unit = { state ->
        if (!stopping) {
            AudioDspManager.applyState(state)
            syncWakeLock(state)
            if (Looper.myLooper() == Looper.getMainLooper()) {
                updateOverlayVisuals(state)
            } else {
                mainHandler.post { if (!stopping) updateOverlayVisuals(state) }
            }
            updateNotification(state)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        FxRepository.init(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startAsForeground(FxRepository.getState())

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

        AudioDspManager.start(FxRepository.getState())
        syncWakeLock(FxRepository.getState())
        FxRepository.addListener(stateListener)
        isServiceRunning = true
        notifyServiceState()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        reclampOverlaysForCurrentScreen()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALL -> {
                stopping = true
                removeOverlayViews()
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
            ACTION_START_AUDIO_ONLY, null -> {
                // Keep foreground audio DSP + background playback alive without forcing overlay
            }
        }
        AudioDspManager.applyState(FxRepository.getState())
        updateNotification(FxRepository.getState())
        notifyServiceState()
        return START_STICKY
    }

    override fun onDestroy() {
        FxRepository.removeListener(stateListener)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(sessionReceiver) }
            receiverRegistered = false
        }
        removeOverlayViews()
        releaseWakeLock()
        AudioDspManager.stopAll()
        isServiceRunning = false
        isBubbleVisible = false
        notifyServiceState()
        super.onDestroy()
    }

    private fun screenMetrics(): DisplayMetrics = resources.displayMetrics

    private fun syncWakeLock(state: FxState) {
        if (state.backgroundPlay) {
            acquireWakeLock()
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
                wakeLock?.acquire(4 * 60 * 60 * 1000L) // 4h safety cap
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

    private fun isLandscapeScreen(): Boolean {
        val dm = screenMetrics()
        return dm.widthPixels > dm.heightPixels
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(state: FxState): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, FloatingFxService::class.java).apply { action = ACTION_STOP_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val appName = getString(R.string.app_name)
        val title = when {
            state.enabled && state.bypassed -> "$appName · Sedang Asli"
            state.enabled -> "$appName Aktif · EQ & Reverb"
            else -> "$appName Siap di Latar Belakang"
        }
        val subtitle = "${AudioDspManager.getActiveTargetLabel()} · Ketuk untuk buka kontrol"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_urainada)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Matikan", stopIntent)
            .build()
    }

    private fun startAsForeground(state: FxState) {
        val notif = buildNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(state: FxState) {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr?.notify(NOTIF_ID, buildNotification(state))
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

    private fun showBubble() {
        val wm = windowManager ?: return
        if (bubbleView != null) {
            bubbleView?.visibility = View.VISIBLE
            isBubbleVisible = true
            reclampOverlaysForCurrentScreen()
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
            y = (dm.heightPixels * 0.34f).toInt().coerceIn(dp(24), (dm.heightPixels - bubbleSize - dp(32)).coerceAtLeast(dp(24)))
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            val curDm = screenMetrics()
            val maxX = (curDm.widthPixels - bubbleSize).coerceAtLeast(0)
            val maxY = (curDm.heightPixels - bubbleSize - dp(24)).coerceAtLeast(dp(20))
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    params.x = (startX + dx).coerceIn(0, maxX)
                    params.y = (startY + dy).coerceIn(dp(16), maxY)
                    runCatching { wm.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleExpandedPanel()
                    } else {
                        val mid = curDm.widthPixels / 2
                        params.x = if (params.x + bubbleSize / 2 < mid) dp(10) else (maxX - dp(10)).coerceAtLeast(0)
                        runCatching { wm.updateViewLayout(view, params) }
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
            (dm.heightPixels - dp(116)).coerceIn(dp(140), dp(260))
        } else {
            (dm.heightPixels * 0.60f).toInt().coerceIn(dp(220), dp(410))
        }

        params.width = targetWidth
        params.y = if (isLand) dp(10) else dp(44)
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

        val themedCtx = ContextThemeWrapper(this, R.style.Theme_UraiNadaFX)
        val inflater = LayoutInflater.from(themedCtx)
        val view = inflater.inflate(R.layout.overlay_panel, null)
        val binder = FxPanelBinder(themedCtx, view)
        panelBinder = binder
        panelScrollView = view.findViewById(R.id.overlayScrollView)
        panelPowerBtn = view.findViewById(R.id.btnOverlayPower)
        panelStatusTv = view.findViewById(R.id.tvOverlayStatus)

        panelPowerBtn?.setOnClickListener {
            FxRepository.update(this) { cur -> cur.copy(enabled = !cur.enabled, bypassed = false) }
        }
        view.findViewById<View>(R.id.btnOverlayCollapse).setOnClickListener {
            collapsePanel()
        }
        view.findViewById<View>(R.id.btnOverlayClose).setOnClickListener {
            stopAll(this)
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
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }

        applyPanelDimensions(params)

        // Allow dragging the floating panel cleanly inside current screen bounds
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
        bubbleView?.visibility = View.VISIBLE
        reclampOverlaysForCurrentScreen()
    }

    private fun removeOverlayViews() {
        val wm = windowManager
        panelView?.let { runCatching { wm?.removeView(it) } }
        bubbleView?.let { runCatching { wm?.removeView(it) } }
        panelView = null
        panelParams = null
        panelScrollView = null
        panelBinder = null
        panelPowerBtn = null
        panelStatusTv = null
        bubbleView = null
        bubbleParams = null
        bubbleStatusDot = null
        isBubbleVisible = false
        notifyServiceState()
    }

    private fun updateOverlayVisuals(state: FxState) {
        val pal = state.palette
        bubbleStatusDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(
                when {
                    state.enabled && !state.bypassed -> Color.parseColor("#10B981")
                    state.enabled && state.bypassed -> pal.accentTextColor
                    else -> Color.parseColor("#6B7280")
                }
            )
        }
        bubbleView?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#18181B"))
            setStroke(dp(2), if (state.enabled) pal.accentTextColor else Color.parseColor("#353B47"))
        }

        panelBinder?.render(state)
        panelStatusTv?.text = AudioDspManager.getActiveTargetLabel()
        panelPowerBtn?.let { btn ->
            btn.text = if (state.enabled) "Aktif" else "Mati"
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                if (state.enabled) {
                    setColor(pal.accentColor)
                    setStroke(dp(1), pal.accentColor)
                } else {
                    setColor(Color.parseColor("#1E2128"))
                    setStroke(dp(1), Color.parseColor("#353B47"))
                }
            }
            btn.setTextColor(if (state.enabled) Color.WHITE else Color.parseColor("#9CA3AF"))
        }
    }
}
