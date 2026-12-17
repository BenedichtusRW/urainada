package id.web.bened.urainada.fx

import android.Manifest
import android.annotation.SuppressLint
import android.app.Dialog
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_OPEN_BROWSER = "id.web.bened.urainada.OPEN_BROWSER"
        const val EXTRA_FOCUS_SEARCH = "id.web.bened.urainada.FOCUS_SEARCH"
        const val EXTRA_SEARCH_QUERY = "id.web.bened.urainada.SEARCH_QUERY"
        const val EXTRA_SEARCH_SITE = "id.web.bened.urainada.SEARCH_SITE"
        const val EXTRA_AUTO_PLAY_TOP = "id.web.bened.urainada.AUTO_PLAY_TOP"

        @Volatile
        private var introPlayedThisProcess = false

        private const val URL_YT_MUSIC = "https://music.youtube.com/"
        private const val URL_YOUTUBE = "https://m.youtube.com/"
        private const val URL_SOUNDCLOUD = "https://m.soundcloud.com/"
        private const val URL_GOOGLE = "https://www.google.com/"
        private const val MAX_BROWSER_TABS = 5

        private const val UA_MOBILE_CLEAN =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val UA_DESKTOP =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private class BrowserTab(
        val id: String = UUID.randomUUID().toString().take(8),
        var webView: BackgroundWebView,
        @Volatile var url: String = URL_YT_MUSIC,
        @Volatile var title: String = "YT Music",
        val parentTabId: String? = null,
        @Volatile var isPendingPopup: Boolean = false,
        var hasLoaded: Boolean = false,
        var usingTikTokDesktopUa: Boolean = false,
        var lastPushedStateSig: String? = null,
        var navigatingBackUntilMs: Long = 0L,
        var clearHistoryOnNextFinish: Boolean = false,
        @Volatile var lastBridgeReportMs: Long = 0L,
        @Volatile var lastBridgePlayingState: Boolean = false,
        val urlHistory: ArrayList<String> = ArrayList(),
        val replacedAdUrls: HashSet<String> = HashSet()
    ) {
        private val capturedStreamsMap = LinkedHashMap<String, DetectedDirectMedia>()

        @Synchronized
        fun recordCapturedStream(item: DetectedDirectMedia) {
            capturedStreamsMap.remove(item.url)
            capturedStreamsMap[item.url] = item
            while (capturedStreamsMap.size > 16) {
                val oldest = capturedStreamsMap.keys.firstOrNull() ?: break
                capturedStreamsMap.remove(oldest)
            }
        }

        @Synchronized
        fun clearCapturedStreams() {
            capturedStreamsMap.clear()
        }

        @Synchronized
        fun getCapturedStreamsNewestFirst(): List<DetectedDirectMedia> =
            capturedStreamsMap.values.toList().asReversed()
    }

    private val downloader: MediaDownloaderBackend = DownloaderBackendFactory.get()
    private val analysisExecutor = Executors.newCachedThreadPool()
    private val downloadExecutor = Executors.newSingleThreadExecutor()
    private val engineExecutor = Executors.newSingleThreadExecutor()
    private val browserTabs = ArrayList<BrowserTab>()
    private val pendingPopupTabs = LinkedHashMap<String, BrowserTab>()
    private var activeBrowserTabIndex = 0
    private var isRestoringSession = false
    @Volatile
    private var mediaOwnerTabId: String? = null
    private val activeBrowserTab: BrowserTab
        get() = browserTabs[activeBrowserTabIndex.coerceIn(0, (browserTabs.size - 1).coerceAtLeast(0))]
    private val webView: BackgroundWebView
        get() = activeBrowserTab.webView
    private val darkVideoPoster: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.parseColor("#0E0F12"))
        }
    }

    // Top App Bar
    private lateinit var topHeaderBar: View
    private lateinit var tvEditionBadge: TextView
    private lateinit var landTabRow: View
    private lateinit var landTabBrowser: TextView
    private lateinit var landTabFx: TextView
    private lateinit var landTabDownloads: TextView
    private lateinit var btnExitLandscape: TextView
    private lateinit var btnMainPower: TextView
    private lateinit var btnQuickFloating: View
    private lateinit var ivQuickFloating: ImageView
    private lateinit var tvQuickFloating: TextView
    private lateinit var dotQuickFloating: View
    private lateinit var btnOpenSettings: ImageView

    // Portrait Bottom Bar containers (hidden in Landscape where top inline tabs take over cleanly)
    private lateinit var navDivider: View
    private lateinit var bottomNavBar: LinearLayout
    private lateinit var navBrowser: View
    private lateinit var navFx: View
    private lateinit var navDownloads: View
    private lateinit var navPillBrowser: View
    private lateinit var navPillFx: View
    private lateinit var navPillDownloads: View
    private lateinit var ivNavBrowser: ImageView
    private lateinit var ivNavFx: ImageView
    private lateinit var ivNavDownloads: ImageView
    private lateinit var tvNavBrowser: TextView
    private lateinit var tvNavFx: TextView
    private lateinit var tvNavDownloads: TextView

    // Tab Screens
    private lateinit var panelBrowserTab: View
    private lateinit var panelFxTab: View
    private lateinit var panelDownloadsTab: View

    // Browser Screen Controls
    private lateinit var brandIntroOverlay: BrandIntroOverlayView
    private lateinit var fullscreenWebContainer: FrameLayout
    private lateinit var browserChromeContainer: View
    private lateinit var btnToggleBrowserBars: ImageView
    private lateinit var btnRestoreBrowserBars: TextView
    private lateinit var fabBrowserDownload: View
    private lateinit var btnSearchScope: TextView
    private lateinit var btnUrlClear: ImageView
    private lateinit var btnUrlPaste: ImageView
    private lateinit var btnBrowserTabs: TextView
    private lateinit var bmYtMusic: TextView
    private lateinit var bmYouTube: TextView
    private lateinit var bmSoundCloud: TextView
    private lateinit var bmGoogle: TextView
    private lateinit var badgeNetworkActive: TextView
    private lateinit var etUrlBar: EditText
    private lateinit var webProgress: ProgressBar
    private lateinit var webViewHost: FrameLayout

    // Efek Screen Controls
    private lateinit var tvMainStatus: TextView
    private lateinit var fxBinder: FxPanelBinder

    // Pro Unduhan Screen Controls
    private lateinit var downloadsGridContainer: LinearLayout
    private lateinit var downloadsColLeft: LinearLayout
    private lateinit var downloadsColRight: LinearLayout
    private lateinit var etDownloadUrl: EditText
    private lateinit var btnDlPasteClipboard: ImageView
    private lateinit var btnDlAnalyze: TextView
    private lateinit var cardActiveDownload: View
    private lateinit var tvActiveDlTitle: TextView
    private lateinit var btnCancelActiveDl: TextView
    private lateinit var pbActiveDl: ProgressBar
    private lateinit var tvActiveDlStage: TextView
    private lateinit var tvActiveDlDetail: TextView
    private lateinit var tvHistoryCount: TextView
    private lateinit var tvHistoryFolderPath: TextView
    private lateinit var btnOpenDlFolder: ImageView
    private lateinit var btnClearDlHistory: ImageView
    private lateinit var tvHistoryEmpty: TextView
    private lateinit var downloadHistoryContainer: LinearLayout

    private var activeTab = 0 // 0 = Browser (Home), 1 = Efek, 2 = Unduhan (Pro)
    @Volatile
    private var currentBrowserUrl: String = URL_YT_MUSIC
    private var browserLoadedOnce = false
    private var browserBarsHidden = false
    private var pendingBubbleAfterPermission = false
    private var pendingQuickSearchAfterNotifPerm = false
    private var notifPermRequestedOnce = false
    private var pendingAutoPlayTopSite: ActiveSiteKind? = null
    private var pendingAutoPlayDeadlineMs: Long = 0L
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var activeLoadingDialog: Dialog? = null
    @Volatile
    private var isImeVisible: Boolean = false

    @Volatile
    private var activeDownloadJobId: String? = null
    private val activeCustomCancelFlag = AtomicBoolean(false)
    private var isUpdatingEngine = false
    private var latestEngineVersionLabel = "Menyiapkan mesin lokal..."
    private var pendingStorageDownloadAction: (() -> Unit)? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = fileUploadCallback
            fileUploadCallback = null
            if (cb == null) return@registerForActivityResult

            val data = result.data
            if (result.resultCode != RESULT_OK || data == null) {
                cb.onReceiveValue(null)
                return@registerForActivityResult
            }

            val uris = ArrayList<Uri>()
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            } else {
                data.data?.let { uris.add(it) }
            }
            cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
        }

    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (pendingQuickSearchAfterNotifPerm) {
                pendingQuickSearchAfterNotifPerm = false
                if (granted || NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                    FxRepository.update(this) { it.copy(quickSearchNotif = true) }
                    FloatingFxService.startAudioKeepAlive(this)
                    Toast.makeText(this, "Bar Pencarian Cepat & kontrol Layar Kunci aktif.", Toast.LENGTH_SHORT).show()
                } else {
                    openSystemNotificationSettings()
                }
            }
        }

    private val legacyStoragePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingStorageDownloadAction
            pendingStorageDownloadAction = null
            if (granted) {
                action?.invoke()
            } else {
                Toast.makeText(
                    this,
                    "Izin penyimpanan dibutuhkan di Android 9 untuk menyimpan ke Download/UraiNada.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    private val stateListener: (FxState) -> Unit = { state ->
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (state.enabled && state.hasAnyFx() && !FloatingFxService.isServiceRunning) {
                FloatingFxService.startAudioKeepAlive(this)
            }
            renderState(state)
            pushStateToWebView(state, force = false)
        }
    }

    private val serviceStateListener: () -> Unit = {
        runOnUiThread {
            renderServiceStatus(FxRepository.getState())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FxRepository.init(this)
        setContentView(R.layout.activity_main)

        // Consistent edge-to-edge on Android 9-15 (eliminates Android 11-14 keyboard double-padding
        // and lets the kinetic U->n intro curtain draw seamlessly behind status & nav bars)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        val root = findViewById<View>(R.id.mainRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            isImeVisible = ime.bottom > 0
            val bottomInset = maxOf(bars.bottom, ime.bottom)
            v.setPadding(bars.left, bars.top, bars.right, bottomInset)
            if (::bottomNavBar.isInitialized && ::navDivider.isInitialized) {
                val showBottomNav = !isCurrentScreenLandscape() && !isImeVisible
                val navVis = if (showBottomNav) View.VISIBLE else View.GONE
                bottomNavBar.visibility = navVis
                navDivider.visibility = navVis
            }
            WindowInsetsCompat.CONSUMED
        }

        val rawInitial = FxRepository.getState()
        if (rawInitial.desktopMode != rawInitial.landscapeMode) {
            FxRepository.update(this) { it.copy(desktopMode = it.landscapeMode) }
        }
        val initial = FxRepository.getState()
        bindViews()
        if (!introPlayedThisProcess) {
            introPlayedThisProcess = true
            brandIntroOverlay.visibility = View.VISIBLE
            brandIntroOverlay.startAnimation(initial.palette.accentTextColor) {}
        }
        configureEditionUi()
        initBrowserTabs()
        setupInteractions()
        setupBackNavigation()
        requestNotificationPermissionIfNeeded()

        for (tab in browserTabs) {
            tab.webView.allowBackgroundPlayback = initial.backgroundPlay
        }
        applyOrientation(initial.landscapeMode)
        applyResponsiveLayout(initial.landscapeMode || isCurrentScreenLandscape())
        renderState(initial)

        val launchHasTarget = !intent?.getStringExtra(EXTRA_SEARCH_QUERY).isNullOrBlank() ||
            (intent?.action == Intent.ACTION_SEND && intent?.type == "text/plain" &&
                DownloadFormatUtils.extractFirstHttpUrl(intent?.getStringExtra(Intent.EXTRA_TEXT)) != null)

        if (initial.networkMode != NetworkBypassMode.OFF) {
            val initialProxyHandled = AtomicBoolean(false)
            if (!launchHasTarget) selectTab(0, animate = false, loadIfNeeded = false)
            fun triggerInitialProxiedLoad() {
                if (!initialProxyHandled.compareAndSet(false, true)) return
                if (isFinishing || isDestroyed) return
                handleIncomingIntent(intent)
                if (activeTab == 0 && browserTabs.isNotEmpty() && !activeBrowserTab.hasLoaded) {
                    val targetUrl = activeBrowserTab.url.takeIf {
                        it.startsWith("http://", true) || it.startsWith("https://", true)
                    } ?: URL_YT_MUSIC
                    loadUrlInTab(activeBrowserTab, targetUrl)
                }
            }
            NetworkBypassManager.applyFromState(this, initial) {
                runOnUiThread { triggerInitialProxiedLoad() }
            }
            topHeaderBar.postDelayed({ triggerInitialProxiedLoad() }, 1200L)
        } else {
            NetworkBypassManager.applyFromState(this, initial)
            if (!launchHasTarget) selectTab(0, animate = false)
            handleIncomingIntent(intent)
        }

        if ((initial.enabled && initial.hasAnyFx()) || initial.backgroundPlay) {
            FloatingFxService.startAudioKeepAlive(this)
        }

        cleanupOrphanedTempCaches()
        if (downloader.isAvailable) {
            warmUpDownloaderEngine()
            renderDownloadHistory()
        }

        FxRepository.addListener(stateListener)
        FloatingFxService.addServiceStateListener(serviceStateListener)
        BrowserMediaBridge.setCommandHandler { cmd ->
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    executeWebMediaCommand(cmd)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    override fun onResume() {
        super.onResume()
        BrowserMediaBridge.setAppForeground(true)
        for (tab in browserTabs) {
            tab.webView.onResume()
            tab.webView.resumeTimers()
        }
        if (pendingBubbleAfterPermission && Settings.canDrawOverlays(this)) {
            pendingBubbleAfterPermission = false
            FloatingFxService.startWithBubble(this)
            Toast.makeText(this, "Jendela Mengambang ${getString(R.string.app_name)} aktif!", Toast.LENGTH_SHORT).show()
        }
        if (pendingQuickSearchAfterNotifPerm && NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            pendingQuickSearchAfterNotifPerm = false
            FxRepository.update(this) { it.copy(quickSearchNotif = true) }
            FloatingFxService.startAudioKeepAlive(this)
            Toast.makeText(this, "Notifikasi & Bar Pencarian Cepat aktif!", Toast.LENGTH_SHORT).show()
        }
        applyResponsiveLayout(isCurrentScreenLandscape())
        renderServiceStatus(FxRepository.getState())
        if (downloader.isAvailable) {
            renderDownloadHistory()
        }
    }

    override fun onPause() {
        super.onPause()
        BrowserMediaBridge.setAppForeground(false)
        persistBrowserSession(syncCommit = false)
        val bg = FxRepository.getState().backgroundPlay
        for (tab in browserTabs) {
            tab.webView.allowBackgroundPlayback = bg
            if (!bg) {
                tab.webView.onPause()
            }
        }
        if (bg && browserLoadedOnce) {
            FloatingFxService.startAudioKeepAlive(this)
            nudgeWebViewBackgroundKeepAlive()
        }
    }

    override fun onStop() {
        super.onStop()
        BrowserMediaBridge.setAppForeground(false)
        persistBrowserSession(syncCommit = true)
        if (FxRepository.getState().backgroundPlay && browserLoadedOnce) {
            FloatingFxService.startAudioKeepAlive(this)
            nudgeWebViewBackgroundKeepAlive()
        }
    }

    override fun onDestroy() {
        persistBrowserSession(syncCommit = true)
        activeLoadingDialog?.let { dlg -> runCatching { if (dlg.isShowing) dlg.dismiss() } }
        activeLoadingDialog = null
        exitWebFullscreen()
        BrowserMediaBridge.setAppForeground(false)
        BrowserMediaBridge.setCommandHandler(null)
        BrowserMediaBridge.clearWebMedia()
        FxRepository.removeListener(stateListener)
        FloatingFxService.removeServiceStateListener(serviceStateListener)
        fileUploadCallback?.onReceiveValue(null)
        fileUploadCallback = null
        activeCustomCancelFlag.set(true)
        activeDownloadJobId?.let { downloader.cancelJob(it) }
        NetworkBypassManager.shutdown()
        analysisExecutor.shutdownNow()
        downloadExecutor.shutdownNow()
        engineExecutor.shutdownNow()
        for (popup in pendingPopupTabs.values.toList()) {
            destroyWebViewSafely(popup.webView)
        }
        pendingPopupTabs.clear()
        for (tab in browserTabs.toList()) {
            destroyWebViewSafely(tab.webView)
        }
        browserTabs.clear()
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makePillBg(fillColor: Int, strokeColor: Int, radiusDp: Int = 10): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun makeCircleBg(fillColor: Int, strokeColor: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(dp(2), strokeColor)
        }
    }

    private fun isCurrentScreenLandscape(): Boolean {
        val dm = resources.displayMetrics
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            dm.widthPixels > dm.heightPixels
    }

    private fun configureEditionUi() {
        tvEditionBadge.text = BuildConfig.EDITION_LABEL
        if (downloader.isAvailable) {
            navDownloads.visibility = View.VISIBLE
            landTabDownloads.visibility = View.VISIBLE
            fabBrowserDownload.visibility = View.VISIBLE
        } else {
            navDownloads.visibility = View.GONE
            landTabDownloads.visibility = View.GONE
            fabBrowserDownload.visibility = View.GONE
            panelDownloadsTab.visibility = View.GONE
        }
    }

    /**
     * Clean Adaptive Layout:
     * - Portrait: Material 3 Pill Bottom Bar (56dp) + 1-column Efek & Unduhan
     * - Landscape: Inline horizontal tabs in slim Top Bar (42dp) + 100% full width video & 2-column Studio/Unduhan
     */
    private fun applyResponsiveLayout(isLandscape: Boolean) {
        val topLp = topHeaderBar.layoutParams
        topLp.height = dp(if (isLandscape) 42 else 48)
        topHeaderBar.layoutParams = topLp

        landTabRow.visibility = if (isLandscape) View.VISIBLE else View.GONE
        val showBottomNav = !isLandscape && !isImeVisible
        bottomNavBar.visibility = if (showBottomNav) View.VISIBLE else View.GONE
        navDivider.visibility = if (showBottomNav) View.VISIBLE else View.GONE

        // Keep Pro Download FAB safely above YouTube Mobile's bottom bar in Portrait, snug in Landscape, and reset drag offset on rotate
        (fabBrowserDownload.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            val targetBottom = dp(if (isLandscape) 16 else 66)
            val targetEnd = dp(14)
            if (lp.bottomMargin != targetBottom || lp.marginEnd != targetEnd) {
                lp.bottomMargin = targetBottom
                lp.marginEnd = targetEnd
                fabBrowserDownload.layoutParams = lp
            }
        }
        fabBrowserDownload.translationX = 0f
        fabBrowserDownload.translationY = 0f

        fxBinder.setLandscapeLayout(isLandscape)

        // Pro Unduhan tab: 1-column Portrait <-> side-by-side 2-column Landscape console
        if (isLandscape) {
            downloadsGridContainer.orientation = LinearLayout.HORIZONTAL
            downloadsColLeft.layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                0.92f
            ).apply {
                marginEnd = dp(9)
                topMargin = 0
            }
            downloadsColRight.layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.15f
            ).apply {
                marginEnd = 0
                topMargin = 0
            }
        } else {
            downloadsGridContainer.orientation = LinearLayout.VERTICAL
            downloadsColLeft.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 0
                topMargin = 0
            }
            downloadsColRight.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 0
                topMargin = 0
            }
        }

        renderBrowserChromeToggle(FxRepository.getState().palette)
    }

    private fun bindViews() {
        topHeaderBar = findViewById(R.id.topHeaderBar)
        tvEditionBadge = findViewById(R.id.tvEditionBadge)
        landTabRow = findViewById(R.id.landTabRow)
        landTabBrowser = findViewById(R.id.landTabBrowser)
        landTabFx = findViewById(R.id.landTabFx)
        landTabDownloads = findViewById(R.id.landTabDownloads)
        btnExitLandscape = findViewById(R.id.btnExitLandscape)
        btnMainPower = findViewById(R.id.btnMainPower)
        btnQuickFloating = findViewById(R.id.btnQuickFloating)
        ivQuickFloating = findViewById(R.id.ivQuickFloating)
        tvQuickFloating = findViewById(R.id.tvQuickFloating)
        dotQuickFloating = findViewById(R.id.dotQuickFloating)
        btnOpenSettings = findViewById(R.id.btnOpenSettings)

        navDivider = findViewById(R.id.navDivider)
        bottomNavBar = findViewById(R.id.bottomNavBar)
        navBrowser = findViewById(R.id.navBrowser)
        navFx = findViewById(R.id.navFx)
        navDownloads = findViewById(R.id.navDownloads)
        navPillBrowser = findViewById(R.id.navPillBrowser)
        navPillFx = findViewById(R.id.navPillFx)
        navPillDownloads = findViewById(R.id.navPillDownloads)
        ivNavBrowser = findViewById(R.id.ivNavBrowser)
        ivNavFx = findViewById(R.id.ivNavFx)
        ivNavDownloads = findViewById(R.id.ivNavDownloads)
        tvNavBrowser = findViewById(R.id.tvNavBrowser)
        tvNavFx = findViewById(R.id.tvNavFx)
        tvNavDownloads = findViewById(R.id.tvNavDownloads)

        panelBrowserTab = findViewById(R.id.panelBrowserTab)
        panelFxTab = findViewById(R.id.panelFxTab)
        panelDownloadsTab = findViewById(R.id.panelDownloadsTab)

        brandIntroOverlay = findViewById(R.id.brandIntroOverlay)
        browserChromeContainer = findViewById(R.id.browserChromeContainer)
        btnToggleBrowserBars = findViewById(R.id.btnToggleBrowserBars)
        fullscreenWebContainer = findViewById(R.id.fullscreenWebContainer)
        btnRestoreBrowserBars = findViewById(R.id.btnRestoreBrowserBars)
        fabBrowserDownload = findViewById(R.id.fabBrowserDownload)
        btnSearchScope = findViewById(R.id.btnSearchScope)
        btnUrlClear = findViewById(R.id.btnUrlClear)
        btnUrlPaste = findViewById(R.id.btnUrlPaste)
        btnBrowserTabs = findViewById(R.id.btnBrowserTabs)
        bmYtMusic = findViewById(R.id.bmYtMusic)
        bmYouTube = findViewById(R.id.bmYouTube)
        bmSoundCloud = findViewById(R.id.bmSoundCloud)
        bmGoogle = findViewById(R.id.bmGoogle)
        badgeNetworkActive = findViewById(R.id.badgeNetworkActive)
        etUrlBar = findViewById(R.id.etUrlBar)
        webProgress = findViewById(R.id.webProgress)
        webViewHost = findViewById(R.id.webViewHost)

        tvMainStatus = findViewById(R.id.tvMainStatus)
        fxBinder = FxPanelBinder(this, panelFxTab)

        downloadsGridContainer = findViewById(R.id.downloadsGridContainer)
        downloadsColLeft = findViewById(R.id.downloadsColLeft)
        downloadsColRight = findViewById(R.id.downloadsColRight)
        etDownloadUrl = findViewById(R.id.etDownloadUrl)
        btnDlPasteClipboard = findViewById(R.id.btnDlPasteClipboard)
        btnDlAnalyze = findViewById(R.id.btnDlAnalyze)
        cardActiveDownload = findViewById(R.id.cardActiveDownload)
        tvActiveDlTitle = findViewById(R.id.tvActiveDlTitle)
        btnCancelActiveDl = findViewById(R.id.btnCancelActiveDl)
        pbActiveDl = findViewById(R.id.pbActiveDl)
        tvActiveDlStage = findViewById(R.id.tvActiveDlStage)
        tvActiveDlDetail = findViewById(R.id.tvActiveDlDetail)
        tvHistoryCount = findViewById(R.id.tvHistoryCount)
        tvHistoryFolderPath = findViewById(R.id.tvHistoryFolderPath)
        btnOpenDlFolder = findViewById(R.id.btnOpenDlFolder)
        btnClearDlHistory = findViewById(R.id.btnClearDlHistory)
        tvHistoryEmpty = findViewById(R.id.tvHistoryEmpty)
        downloadHistoryContainer = findViewById(R.id.downloadHistoryContainer)
    }

    private fun setupInteractions() {
        // Portrait Bottom Bar + Landscape Top Inline Tabs
        navBrowser.setOnClickListener { selectTab(0) }
        navFx.setOnClickListener { selectTab(1) }
        navDownloads.setOnClickListener { if (downloader.isAvailable) selectTab(2) }
        landTabBrowser.setOnClickListener { selectTab(0) }
        landTabFx.setOnClickListener { selectTab(1) }
        landTabDownloads.setOnClickListener { if (downloader.isAvailable) selectTab(2) }

        // 1-tap Exit Mode Desktop (Landscape) directly from Top Bar (no need to enter Setelan!)
        btnExitLandscape.setOnClickListener {
            setDesktopLandscapeMode(false)
        }

        // Top Bar Controls (disabled when no FX/preset is selected yet so tapping cannot pop DSP)
        btnMainPower.setOnClickListener {
            val cur = FxRepository.getState()
            if (!cur.hasAnyFx()) {
                if (cur.enabled) {
                    FxRepository.update(this) { it.copy(enabled = false, bypassed = false) }
                }
                return@setOnClickListener
            }
            val next = !cur.enabled
            FxRepository.update(this) { it.copy(enabled = next, bypassed = false) }
            if (next) {
                FloatingFxService.startAudioKeepAlive(this)
            }
        }

        btnQuickFloating.setOnClickListener { toggleFloatingBubble() }
        btnOpenSettings.setOnClickListener { openSettingsModal() }

        // Browser Chrome Toggle (Fullscreen <-> Show Bar)
        btnToggleBrowserBars.setOnClickListener {
            browserBarsHidden = true
            renderBrowserChromeToggle(FxRepository.getState().palette)
        }
        btnRestoreBrowserBars.setOnClickListener {
            browserBarsHidden = false
            renderBrowserChromeToggle(FxRepository.getState().palette)
        }

        // VidMate-style Draggable Bottom-Right Floating Download Action Button (Pro Only)
        fabBrowserDownload.setOnClickListener {
            if (!downloader.isAvailable) return@setOnClickListener
            handleAdaptiveBrowserDownload()
        }
        setupDraggableDownloadFab()

        // Mini-Browser controls (Smart Back restores A/1 on redirect & auto-closes child tabs)
        findViewById<View>(R.id.btnWebBack).setOnClickListener {
            handleBrowserBack()
        }
        findViewById<View>(R.id.btnWebReload).setOnClickListener {
            webView.reload()
        }
        btnBrowserTabs.setOnClickListener {
            openBrowserTabsDialog()
        }

        // 1-tap toggle between Google Web search & Context-Aware Site search (YT/TikTok/IG/SC)
        btnSearchScope.setOnClickListener {
            val next = !FxRepository.getState().searchInSiteMode
            FxRepository.update(this) { it.copy(searchInSiteMode = next) }
            val msg = if (next) {
                "Mode Cari Situs aktif (cari langsung di YouTube / TikTok / IG yang dibuka)"
            } else {
                "Mode Cari Web aktif (pencarian Google bebas)"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        // URL Bar: auto-select all on focus + explicit 1-tap Clear (X) so typing never appends "/keyword"
        etUrlBar.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                etUrlBar.post { etUrlBar.selectAll() }
            }
            btnUrlClear.visibility = if (hasFocus && !etUrlBar.text.isNullOrEmpty()) View.VISIBLE else View.GONE
        }
        etUrlBar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                btnUrlClear.visibility = if (etUrlBar.hasFocus() && !s.isNullOrEmpty()) View.VISIBLE else View.GONE
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        btnUrlClear.setOnClickListener {
            etUrlBar.setText("")
            etUrlBar.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(etUrlBar, InputMethodManager.SHOW_IMPLICIT)
        }

        btnUrlPaste.setOnClickListener {
            val clipText = readClipboardText()
            if (clipText.isNullOrBlank()) {
                Toast.makeText(this, "Clipboard kosong. Salin tautan dulu ya.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val url = DownloadFormatUtils.extractFirstHttpUrl(clipText) ?: clipText
            navigateFromInput(url)
        }

        badgeNetworkActive.setOnClickListener { openNetworkBypassDialog() }

        etUrlBar.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                navigateFromInput(etUrlBar.text?.toString().orEmpty())
                true
            } else {
                false
            }
        }

        bmYtMusic.setOnClickListener { loadUrlInBrowser(URL_YT_MUSIC) }
        bmYouTube.setOnClickListener {
            val ytUrl = if (FxRepository.getState().desktopMode) "https://www.youtube.com/" else URL_YOUTUBE
            loadUrlInBrowser(ytUrl)
        }
        bmSoundCloud.setOnClickListener {
            val scUrl = if (FxRepository.getState().desktopMode) "https://soundcloud.com/" else URL_SOUNDCLOUD
            loadUrlInBrowser(scUrl)
        }
        bmGoogle.setOnClickListener { loadUrlInBrowser(URL_GOOGLE) }

        // Pro Unduhan Tab Controls
        btnOpenDlFolder.setOnClickListener {
            DownloadHistoryStore.openDownloadFolder(this)
        }
        tvHistoryFolderPath.setOnClickListener {
            DownloadHistoryStore.openDownloadFolder(this)
        }
        btnDlPasteClipboard.setOnClickListener {
            val clipText = readClipboardText()
            if (clipText.isNullOrBlank()) {
                Toast.makeText(this, "Clipboard kosong.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val url = DownloadFormatUtils.extractFirstHttpUrl(clipText) ?: clipText
            etDownloadUrl.setText(url)
        }

        btnDlAnalyze.setOnClickListener {
            analyzeFromDownloadTab()
        }

        etDownloadUrl.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                analyzeFromDownloadTab()
                true
            } else {
                false
            }
        }

        btnCancelActiveDl.setOnClickListener {
            val id = activeDownloadJobId ?: return@setOnClickListener
            activeCustomCancelFlag.set(true)
            downloader.cancelJob(id)
            tvActiveDlStage.text = "Membatalkan unduhan..."
        }

        btnClearDlHistory.setOnClickListener {
            val loc = DownloadHistoryStore.displayLocationLabel(FxRepository.getState().downloadLocation)
            AlertDialog.Builder(this)
                .setTitle("Bersihkan Daftar Riwayat?")
                .setMessage("File yang sudah tersimpan di $loc tetap aman di HP.")
                .setPositiveButton("Bersihkan") { _, _ ->
                    DownloadHistoryStore.clearHistory(this)
                    renderDownloadHistory()
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDraggableDownloadFab() {
        val touchSlop = maxOf(ViewConfiguration.get(this).scaledTouchSlop, dp(8)).toFloat()
        var downRawX = 0f
        var downRawY = 0f
        var startTransX = 0f
        var startTransY = 0f
        var dragging = false

        fabBrowserDownload.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startTransX = v.translationX
                    startTransY = v.translationY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        dragging = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (dragging) {
                        val parent = v.parent as? View
                        if (parent != null && parent.width > 0 && parent.height > 0) {
                            val pad = dp(8).toFloat()
                            val minTx = pad - v.left
                            val maxTx = (parent.width - pad) - v.right
                            val minTy = pad - v.top
                            val maxTy = (parent.height - pad) - v.bottom
                            v.translationX = (startTransX + dx).coerceIn(minOf(minTx, maxTx), maxOf(minTx, maxTx))
                            v.translationY = (startTransY + dy).coerceIn(minOf(minTy, maxTy), maxOf(minTy, maxTy))
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        v.performClick()
                    }
                    dragging = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    true
                }
                else -> false
            }
        }
    }

    private fun openNetworkBypassDialog(onAfterSaved: (() -> Unit)? = null) {
        NetworkBypassManager.showSettingsDialog(this) { updated ->
            onAfterSaved?.invoke()
            NetworkBypassManager.applyFromState(this, updated) { msg ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    if (browserLoadedOnce && activeTab == 0 && browserTabs.isNotEmpty()) {
                        loadUrlInTab(activeBrowserTab, activeBrowserTab.url)
                    }
                }
            }
        }
    }

    private fun setDesktopLandscapeMode(enabled: Boolean) {
        if (!enabled) {
            browserBarsHidden = false
        }
        FxRepository.update(this) { it.copy(landscapeMode = enabled, desktopMode = enabled) }
        applyWebViewDesktopMode(enabled, reloadIfLoaded = true)
        applyOrientation(enabled)
        applyResponsiveLayout(enabled)
        renderBrowserChromeToggle(FxRepository.getState().palette)
        if (BrowserMediaBridge.webMedia.isPlaying) {
            nudgeWebViewBackgroundKeepAlive()
        }
    }

    private fun openSystemNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
        }
        Toast.makeText(
            this,
            "Aktifkan 'Izinkan notifikasi' lalu tekan Kembali ke ${getString(R.string.app_name)}.",
            Toast.LENGTH_LONG
        ).show()
        runCatching { startActivity(intent) }
    }

    private fun handleToggleQuickSearchNotif(enable: Boolean) {
        if (!enable) {
            FxRepository.update(this) { it.copy(quickSearchNotif = false) }
            return
        }
        val notifAllowed = NotificationManagerCompat.from(this).areNotificationsEnabled()
        if (notifAllowed) {
            FxRepository.update(this) { it.copy(quickSearchNotif = true) }
            FloatingFxService.startAudioKeepAlive(this)
            return
        }

        pendingQuickSearchAfterNotifPerm = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permPrefs = getSharedPreferences("urainada_perm_v1", Context.MODE_PRIVATE)
            val askedBefore = permPrefs.getBoolean("notif_perm_asked", false)
            if (!notifPermRequestedOnce &&
                (!askedBefore || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
            ) {
                notifPermRequestedOnce = true
                permPrefs.edit().putBoolean("notif_perm_asked", true).apply()
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        openSystemNotificationSettings()
    }

    private fun openSettingsModal() {
        SettingsSheetDialog.show(
            context = this,
            isPro = downloader.isAvailable,
            engineVersionProvider = { latestEngineVersionLabel },
            onToggleDesktopLandscape = { next ->
                setDesktopLandscapeMode(next)
            },
            onToggleBackgroundPlay = { next ->
                for (tab in browserTabs) {
                    tab.webView.allowBackgroundPlayback = next
                }
                FxRepository.update(this) { it.copy(backgroundPlay = next) }
                if (next) {
                    FloatingFxService.startAudioKeepAlive(this)
                }
            },
            onToggleQuickSearchNotif = { next ->
                handleToggleQuickSearchNotif(next)
            },
            onToggleAdBlock = { next ->
                FxRepository.update(this) { it.copy(adBlockEnabled = next) }
                if (browserLoadedOnce) {
                    webView.reload()
                }
                Toast.makeText(
                    this,
                    if (next) "Blokir Iklan (AdBlock) aktif." else "Blokir Iklan dimatikan.",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onOpenNetworkSettings = { onUpdated ->
                openNetworkBypassDialog(onUpdated)
            },
            onDownloadLocationChanged = { _ ->
                if (downloader.isAvailable) renderDownloadHistory()
            },
            onUpdateEngine = { nightly ->
                triggerEngineUpdate(nightly = nightly)
            },
            onClearCache = {
                webView.clearCache(true)
                Toast.makeText(this, "Cache halaman web berhasil dibersihkan.", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun focusSearchBarNow() {
        browserBarsHidden = false
        renderBrowserChromeToggle(FxRepository.getState().palette)
        etUrlBar.post {
            etUrlBar.requestFocus()
            etUrlBar.selectAll()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(etUrlBar, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val searchQuery = intent.getStringExtra(EXTRA_SEARCH_QUERY)?.trim().orEmpty()
        val focusSearch = intent.getBooleanExtra(EXTRA_FOCUS_SEARCH, false)
        if (searchQuery.isNotEmpty()) {
            val siteName = intent.getStringExtra(EXTRA_SEARCH_SITE)
            val autoPlayTop = intent.getBooleanExtra(EXTRA_AUTO_PLAY_TOP, false)
            intent.removeExtra(EXTRA_SEARCH_QUERY)
            intent.removeExtra(EXTRA_SEARCH_SITE)
            intent.removeExtra(EXTRA_AUTO_PLAY_TOP)
            intent.removeExtra(EXTRA_OPEN_BROWSER)
            if (!autoPlayTop) {
                browserBarsHidden = false
            }
            selectTab(0, loadIfNeeded = false)
            if (siteName != null) {
                performContextualSearch(searchQuery, ActiveSiteKind.fromName(siteName), autoPlayTop)
            } else {
                navigateFromInput(searchQuery)
            }
            return
        }
        if (focusSearch) {
            intent.removeExtra(EXTRA_FOCUS_SEARCH)
            intent.removeExtra(EXTRA_OPEN_BROWSER)
            selectTab(0)
            focusSearchBarNow()
            return
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_BROWSER, false)) {
            intent.removeExtra(EXTRA_OPEN_BROWSER)
            selectTab(0)
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(2048)
            val url = DownloadFormatUtils.extractFirstHttpUrl(sharedText) ?: return
            selectTab(0, loadIfNeeded = false)
            loadUrlInBrowser(url)
            if (downloader.isAvailable) {
                etDownloadUrl.setText(url)
                Toast.makeText(
                    this,
                    "Link dibuka di Browser. Ketuk tombol Unduh bulat di kanan bawah kapan saja.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(this, "Link dibuka di Browser UraiNada Lite.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun readClipboardText(): String? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
    }

    private fun formatThrowableDetail(t: Throwable, maxLen: Int = 180): String {
        val root = t.cause ?: t
        val raw = root.message?.trim().orEmpty()
        val lastLine = raw.lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
        return if (lastLine.isNotEmpty()) {
            lastLine.take(maxLen)
        } else {
            "${t.javaClass.simpleName} (${root.javaClass.simpleName})".take(maxLen)
        }
    }

    private fun cleanupOrphanedTempCaches() {
        engineExecutor.execute {
            runCatching {
                if (activeDownloadJobId != null) return@runCatching
                val cutoff = System.currentTimeMillis() - 2L * 60L * 60L * 1000L
                val dlRoot = File(applicationContext.cacheDir, "urainada_dl")
                dlRoot.listFiles()?.forEach { dir ->
                    if (dir.lastModified() in 1 until cutoff) {
                        runCatching { dir.deleteRecursively() }
                    }
                }
                applicationContext.cacheDir.listFiles()?.forEach { f ->
                    if (f.isDirectory && f.name.startsWith("urainada_direct_") && f.lastModified() in 1 until cutoff) {
                        runCatching { f.deleteRecursively() }
                    }
                }
            }
        }
    }

    private fun warmUpDownloaderEngine() {
        engineExecutor.execute {
            runCatching {
                downloader.ensureInitialized(applicationContext)
                var ver = downloader.getEngineVersion(applicationContext)
                latestEngineVersionLabel = "Versi yt-dlp: $ver · Siap"

                // Auto-update bundled yt-dlp (2025.11.12) silently on first run or every 72 hours
                // so YouTube cipher / 403 Forbidden fixes apply automatically without manual clicks.
                val prefs = applicationContext.getSharedPreferences("urainada_pro_engine_v1", Context.MODE_PRIVATE)
                val lastUpd = prefs.getLong("last_auto_update_ms", 0L)
                val now = System.currentTimeMillis()
                if (now - lastUpd > 72L * 60L * 60L * 1000L) {
                    val (ok, _) = downloader.updateEngine(applicationContext, nightly = true)
                    if (ok) {
                        prefs.edit().putLong("last_auto_update_ms", now).apply()
                        ver = downloader.getEngineVersion(applicationContext)
                        latestEngineVersionLabel = "Versi yt-dlp: $ver · Siap"
                    }
                }
            }.onFailure { err ->
                val detail = formatThrowableDetail(err, 90)
                latestEngineVersionLabel = "Mesin belum siap: $detail"
            }
        }
    }

    private fun triggerEngineUpdate(nightly: Boolean) {
        if (!downloader.isAvailable || isUpdatingEngine) return
        isUpdatingEngine = true
        val tag = if (nightly) "Nightly" else "Stable"
        latestEngineVersionLabel = "Memeriksa pembaruan yt-dlp ($tag)..."
        Toast.makeText(this, "Memeriksa pembaruan yt-dlp ($tag) dari GitHub...", Toast.LENGTH_SHORT).show()

        engineExecutor.execute {
            val (ok, msg) = downloader.updateEngine(applicationContext, nightly)
            val ver = downloader.getEngineVersion(applicationContext)
            latestEngineVersionLabel = if (ok) "Versi yt-dlp: $ver · Siap" else "Versi yt-dlp: $ver"
            runOnUiThread {
                isUpdatingEngine = false
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun currentWebViewCookie(url: String): String? =
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

    private fun currentWebViewUserAgent(): String =
        if (FxRepository.getState().desktopMode) UA_DESKTOP else UA_MOBILE_CLEAN

    private fun prepareDownloadRequestContext(pageUrl: String, pageTitle: String?, mediaUrl: String) {
        val cookie = currentWebViewCookie(mediaUrl) ?: currentWebViewCookie(pageUrl)
        downloader.setRequestContext(pageUrl, cookie, currentWebViewUserAgent(), pageTitle)
    }

    private fun analyzeFromDownloadTab() {
        // Manual paste: no browser session context, so clear any stale Referer/Cookie from a previous page
        downloader.setRequestContext(null, null, null, null)
        startAnalyzeAndShowSheet(etDownloadUrl.text?.toString().orEmpty(), null)
    }

    private fun handleAdaptiveBrowserDownload() {
        if (!downloader.isAvailable || browserTabs.isEmpty()) return
        val tab = activeBrowserTab
        val currentUrl = tab.url.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?: tab.webView.url?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?: etUrlBar.text?.toString()?.trim().orEmpty()
        if (currentUrl.isBlank()) {
            Toast.makeText(this, "Buka dulu halaman YouTube / audio yang mau diunduh.", Toast.LENGTH_SHORT).show()
            return
        }
        etDownloadUrl.setText(currentUrl)
        prepareDownloadRequestContext(currentUrl, tab.webView.title ?: tab.title, currentUrl)

        if (WebPageMediaScanner.isKnownVideoPlatform(currentUrl)) {
            startAnalyzeAndShowSheet(currentUrl, null)
            return
        }

        tab.webView.evaluateJavascript(WebPageMediaScanner.SCAN_PAGE_MEDIA_JS) { rawJson ->
            if (isFinishing || isDestroyed) return@evaluateJavascript
            val scan = WebPageMediaScanner.parseJsScanOutput(
                rawJsResult = rawJson,
                pageUrl = currentUrl,
                interceptedStreams = tab.getCapturedStreamsNewestFirst()
            )
            val deduped = deduplicateDirectMedia(scan.directMedia)
            if (deduped.isEmpty()) {
                startAnalyzeAndShowSheet(currentUrl, scan)
                return@evaluateJavascript
            }

            // Auto-select without any popup when:
            // 1) A specific video/audio element is currently playing, OR
            // 2) Only 1 unique media stream exists on the page (after collapsing HLS master + variant playlists).
            val autoChosen: DetectedDirectMedia? = when {
                scan.playingUrl.isNotBlank() -> {
                    deduped.firstOrNull { it.url == scan.playingUrl }
                        ?: deduped.firstOrNull { it.url.substringBefore('?') == scan.playingUrl.substringBefore('?') }
                        ?: deduped.first()
                }
                deduped.size == 1 -> deduped.first()
                scan.hasPlayingElement && deduped.all { it.url.lowercase(Locale.US).contains(".m3u8") } -> deduped.first()
                else -> null
            }

            if (autoChosen != null) {
                dispatchChosenDirectMedia(autoChosen, scan)
            } else {
                showDirectMediaPicker(scan.copy(directMedia = deduped))
            }
        }
    }

    /**
     * Collapses duplicate HLS playlists (e.g., master.m3u8 + index-v1-a1.m3u8 from the same video folder)
     * into a single best entry so single-video pages never prompt the user with duplicate "Stream HLS" rows.
     */
    private fun deduplicateDirectMedia(raw: List<DetectedDirectMedia>): List<DetectedDirectMedia> {
        if (raw.size <= 1) return raw
        val byKey = LinkedHashMap<String, DetectedDirectMedia>()
        fun hlsPriority(u: String): Int {
            val low = u.lowercase(Locale.US).substringBefore('?')
            return when {
                low.contains("master") || low.contains("playlist") || low.contains("manifest") -> 3
                low.contains("1080") || low.contains("720") -> 2
                else -> 1
            }
        }
        for (item in raw) {
            val clean = item.url.substringBefore('?').substringBefore('#')
            val isHls = clean.lowercase(Locale.US).endsWith(".m3u8")
            val key = if (isHls) {
                // Group master + variant playlists in the same directory as one video
                "hls:" + clean.substringBeforeLast('/')
            } else {
                clean
            }
            val prev = byKey[key]
            if (prev == null || (isHls && hlsPriority(item.url) > hlsPriority(prev.url))) {
                byKey[key] = item
            }
        }
        return byKey.values.toList()
    }

    private fun dispatchChosenDirectMedia(chosen: DetectedDirectMedia, scan: PageScanResult) {
        prepareDownloadRequestContext(scan.pageUrl, scan.pageTitle, chosen.url)
        if (chosen.url.lowercase(Locale.US).contains(".m3u8")) {
            startAnalyzeAndShowSheet(chosen.url, scan)
        } else {
            runWithStoragePermission {
                startDirectMediaDownload(chosen, scan.pageTitle, scan.pageUrl)
            }
        }
    }

    private fun showDirectMediaPicker(scan: PageScanResult) {
        val list = scan.directMedia
        if (list.isEmpty()) return
        val labels = list.mapIndexed { idx, m ->
            val tail = m.url.substringBefore('?').substringAfterLast('/').take(26)
            val suffix = if (tail.isNotBlank()) " · $tail" else ""
            "${idx + 1}. ${m.label} (${m.ext.uppercase(Locale.US)})$suffix"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Pilih Video / Audio di Halaman Ini")
            .setItems(labels) { _, which ->
                dispatchChosenDirectMedia(list[which], scan)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun openDownloadOptionsSheet(analysis: MediaAnalysis) {
        if (isFinishing || isDestroyed) return
        DownloadSheetDialog(
            context = this,
            analysis = analysis,
            currentFxState = FxRepository.getState()
        ) { option, videoContainer, applyFx, fxState, fxLabel ->
            runWithStoragePermission {
                startDownloadJob(
                    analysis = analysis,
                    option = option,
                    videoContainer = videoContainer,
                    applyFx = applyFx,
                    fxState = fxState,
                    fxLabel = fxLabel
                )
            }
        }.show()
    }

    private fun buildFluteLoadingDialog(onCancel: () -> Unit): Dialog {
        val d = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val pal = FxRepository.getState().palette

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener { onCancel() }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#16181D"))
                setStroke(dp(1), Color.parseColor("#2A2F3A"))
            }
            setPadding(dp(24), dp(20), dp(24), dp(16))
        }

        val fluteView = FluteLoadingView(this).apply {
            setAccentColor(pal.accentTextColor)
            layoutParams = LinearLayout.LayoutParams(dp(186), dp(82))
        }
        card.addView(fluteView)

        card.addView(TextView(this).apply {
            text = "Tunggu sebentar..."
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 13.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        })

        card.addView(TextView(this).apply {
            text = "Batal"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 11.5f
            setPadding(dp(18), dp(6), dp(18), dp(6))
            background = makePillBg(Color.parseColor("#1E2128"), Color.parseColor("#2E3440"), 10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
            setOnClickListener {
                onCancel()
                dialog.dismiss()
            }
        })

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(260), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        return dialog
    }

    private fun startAnalyzeAndShowSheet(rawUrl: String, pageScan: PageScanResult?) {
        if (!downloader.isAvailable) return
        val extracted = DownloadFormatUtils.extractFirstHttpUrl(rawUrl)
            ?: rawUrl.trim().takeIf { it.isNotEmpty() }?.let {
                if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it"
            }

        if (extracted.isNullOrBlank()) {
            Toast.makeText(this, "Masukkan atau tempel tautan terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }

        // Instant 0ms open if this exact URL was already analyzed recently
        downloader.peekCachedAnalysis(extracted)?.let { cached ->
            openDownloadOptionsSheet(cached)
            return
        }

        val cancelled = AtomicBoolean(false)
        val loadingDialog = buildFluteLoadingDialog { cancelled.set(true) }
        activeLoadingDialog?.let { prev -> runCatching { if (prev.isShowing) prev.dismiss() } }
        activeLoadingDialog = loadingDialog
        loadingDialog.show()

        analysisExecutor.execute {
            try {
                val analysis = downloader.analyzeUrl(applicationContext, extracted)
                runOnUiThread {
                    if (activeLoadingDialog === loadingDialog) activeLoadingDialog = null
                    runCatching { if (loadingDialog.isShowing) loadingDialog.dismiss() }
                    if (cancelled.get() || isFinishing || isDestroyed) return@runOnUiThread
                    openDownloadOptionsSheet(analysis)
                }
            } catch (e: Throwable) {
                val cleanErr = formatThrowableDetail(e, 220)
                runOnUiThread {
                    if (activeLoadingDialog === loadingDialog) activeLoadingDialog = null
                    runCatching { if (loadingDialog.isShowing) loadingDialog.dismiss() }
                    if (cancelled.get() || isFinishing || isDestroyed) return@runOnUiThread

                    AlertDialog.Builder(this)
                        .setTitle("Gagal Menganalisa Tautan")
                        .setMessage(
                            if (WebPageMediaScanner.isKnownVideoPlatform(extracted) && extracted.contains("youtu", true)) {
                                "$cleanErr\n\nJika YouTube baru saja mengganti sistem enkripsinya, ketuk Perbarui Mesin Unduh di bawah lalu coba lagi."
                            } else {
                                "$cleanErr\n\nSitus ini mungkin butuh sesi login atau tautan stream sudah kedaluwarsa. Buka halaman videonya di Browser UraiNada lalu ketuk tombol Unduh bulat lagi."
                            }
                        )
                        .setPositiveButton("Perbarui Mesin Unduh") { _, _ ->
                            triggerEngineUpdate(nightly = true)
                        }
                        .setNegativeButton("Tutup", null)
                        .show()
                }
            }
        }
    }

    private fun runWithStoragePermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pendingStorageDownloadAction = action
            legacyStoragePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            action()
        }
    }

    private fun startDirectMediaDownload(media: DetectedDirectMedia, pageTitle: String, referer: String?) {
        if (activeDownloadJobId != null) {
            Toast.makeText(this, "Masih ada unduhan berjalan. Tunggu selesai atau batalkan dulu.", Toast.LENGTH_SHORT).show()
            selectTab(2)
            return
        }

        val jobId = "dir_${UUID.randomUUID().toString().take(8)}"
        activeDownloadJobId = jobId
        activeCustomCancelFlag.set(false)
        selectTab(2)

        cardActiveDownload.visibility = View.VISIBLE
        tvActiveDlTitle.text = pageTitle
        pbActiveDl.isIndeterminate = false
        pbActiveDl.progress = 3
        tvActiveDlStage.text = "Menghubungkan stream media..."
        tvActiveDlDetail.text = "3%"

        val cookie = currentWebViewCookie(media.url) ?: referer?.let { currentWebViewCookie(it) }
        val ua = currentWebViewUserAgent()
        FloatingFxService.startAudioKeepAlive(this)

        downloadExecutor.execute {
            try {
                val rec = DirectStreamDownloader.downloadDirectStream(
                    context = applicationContext,
                    media = media,
                    pageTitle = pageTitle,
                    referer = referer,
                    cookie = cookie,
                    userAgent = ua,
                    isCancelled = { activeCustomCancelFlag.get() }
                ) { pct, stage, detail ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        pbActiveDl.progress = pct.coerceIn(0, 100)
                        tvActiveDlStage.text = stage
                        tvActiveDlDetail.text = "$pct% · $detail"
                    }
                }
                runOnUiThread {
                    activeDownloadJobId = null
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    cardActiveDownload.visibility = View.GONE
                    renderDownloadHistory()
                    Toast.makeText(
                        this,
                        "Selesai! Tersimpan di ${rec.savedPathLabel}/${rec.fileName}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Throwable) {
                val cancelled = e is InterruptedException || activeCustomCancelFlag.get()
                val msg = if (cancelled) "Unduhan dibatalkan." else "Gagal mengunduh stream: ${formatThrowableDetail(e, 140)}"
                runOnUiThread {
                    activeDownloadJobId = null
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    pbActiveDl.isIndeterminate = false
                    cardActiveDownload.visibility = View.GONE
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun startDownloadJob(
        analysis: MediaAnalysis,
        option: FormatOption,
        videoContainer: String,
        applyFx: Boolean,
        fxState: FxState,
        fxLabel: String
    ) {
        if (activeDownloadJobId != null) {
            Toast.makeText(
                this,
                "Masih ada unduhan yang berjalan. Tunggu selesai atau batalkan dulu.",
                Toast.LENGTH_SHORT
            ).show()
            selectTab(2)
            return
        }

        val jobId = "dl_${UUID.randomUUID().toString().take(8)}"
        activeDownloadJobId = jobId
        activeCustomCancelFlag.set(false)
        selectTab(2)

        cardActiveDownload.visibility = View.VISIBLE
        tvActiveDlTitle.text = analysis.title
        pbActiveDl.isIndeterminate = true
        tvActiveDlStage.text = "Menyiapkan stream media..."
        tvActiveDlDetail.text = option.qualityLabel

        FloatingFxService.startAudioKeepAlive(this)

        downloadExecutor.execute {
            try {
                val record = downloader.downloadMedia(
                    context = applicationContext,
                    analysis = analysis,
                    option = option,
                    videoContainer = videoContainer,
                    applyFx = applyFx,
                    fxState = fxState,
                    fxLabel = fxLabel,
                    jobId = jobId
                ) { pct, stage, detail ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (pct < 0) {
                            pbActiveDl.isIndeterminate = true
                            tvActiveDlStage.text = stage
                            tvActiveDlDetail.text = detail.ifBlank { "Menyiapkan..." }
                        } else {
                            pbActiveDl.isIndeterminate = false
                            pbActiveDl.progress = pct.coerceIn(0, 100)
                            tvActiveDlStage.text = stage
                            tvActiveDlDetail.text = if (detail.isNotBlank()) "$pct% · $detail" else "$pct%"
                        }
                    }
                }
                runOnUiThread {
                    activeDownloadJobId = null
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    pbActiveDl.isIndeterminate = false
                    cardActiveDownload.visibility = View.GONE
                    renderDownloadHistory()
                    Toast.makeText(
                        this,
                        "Selesai! Tersimpan di ${record.savedPathLabel}/${record.fileName}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Throwable) {
                val cancelled = e is InterruptedException ||
                    activeCustomCancelFlag.get() ||
                    e.javaClass.simpleName.contains("Canceled", true)
                val msg = if (cancelled) {
                    "Unduhan dibatalkan."
                } else {
                    "Unduhan gagal: ${formatThrowableDetail(e, 160)}"
                }
                runOnUiThread {
                    activeDownloadJobId = null
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    pbActiveDl.isIndeterminate = false
                    cardActiveDownload.visibility = View.GONE
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun renderDownloadHistory() {
        if (!downloader.isAvailable) return
        val state = FxRepository.getState()
        val pal = state.palette
        val records = DownloadHistoryStore.getAll(this)
        tvHistoryCount.text = "Unduhan (${records.size})"
        tvHistoryFolderPath.text = DownloadHistoryStore.displayLocationLabel(state.downloadLocation)
        btnOpenDlFolder.imageTintList = ColorStateList.valueOf(pal.accentTextColor)
        btnClearDlHistory.imageTintList = ColorStateList.valueOf(Color.parseColor("#F87171"))
        btnDlPasteClipboard.imageTintList = ColorStateList.valueOf(Color.parseColor("#9CA3AF"))

        val dlTabLabel = if (records.isEmpty()) "Unduhan" else "Unduh (${records.size})"
        tvNavDownloads.text = dlTabLabel
        landTabDownloads.text = dlTabLabel
        btnClearDlHistory.visibility = if (records.isEmpty()) View.GONE else View.VISIBLE
        tvHistoryEmpty.visibility = if (records.isEmpty()) View.VISIBLE else View.GONE

        downloadHistoryContainer.removeAllViews()
        val dateFmt = SimpleDateFormat("dd MMM", Locale.getDefault())
        val textMain = Color.parseColor("#F4F5F7")
        val textMuted = Color.parseColor("#9CA3AF")
        val dividerColor = Color.parseColor("#1D212A")

        records.forEachIndexed { idx, rec ->
            val isVideo = rec.mimeType.startsWith("video/", ignoreCase = true)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(11), dp(2), dp(11))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setOnClickListener { openDownloadedRecord(rec) }
            }

            // Left: Clean 42dp rounded media-type thumbnail icon
            val iconFill = if (isVideo) Color.parseColor("#2410B981") else pal.accentSoftColor
            val iconTint = if (isVideo) Color.parseColor("#10B981") else pal.accentTextColor
            val ivType = ImageView(this).apply {
                setImageResource(if (isVideo) R.drawable.ic_video_file else R.drawable.ic_music_note)
                imageTintList = ColorStateList.valueOf(iconTint)
                background = makePillBg(iconFill, Color.TRANSPARENT, 11)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                    marginEnd = dp(12)
                }
            }
            row.addView(ivType)

            // Center: Clean 2-line title + compact single metadata line
            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
            }
            infoCol.addView(TextView(this).apply {
                text = rec.title
                setTextColor(textMain)
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })

            val parts = ArrayList<String>()
            if (rec.formatBadge.isNotBlank()) parts.add(rec.formatBadge)
            if (rec.fxSummary.isNotBlank() && rec.fxSummary != "Asli") parts.add(rec.fxSummary)
            parts.add(DownloadFormatUtils.formatExactBytes(rec.sizeBytes))
            if (rec.timestampMs > 0L) parts.add(dateFmt.format(Date(rec.timestampMs)))

            infoCol.addView(TextView(this).apply {
                text = parts.joinToString(" · ")
                setTextColor(textMuted)
                textSize = 11f
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(3) }
            })
            row.addView(infoCol)

            // Right 1: Quick Folder icon (opens exact storage folder on phone)
            val btnFolder = ImageView(this).apply {
                setImageResource(R.drawable.ic_folder)
                imageTintList = ColorStateList.valueOf(textMuted)
                contentDescription = "Buka Folder"
                setPadding(dp(7), dp(7), dp(7), dp(7))
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                setOnClickListener {
                    DownloadHistoryStore.openDownloadFolder(this@MainActivity, rec.savedPathLabel)
                }
            }
            row.addView(btnFolder)

            // Right 2: Subtle overflow menu (Putar / Buka Folder / Bagikan / Hapus)
            val btnMore = ImageView(this).apply {
                setImageResource(R.drawable.ic_more_vert)
                imageTintList = ColorStateList.valueOf(textMuted)
                contentDescription = "Opsi File"
                setPadding(dp(7), dp(7), dp(7), dp(7))
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                setOnClickListener { anchor ->
                    val popup = PopupMenu(this@MainActivity, anchor)
                    popup.menu.add(0, 1, 0, "Putar / Buka")
                    popup.menu.add(0, 2, 1, "Buka Folder (${rec.savedPathLabel})")
                    popup.menu.add(0, 3, 2, "Bagikan")
                    popup.menu.add(0, 4, 3, "Hapus")
                    popup.setOnMenuItemClickListener { item ->
                        when (item.itemId) {
                            1 -> openDownloadedRecord(rec)
                            2 -> DownloadHistoryStore.openDownloadFolder(this@MainActivity, rec.savedPathLabel)
                            3 -> shareDownloadedRecord(rec)
                            4 -> promptDeleteRecord(rec)
                        }
                        true
                    }
                    popup.show()
                }
            }
            row.addView(btnMore)

            downloadHistoryContainer.addView(row)
            if (idx < records.lastIndex) {
                downloadHistoryContainer.addView(View(this).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                        marginStart = dp(54)
                    }
                })
            }
        }
    }

    private fun openDownloadedRecord(rec: DownloadRecord) {
        if (rec.contentUri.isBlank()) {
            Toast.makeText(this, "File tidak ditemukan di perangkat.", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(rec.contentUri), rec.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Buka dengan..."))
        }.onFailure {
            Toast.makeText(this, "Tidak ada aplikasi pemutar/penampil atau file sudah dipindah.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareDownloadedRecord(rec: DownloadRecord) {
        if (rec.contentUri.isBlank()) return
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = rec.mimeType
                putExtra(Intent.EXTRA_STREAM, Uri.parse(rec.contentUri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Bagikan ${rec.fileName}"))
        }.onFailure {
            Toast.makeText(this, "Gagal membagikan file.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun promptDeleteRecord(rec: DownloadRecord) {
        AlertDialog.Builder(this)
            .setTitle("Hapus Unduhan")
            .setMessage(rec.fileName)
            .setPositiveButton("Hapus Riwayat & File") { _, _ ->
                DownloadHistoryStore.removeRecord(this, rec.id, deleteUnderlyingFile = true)
                renderDownloadHistory()
            }
            .setNeutralButton("Riwayat Saja") { _, _ ->
                DownloadHistoryStore.removeRecord(this, rec.id, deleteUnderlyingFile = false)
                renderDownloadHistory()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun exitWebFullscreen() {
        val view = customFullscreenView ?: return
        runCatching { fullscreenWebContainer.removeView(view) }
        fullscreenWebContainer.visibility = View.GONE
        customFullscreenView = null
        val cb = customViewCallback
        customViewCallback = null
        runCatching { cb?.onCustomViewHidden() }

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
        requestedOrientation = if (FxRepository.getState().landscapeMode) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customFullscreenView != null) {
                    exitWebFullscreen()
                } else if (activeTab == 0 && handleBrowserBack()) {
                    return
                } else if (activeTab != 0) {
                    selectTab(0)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                getSharedPreferences("urainada_perm_v1", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("notif_perm_asked", true)
                    .apply()
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun toggleFloatingBubble() {
        if (FloatingFxService.isBubbleVisible) {
            val intent = Intent(this, FloatingFxService::class.java).apply {
                action = FloatingFxService.ACTION_HIDE_OVERLAY
            }
            runCatching { startService(intent) }
            return
        }

        val state = FxRepository.getState()
        val hasOverlayPerm = Settings.canDrawOverlays(this)

        // Show crisp 1-time info dialog on first enable (combined cleanly with overlay permission if needed)
        if (!state.floatingHintShown || !hasOverlayPerm) {
            val permLine = if (!hasOverlayPerm) {
                "\n\nAndroid juga mewajibkan izin 'Tampilkan di atas aplikasi lain' agar bola kontrol bisa melayang."
            } else {
                ""
            }
            AlertDialog.Builder(this)
                .setTitle("Info Jendela Mengambang")
                .setMessage(
                    "Di aplikasi luar (Spotify, YouTube, TikTok), fitur Tempo, Slowed & Nightcore otomatis nonaktif dan kualitas efek bergantung sistem HP. Untuk efek lengkap & kualitas terbaik, putar musik langsung lewat Browser UraiNada.$permLine"
                )
                .setPositiveButton("Mengerti, Aktifkan") { _, _ ->
                    FxRepository.update(this) { it.copy(floatingHintShown = true) }
                    if (!Settings.canDrawOverlays(this)) {
                        pendingBubbleAfterPermission = true
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    } else {
                        FloatingFxService.startWithBubble(this)
                        Toast.makeText(
                            this,
                            "Jendela Mengambang aktif! Ketuk bola di tepi layar atau seret ke × untuk menutup.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                .setNegativeButton("Batal", null)
                .show()
            return
        }

        FloatingFxService.startWithBubble(this)
        Toast.makeText(
            this,
            "Jendela Mengambang aktif! Ketuk bola di tepi layar atau seret ke × untuk menutup.",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun applyOrientation(landscape: Boolean) {
        requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun selectTab(index: Int, animate: Boolean = true, loadIfNeeded: Boolean = true) {
        val safeIndex = if (index == 2 && !downloader.isAvailable) 0 else index
        val previousTab = activeTab
        val tabChanged = safeIndex != previousTab
        activeTab = safeIndex

        val allPanels = listOf(panelBrowserTab, panelFxTab, panelDownloadsTab)
        val targetPanel = when (safeIndex) {
            1 -> panelFxTab
            2 -> if (downloader.isAvailable) panelDownloadsTab else panelBrowserTab
            else -> panelBrowserTab
        }

        for (p in allPanels) {
            p.animate().cancel()
            if (p != targetPanel) {
                p.visibility = View.GONE
                p.alpha = 1f
                p.translationX = 0f
                p.translationY = 0f
            }
        }

        targetPanel.visibility = View.VISIBLE
        if (animate && tabChanged) {
            val dir = if (safeIndex > previousTab) 1f else -1f
            val offset = dp(14).toFloat() * dir
            targetPanel.alpha = 0f
            targetPanel.translationX = offset
            targetPanel.translationY = 0f
            targetPanel.animate()
                .alpha(1f)
                .translationX(0f)
                .translationY(0f)
                .setDuration(180L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        } else {
            targetPanel.alpha = 1f
            targetPanel.translationX = 0f
            targetPanel.translationY = 0f
        }

        if (safeIndex == 0 && loadIfNeeded && browserTabs.isNotEmpty() && !activeBrowserTab.hasLoaded) {
            val targetUrl = activeBrowserTab.url.takeIf {
                it.startsWith("http://", true) || it.startsWith("https://", true)
            } ?: URL_YT_MUSIC
            loadUrlInTab(activeBrowserTab, targetUrl)
        }
        if (safeIndex == 2 && downloader.isAvailable) {
            renderDownloadHistory()
        }
        val pal = FxRepository.getState().palette
        renderBottomNav(pal, animateSelection = animate && tabChanged)
        renderBrowserChromeToggle(pal)
    }

    private fun renderBrowserChromeToggle(pal: PaletteTheme) {
        val onBrowser = activeTab == 0
        browserChromeContainer.visibility = if (onBrowser && !browserBarsHidden) View.VISIBLE else View.GONE
        btnRestoreBrowserBars.visibility = if (onBrowser && browserBarsHidden) View.VISIBLE else View.GONE
        if (onBrowser && browserBarsHidden) {
            btnRestoreBrowserBars.text = if (isCurrentScreenLandscape()) "Tampilkan Bar" else "Bar"
            btnRestoreBrowserBars.background = makePillBg(pal.accentSoftColor, pal.accentColor, 9)
            btnRestoreBrowserBars.setTextColor(pal.accentTextColor)
        }
    }

    private fun renderBottomNav(pal: PaletteTheme, animateSelection: Boolean = false) {
        val muted = Color.parseColor("#8A93A4")

        fun styleItem(pill: View, iv: ImageView, tv: TextView, selected: Boolean) {
            pill.animate().cancel()
            iv.animate().cancel()
            val color = if (selected) pal.accentTextColor else muted
            iv.imageTintList = ColorStateList.valueOf(color)
            tv.setTextColor(color)

            if (selected) {
                pill.background = makePillBg(pal.accentSoftColor, Color.TRANSPARENT, 14)
                if (animateSelection) {
                    pill.scaleX = 0.52f
                    pill.alpha = 0f
                    pill.animate()
                        .scaleX(1f)
                        .alpha(1f)
                        .setDuration(180L)
                        .setInterpolator(DecelerateInterpolator(1.6f))
                        .start()

                    iv.scaleX = 0.88f
                    iv.scaleY = 0.88f
                    iv.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(2.0f))
                        .start()
                } else {
                    pill.scaleX = 1f
                    pill.alpha = 1f
                    iv.scaleX = 1f
                    iv.scaleY = 1f
                }
            } else {
                pill.background = null
                pill.scaleX = 1f
                pill.alpha = 0f
                iv.scaleX = 1f
                iv.scaleY = 1f
            }
        }

        styleItem(navPillBrowser, ivNavBrowser, tvNavBrowser, activeTab == 0)
        styleItem(navPillFx, ivNavFx, tvNavFx, activeTab == 1)
        if (downloader.isAvailable) {
            styleItem(navPillDownloads, ivNavDownloads, tvNavDownloads, activeTab == 2)
        }

        fun styleLandTab(tv: TextView, selected: Boolean) {
            if (selected) {
                tv.background = makePillBg(pal.accentSoftColor, pal.accentColor, 8)
                tv.setTextColor(pal.accentTextColor)
            } else {
                tv.background = null
                tv.setTextColor(muted)
            }
        }
        styleLandTab(landTabBrowser, activeTab == 0)
        styleLandTab(landTabFx, activeTab == 1)
        if (downloader.isAvailable) {
            styleLandTab(landTabDownloads, activeTab == 2)
        }
    }

    private var pendingAutoPlayTabId: String? = null

    private inner class WebMediaJsBridge(private val tabId: String) {
        @JavascriptInterface
        fun onMediaUpdate(rawJson: String?) {
            if (rawJson.isNullOrBlank() || rawJson.length > 8192) return
            runCatching {
                val obj = JSONObject(rawJson)
                val hasMedia = obj.optBoolean("hasMedia", false)
                val isPlaying = obj.optBoolean("isPlaying", false)
                val now = System.currentTimeMillis()
                val tab = synchronized(browserTabs) { browserTabs.firstOrNull { it.id == tabId } }
                if (tab != null) {
                    if (isPlaying == tab.lastBridgePlayingState && (now - tab.lastBridgeReportMs) < 120L) {
                        return
                    }
                    tab.lastBridgeReportMs = now
                    tab.lastBridgePlayingState = isPlaying
                }

                val title = obj.optString("title", "").trim().take(160)
                val artist = obj.optString("artist", "").trim().take(110)
                val artwork = obj.optString("artwork", "").trim().take(1024)
                val durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L)
                val positionMs = obj.optLong("positionMs", 0L).coerceAtLeast(0L)
                val loopOne = obj.optBoolean("loopOne", false)
                val pageUrl = obj.optString("pageUrl", "").trim().take(1024)

                if (tab != null && title.isNotEmpty() && !tab.isPendingPopup) {
                    tab.title = title
                }

                // Multi-tab media ownership: keep Tab 1's playing music on Lock Screen while browsing Tab 2
                val owner = mediaOwnerTabId
                val shouldPublishMedia = when {
                    hasMedia && isPlaying -> {
                        mediaOwnerTabId = tabId
                        true
                    }
                    hasMedia -> {
                        if (owner == null || owner == tabId || !BrowserMediaBridge.webMedia.isPlaying) {
                            mediaOwnerTabId = tabId
                            true
                        } else {
                            false
                        }
                    }
                    else -> {
                        if (owner == tabId) {
                            mediaOwnerTabId = null
                            true
                        } else {
                            false
                        }
                    }
                }

                if (shouldPublishMedia) {
                    val safeBridgeUrl = tab?.url ?: ""
                    BrowserMediaBridge.updateWebMedia(
                        ActiveWebMedia(
                            hasMedia = hasMedia,
                            isPlaying = isPlaying,
                            title = title,
                            artist = artist,
                            artworkUrl = artwork,
                            durationMs = durationMs,
                            positionMs = positionMs,
                            loopOne = loopOne,
                            pageUrl = if (!isDifferentSite(pageUrl, safeBridgeUrl)) pageUrl else safeBridgeUrl,
                            updatedAtMs = now
                        )
                    )
                }

                val isHttpUrl = pageUrl.startsWith("http://", true) || pageUrl.startsWith("https://", true)
                val candidateUrlChange = tab != null && !tab.isPendingPopup && isHttpUrl && pageUrl != tab.url

                if (candidateUrlChange || (isPlaying && !FloatingFxService.isServiceRunning)) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (candidateUrlChange && tab != null && !tab.isPendingPopup) {
                            // Anti-Phishing URL Bar Verification: only accept JS-reported pageUrl if same site as real WebView URL
                            val realWebUrl = tab.webView.url.orEmpty()
                            val prevTabUrl = tab.url
                            val trustedSameSite = realWebUrl.isNotBlank() && !isDifferentSite(pageUrl, realWebUrl)
                            if (trustedSameSite && pageUrl != prevTabUrl) {
                                recordTabHistory(tab, pageUrl, prevTabUrl)
                                tab.url = pageUrl
                                if (!FxRepository.getState().adBlockEnabled ||
                                    !AdBlockEngine.shouldBlockNavigation(Uri.parse(pageUrl), prevTabUrl)
                                ) {
                                    BrowserSessionStore.recordVisit(this@MainActivity, pageUrl, tab.title)
                                }
                                persistBrowserSession()
                                if (browserTabs.isNotEmpty() && tab.id == activeBrowserTab.id) {
                                    currentBrowserUrl = pageUrl
                                    BrowserMediaBridge.updateBrowserUrl(pageUrl)
                                    if (!etUrlBar.hasFocus()) {
                                        etUrlBar.setText(pageUrl)
                                    }
                                    renderActiveBookmark(pageUrl, FxRepository.getState().palette)
                                }
                            }
                        }
                        if (isPlaying && !FloatingFxService.isServiceRunning) {
                            FloatingFxService.startAudioKeepAlive(this@MainActivity)
                        }
                    }
                }
            }
        }
    }

    private fun performContextualSearch(query: String, site: ActiveSiteKind, autoPlayTop: Boolean) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || browserTabs.isEmpty()) return
        val state = FxRepository.getState()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")

        val extracted = DownloadFormatUtils.extractFirstHttpUrl(trimmed)
        val looksLikeDomain = !trimmed.contains(' ') &&
            trimmed.contains('.') &&
            !trimmed.startsWith('.') &&
            !trimmed.endsWith('.')

        val rawTarget = if (site == ActiveSiteKind.WEB) {
            when {
                extracted != null -> extracted
                looksLikeDomain -> "https://$trimmed"
                else -> "https://www.google.com/search?q=$encoded"
            }
        } else {
            when (site) {
                ActiveSiteKind.YT_MUSIC -> "https://music.youtube.com/search?q=$encoded"
                ActiveSiteKind.YOUTUBE -> "https://m.youtube.com/results?search_query=$encoded"
                ActiveSiteKind.SOUNDCLOUD -> "https://m.soundcloud.com/search?q=$encoded"
                ActiveSiteKind.TIKTOK -> "https://www.tiktok.com/search?q=$encoded"
                ActiveSiteKind.INSTAGRAM -> "https://www.instagram.com/explore/search/keyword/?q=$encoded"
                ActiveSiteKind.WEB -> "https://www.google.com/search?q=$encoded"
            }
        }

        // For silent background auto-play, reuse an existing tab on that music site so browsing tabs stay untouched
        val targetTab = if (autoPlayTop && site.supportsAutoPlay) {
            browserTabs.firstOrNull { BrowserMediaBridge.detectActiveSite(it.url) == site }
                ?: activeBrowserTab
        } else {
            activeBrowserTab
        }

        if (autoPlayTop && site.supportsAutoPlay) {
            pendingAutoPlayTopSite = site
            pendingAutoPlayTabId = targetTab.id
            pendingAutoPlayDeadlineMs = System.currentTimeMillis() + 20_000L
            targetTab.webView.evaluateJavascript(
                "(function(){ window.__URAINADA_USER_PAUSED__=false; window.__URAINADA_AUTOPLAY_RUNNING__=false; try{sessionStorage.setItem('__urainada_autonext_ts', String(Date.now()));}catch(e){} })();",
                null
            )
        } else {
            pendingAutoPlayTopSite = null
            pendingAutoPlayTabId = null
            pendingAutoPlayDeadlineMs = 0L
        }

        val finalTarget = rewriteUrlForDesktopMode(rawTarget, state.desktopMode)
        loadUrlInTab(targetTab, finalTarget)
    }

    private fun maybeTriggerAutoPlayTop(tab: BrowserTab, url: String?) {
        val site = pendingAutoPlayTopSite ?: return
        if (pendingAutoPlayTabId != null && pendingAutoPlayTabId != tab.id) return
        if (System.currentTimeMillis() > pendingAutoPlayDeadlineMs) {
            pendingAutoPlayTopSite = null
            pendingAutoPlayTabId = null
            return
        }
        val curUrl = url.orEmpty().lowercase(Locale.US)
        if (curUrl.contains("/watch?v=") || curUrl.contains("/shorts/")) {
            pendingAutoPlayTopSite = null
            pendingAutoPlayTabId = null
            val kickJs = """
                (function() {
                  window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 9000;
                  var tries = 0;
                  var unmutedOkTicks = 0;
                  function unmuteAndPlay() {
                    tries++;
                    try {
                      var player = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                      var adActive = !!(player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')));
                      var el = (player && player.querySelector('video')) || document.querySelector('video, audio');

                      if (!adActive) {
                        if (player) {
                          if (typeof player.unMute === 'function') player.unMute();
                          if (typeof player.setVolume === 'function') player.setVolume(100);
                        }
                        var unmuteBtns = document.querySelectorAll(
                          '.ytp-unmute, .ytp-unmute-inner, button.ytp-unmute, [aria-label*="Unmute"], [aria-label*="unmute"], [aria-label*="Bunyikan"], [aria-label*="Aktifkan suara"], [aria-label*="Lepas bisu"]'
                        );
                        for (var i = 0; i < unmuteBtns.length; i++) {
                          var ub = unmuteBtns[i];
                          if (ub && ub.offsetParent !== null && typeof ub.click === 'function') {
                            ub.click();
                          }
                        }
                      }

                      if (el) {
                        el.__urainadaShouldPlay = true;
                        if (!adActive) {
                          el.defaultMuted = false;
                          if (el.muted) el.muted = false;
                          if (el.volume < 0.05) el.volume = 1.0;
                        }
                        if (el.paused) {
                          el.play().catch(function(){});
                        }
                        if (!adActive && !el.paused && !el.muted && el.volume > 0.05) {
                          unmutedOkTicks++;
                          if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true);
                        } else {
                          unmutedOkTicks = 0;
                        }
                      }
                    } catch (e) {}
                    if (unmutedOkTicks >= 3 || tries >= 26) {
                      clearInterval(timer);
                    }
                  }
                  unmuteAndPlay();
                  var timer = setInterval(unmuteAndPlay, 320);
                })();
            """.trimIndent()
            tab.webView.evaluateJavascript(kickJs, null)
            return
        }

        val siteKey = site.name
        val autoClickJs = """
            (function() {
              if (window.__URAINADA_AUTOPLAY_RUNNING__) return;
              window.__URAINADA_AUTOPLAY_RUNNING__ = true;
              window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 9000;
              var siteKey = "$siteKey";
              var attempts = 0;
              function isAdContainer(node) {
                return !!(node && node.closest && node.closest('ytm-promoted-video-renderer, ytm-promoted-sparkles-web-renderer, ytd-ad-slot-renderer, ytd-promoted-sparkles-web-renderer'));
              }
              function kickSpaUnmute() {
                var t = 0;
                var iv2 = setInterval(function() {
                  t++;
                  try {
                    var player = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                    var adActive = !!(player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')));
                    if (!adActive && player) {
                      if (typeof player.unMute === 'function') player.unMute();
                      if (typeof player.setVolume === 'function') player.setVolume(100);
                    }
                    var el = document.querySelector('video, audio');
                    if (el && !adActive) {
                      el.__urainadaShouldPlay = true;
                      el.defaultMuted = false;
                      if (el.muted) el.muted = false;
                      if (el.volume < 0.05) el.volume = 1.0;
                      if (el.paused) el.play().catch(function(){});
                      if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true);
                    }
                  } catch (e) {}
                  if (t >= 18) clearInterval(iv2);
                }, 350);
              }
              function isVisibleBox(node) {
                if (!node) return false;
                try {
                  var r = node.getBoundingClientRect();
                  if (r && (r.width > 4 || r.height > 4)) return true;
                } catch (e) {}
                return node.offsetParent !== null;
              }
              function tryPlayTop() {
                attempts++;
                try {
                  if (siteKey === 'YT_MUSIC') {
                    // 1. Primary "Putar / Play" CTA or play button on Top Result card or first song row
                    var playBtns = document.querySelectorAll(
                      'ytmusic-card-shelf-renderer yt-button-renderer button, ytmusic-card-shelf-renderer ytmusic-play-button-renderer, ytmusic-card-shelf-renderer #play-button, ytmusic-responsive-list-item-renderer ytmusic-play-button-renderer, ytmusic-responsive-list-item-renderer #play-button'
                    );
                    for (var i = 0; i < playBtns.length; i++) {
                      var b = playBtns[i];
                      if (!b || isAdContainer(b)) continue;
                      if (b.tagName === 'BUTTON') {
                        var lbl = ((b.getAttribute('aria-label') || '') + ' ' + (b.textContent || '')).toLowerCase();
                        if (lbl.indexOf('putar') === -1 && lbl.indexOf('play') === -1) continue;
                      }
                      if (isVisibleBox(b)) {
                        b.click();
                        var inner = b.querySelector && b.querySelector('button, tp-yt-paper-icon-button, .icon');
                        if (inner) inner.click();
                        window.__URAINADA_AUTOPLAY_RUNNING__ = false;
                        window.__URAINADA_USER_PAUSED__ = false;
                        kickSpaUnmute();
                        return true;
                      }
                    }
                    // 2. Fallback: first song title/watch link inside results
                    var ymLinks = document.querySelectorAll(
                      'ytmusic-card-shelf-renderer a[href*="watch?v="], ytmusic-responsive-list-item-renderer a[href*="watch?v="], a[href*="watch?v="]'
                    );
                    for (var j = 0; j < ymLinks.length; j++) {
                      if (!isAdContainer(ymLinks[j]) && isVisibleBox(ymLinks[j])) {
                        ymLinks[j].click();
                        window.__URAINADA_AUTOPLAY_RUNNING__ = false;
                        window.__URAINADA_USER_PAUSED__ = false;
                        kickSpaUnmute();
                        return true;
                      }
                    }
                  } else if (siteKey === 'YOUTUBE') {
                    var ytLinks = document.querySelectorAll(
                      'ytm-video-with-context-renderer a[href*="/watch?v="], ytd-video-renderer a#video-title[href*="/watch?v="], a[href*="/watch?v="]'
                    );
                    for (var k = 0; k < ytLinks.length; k++) {
                      var a = ytLinks[k];
                      if (a && a.href && !isAdContainer(a)) {
                        window.__URAINADA_AUTOPLAY_RUNNING__ = false;
                        window.__URAINADA_USER_PAUSED__ = false;
                        try { sessionStorage.setItem('__urainada_autonext_ts', String(Date.now())); } catch (e) {}
                        location.href = a.href;
                        return true;
                      }
                    }
                  } else if (siteKey === 'SOUNDCLOUD') {
                    var scBtn = document.querySelector('.sc-button-play, button[aria-label*="Play" i], a.soundTitle__title');
                    if (scBtn) {
                      scBtn.click();
                      window.__URAINADA_AUTOPLAY_RUNNING__ = false;
                      window.__URAINADA_USER_PAUSED__ = false;
                      kickSpaUnmute();
                      return true;
                    }
                  }
                } catch (e) {}
                if (attempts >= 32) {
                  window.__URAINADA_AUTOPLAY_RUNNING__ = false;
                  return true;
                }
                return false;
              }
              if (!tryPlayTop()) {
                var iv = setInterval(function() {
                  if (tryPlayTop()) clearInterval(iv);
                }, 400);
              }
            })();
        """.trimIndent()
        tab.webView.evaluateJavascript(autoClickJs, null)
    }

    private fun executeWebMediaCommand(cmd: WebMediaCommand) {
        if (cmd is WebMediaCommand.SearchInSite) {
            performContextualSearch(cmd.query, cmd.site, cmd.autoPlayTop)
            return
        }
        if (!browserLoadedOnce || browserTabs.isEmpty()) return
        val targetWebView = browserTabs.firstOrNull { it.id == mediaOwnerTabId }?.webView ?: webView
        val js = when (cmd) {
            is WebMediaCommand.Play -> """
                (function(){
                  window.__URAINADA_USER_PAUSED__ = false;
                  window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 4500;
                  var el = window.__URAINADA_ACTIVE_EL__ || document.querySelector('video, audio');
                  if (el) {
                    el.__urainadaShouldPlay = true;
                    if (el.ended) { try { el.currentTime = 0; } catch(e){} }
                    if (el.muted) el.muted = false;
                    if (el.volume < 0.05) el.volume = 1.0;
                    el.play().catch(function(){});
                  }
                  var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                  if (p && typeof p.playVideo === 'function') { try { p.playVideo(); } catch(e){} }
                  if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true);
                })();
            """.trimIndent()
            is WebMediaCommand.Pause -> """
                (function(){
                  window.__URAINADA_USER_PAUSED__ = true;
                  window.__URAINADA_AUTONEXT_UNTIL__ = 0;
                  var el = window.__URAINADA_ACTIVE_EL__ || document.querySelector('video, audio');
                  if (el) { el.__urainadaShouldPlay = false; el.pause(); }
                  if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true);
                })();
            """.trimIndent()
            is WebMediaCommand.TogglePlayPause -> """
                (function(){
                  var el = window.__URAINADA_ACTIVE_EL__ || document.querySelector('video, audio');
                  if (el) {
                    if (el.paused || el.ended) {
                      window.__URAINADA_USER_PAUSED__ = false;
                      window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 4500;
                      el.__urainadaShouldPlay = true;
                      if (el.ended) { try { el.currentTime = 0; } catch(e){} }
                      if (el.muted) el.muted = false;
                      if (el.volume < 0.05) el.volume = 1.0;
                      el.play().catch(function(){});
                    } else {
                      window.__URAINADA_USER_PAUSED__ = true;
                      window.__URAINADA_AUTONEXT_UNTIL__ = 0;
                      el.__urainadaShouldPlay = false;
                      el.pause();
                    }
                  }
                  if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true);
                })();
            """.trimIndent()
            is WebMediaCommand.SeekTo -> {
                val sec = (cmd.positionMs / 1000.0).coerceAtLeast(0.0)
                """
                (function(){
                  var el = window.__URAINADA_ACTIVE_EL__ || document.querySelector('video, audio');
                  if (el && isFinite($sec)) { try { el.currentTime = $sec; } catch(e){} }
                  if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true);
                })();
                """.trimIndent()
            }
            is WebMediaCommand.ToggleLoopOne -> """
                (function(){
                  window.__URAINADA_LOOP_ONE__ = !window.__URAINADA_LOOP_ONE__;
                  var nodes = document.querySelectorAll('video, audio');
                  for (var i = 0; i < nodes.length; i++) { nodes[i].loop = !!window.__URAINADA_LOOP_ONE__; }
                  if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true);
                })();
            """.trimIndent()
            is WebMediaCommand.Next -> """
                (function(){
                  window.__URAINADA_USER_PAUSED__ = false;
                  window.__URAINADA_AUTONEXT_UNTIL__ = Date.now() + 20000;
                  window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 8000;
                  if (typeof window.__URAINADA_SKIP_NEXT__ === 'function') {
                    if (window.__URAINADA_SKIP_NEXT__(true)) return;
                  }
                  var sels = ['.next-button', 'tp-yt-paper-icon-button.next-button', '.ytp-next-button', '.ytp-autonav-endscreen-upnext-play-button', '.ytm-autonav-play-button', 'button[aria-label*="next video" i]', 'button[aria-label*="video berikutnya" i]', 'button[aria-label*="lagu berikutnya" i]', '[data-testid="control-button-skip-forward"]', '.skipControl__next'];
                  for (var i = 0; i < sels.length; i++) {
                    var b = document.querySelector(sels[i]);
                    if (b && !b.disabled) { b.click(); return; }
                  }
                  var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                  if (p && typeof p.nextVideo === 'function') { try { p.nextVideo(); return; } catch(e){} }
                  var el = window.__URAINADA_ACTIVE_EL__ || document.querySelector('video, audio');
                  if (el && isFinite(el.duration) && el.duration > 5) { el.currentTime = Math.max(0, el.duration - 0.5); }
                })();
            """.trimIndent()
            is WebMediaCommand.SearchInSite -> ""
            is WebMediaCommand.Previous -> """
                (function(){
                  window.__URAINADA_USER_PAUSED__ = false;
                  window.__URAINADA_AUTONEXT_UNTIL__ = Date.now() + 20000;
                  window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 8000;
                  var el = window.__URAINADA_ACTIVE_EL__ || document.querySelector('video, audio');
                  if (el && el.currentTime > 4) { el.currentTime = 0; if (window.__URAINADA_REPORT_MEDIA__) window.__URAINADA_REPORT_MEDIA__(true); return; }
                  var sels = ['.previous-button', 'tp-yt-paper-icon-button.previous-button', '.ytp-prev-button', 'button[aria-label*="previous" i]', 'button[aria-label*="sebelumnya" i]', '[data-testid="control-button-skip-back"]', '.skipControl__previous'];
                  for (var i = 0; i < sels.length; i++) {
                    var b = document.querySelector(sels[i]);
                    if (b && !b.disabled) { b.click(); return; }
                  }
                  var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                  if (p && typeof p.previousVideo === 'function') { try { p.previousVideo(); return; } catch(e){} }
                  if (el) { el.currentTime = 0; }
                })();
            """.trimIndent()
        }
        if (js.isNotEmpty()) {
            targetWebView.evaluateJavascript(js, null)
        }
    }

    private fun hostOfUrl(url: String?): String =
        runCatching { URI(url.orEmpty()).host?.lowercase(Locale.US)?.removePrefix("www.")?.removePrefix("m.") }
            .getOrNull().orEmpty()

    private fun isDifferentSite(urlA: String?, urlB: String?): Boolean {
        val hA = hostOfUrl(urlA)
        val hB = hostOfUrl(urlB)
        if (hA.isEmpty() || hB.isEmpty()) return false
        return hA != hB && !hA.endsWith(".$hB") && !hB.endsWith(".$hA")
    }

    private fun isTikTokUrl(url: String?): Boolean {
        val host = runCatching { URI(url.orEmpty()).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        return host == "tiktok.com" || host.endsWith(".tiktok.com")
    }

    private fun destroyWebViewSafely(wv: BackgroundWebView) {
        runCatching {
            wv.stopLoading()
            wv.loadUrl("about:blank")
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
    }

    private fun persistBrowserSession(syncCommit: Boolean = false) {
        if (isRestoringSession) return
        val snapshot = synchronized(browserTabs) {
            browserTabs.filter { !it.isPendingPopup }.map { t ->
                SavedTabItem(
                    id = t.id,
                    url = t.url,
                    title = t.title,
                    parentTabId = t.parentTabId,
                    urlHistory = t.urlHistory.toList()
                )
            }
        }
        if (snapshot.isEmpty()) return
        BrowserSessionStore.saveSession(this, snapshot, activeBrowserTabIndex, syncCommit)
    }

    private fun initBrowserTabs() {
        val saved = BrowserSessionStore.loadSession(this)
        if (saved != null && saved.tabs.isNotEmpty()) {
            isRestoringSession = true
            try {
                for (item in saved.tabs) {
                    createBrowserTab(
                        initialUrl = item.url,
                        parentTabId = item.parentTabId,
                        isPendingPopup = false,
                        makeActive = false,
                        restoredId = item.id,
                        initialTitle = item.title,
                        initialHistory = item.urlHistory
                    )
                }
                switchToBrowserTab(saved.activeIndex, loadIfNeeded = false)
            } finally {
                isRestoringSession = false
            }
            renderTabsBadge(FxRepository.getState().palette)
            return
        }

        val firstTab = createBrowserTab(
            initialUrl = URL_YT_MUSIC,
            parentTabId = null,
            isPendingPopup = false,
            makeActive = true,
            initialTitle = "YT Music"
        )
        firstTab.title = "YT Music"
        renderTabsBadge(FxRepository.getState().palette)
    }

    private fun createBrowserTab(
        initialUrl: String,
        parentTabId: String? = null,
        isPendingPopup: Boolean = false,
        makeActive: Boolean = false,
        restoredId: String? = null,
        initialTitle: String? = null,
        initialHistory: List<String> = emptyList()
    ): BrowserTab {
        val wv = BackgroundWebView(this).apply {
            allowBackgroundPlayback = FxRepository.getState().backgroundPlay
            setBackgroundColor(Color.parseColor("#0E0F12"))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        webViewHost.addView(wv)

        val defaultTitle = initialTitle?.takeIf { it.isNotBlank() } ?: when (initialUrl) {
            URL_GOOGLE -> "Google"
            URL_YT_MUSIC -> "YT Music"
            else -> hostOfUrl(initialUrl).ifBlank { "Tab Baru" }
        }
        val tab = BrowserTab(
            id = restoredId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString().take(8),
            webView = wv,
            url = initialUrl,
            title = defaultTitle,
            parentTabId = parentTabId,
            isPendingPopup = isPendingPopup
        )
        if (initialHistory.isNotEmpty()) {
            tab.urlHistory.addAll(initialHistory)
        }
        configureTabWebView(tab)

        if (isPendingPopup) {
            pendingPopupTabs[tab.id] = tab
            // Auto-reap empty about:blank popunder traps after 3.5 seconds
            webViewHost.postDelayed({
                if (!isFinishing && !isDestroyed && tab.isPendingPopup) {
                    destroyPendingPopupTab(tab)
                }
            }, 3500L)
        } else {
            synchronized(browserTabs) {
                if (browserTabs.size >= MAX_BROWSER_TABS) {
                    recycleOldestIdleTab()
                }
                browserTabs.add(tab)
            }
            if (makeActive) {
                switchToBrowserTab(browserTabs.lastIndex, loadIfNeeded = false)
            } else {
                renderTabsBadge(FxRepository.getState().palette)
                persistBrowserSession()
            }
        }
        return tab
    }

    private fun recycleOldestIdleTab() {
        val curId = browserTabs.getOrNull(activeBrowserTabIndex)?.id
        val victimIdx = browserTabs.indexOfFirst { it.id != curId && it.id != mediaOwnerTabId }
            .takeIf { it >= 0 }
            ?: browserTabs.indexOfFirst { it.id != curId }
        if (victimIdx >= 0) {
            val victim = browserTabs.removeAt(victimIdx)
            if (victimIdx < activeBrowserTabIndex) activeBrowserTabIndex--
            BrowserSessionStore.recordClosedTab(this, victim.url, victim.title)
            if (victim.id == mediaOwnerTabId) {
                mediaOwnerTabId = null
                BrowserMediaBridge.clearWebMedia()
            }
            destroyWebViewSafely(victim.webView)
        }
    }

    private fun destroyPendingPopupTab(popupTab: BrowserTab) {
        popupTab.isPendingPopup = false
        pendingPopupTabs.remove(popupTab.id)
        destroyWebViewSafely(popupTab.webView)
    }

    private fun promotePendingPopupTab(popupTab: BrowserTab, targetUrl: String) {
        if (!popupTab.isPendingPopup) return
        popupTab.isPendingPopup = false
        pendingPopupTabs.remove(popupTab.id)
        popupTab.url = targetUrl
        popupTab.hasLoaded = true
        browserLoadedOnce = true
        synchronized(browserTabs) {
            if (browserTabs.size >= MAX_BROWSER_TABS) {
                recycleOldestIdleTab()
            }
            browserTabs.add(popupTab)
        }
        switchToBrowserTab(browserTabs.lastIndex, loadIfNeeded = false)
        persistBrowserSession()
    }

    private fun switchToBrowserTab(index: Int, loadIfNeeded: Boolean = true) {
        if (browserTabs.isEmpty()) return
        val safeIdx = index.coerceIn(0, browserTabs.lastIndex)
        activeBrowserTabIndex = safeIdx
        val selected = browserTabs[safeIdx]
        for (i in browserTabs.indices) {
            browserTabs[i].webView.visibility = if (i == safeIdx) View.VISIBLE else View.GONE
        }
        selected.webView.onResume()
        selected.webView.resumeTimers()
        webProgress.visibility = View.GONE
        currentBrowserUrl = selected.url
        if (selected.url.startsWith("http://", true) || selected.url.startsWith("https://", true)) {
            BrowserMediaBridge.updateBrowserUrl(selected.url)
            if (!etUrlBar.hasFocus()) {
                etUrlBar.setText(selected.url)
            }
        }
        val pal = FxRepository.getState().palette
        renderActiveBookmark(selected.url, pal)
        renderTabsBadge(pal)
        if (loadIfNeeded && !selected.hasLoaded &&
            (selected.url.startsWith("http://", true) || selected.url.startsWith("https://", true))
        ) {
            loadUrlInTab(selected, selected.url)
        }
        persistBrowserSession()
    }

    private fun closeBrowserTab(tabId: String) {
        val idx = browserTabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val target = browserTabs[idx]
        if (target.url != URL_YT_MUSIC) {
            BrowserSessionStore.recordClosedTab(this, target.url, target.title)
        }

        // If closing the only tab, cleanly reset it to a fresh YT Music tab with wiped back stack
        if (browserTabs.size == 1) {
            if (target.id == mediaOwnerTabId) {
                mediaOwnerTabId = null
                BrowserMediaBridge.clearWebMedia()
            }
            target.urlHistory.clear()
            target.replacedAdUrls.clear()
            target.clearCapturedStreams()
            target.navigatingBackUntilMs = 0L
            target.clearHistoryOnNextFinish = true
            target.title = "YT Music"
            loadUrlInTab(target, URL_YT_MUSIC)
            renderTabsBadge(FxRepository.getState().palette)
            persistBrowserSession()
            return
        }

        val wasActive = (idx == activeBrowserTabIndex)
        val parentIdx = target.parentTabId?.let { pid -> browserTabs.indexOfFirst { it.id == pid } } ?: -1

        synchronized(browserTabs) {
            browserTabs.removeAt(idx)
        }
        if (target.id == mediaOwnerTabId) {
            mediaOwnerTabId = null
            BrowserMediaBridge.clearWebMedia()
        }
        destroyWebViewSafely(target.webView)

        val nextIdx = when {
            wasActive && parentIdx >= 0 -> if (parentIdx > idx) parentIdx - 1 else parentIdx
            wasActive -> (idx - 1).coerceAtLeast(0)
            idx < activeBrowserTabIndex -> activeBrowserTabIndex - 1
            else -> activeBrowserTabIndex
        }.coerceIn(0, browserTabs.lastIndex)

        switchToBrowserTab(nextIdx)
        persistBrowserSession()
    }

    private fun renderTabsBadge(pal: PaletteTheme) {
        if (!::btnBrowserTabs.isInitialized) return
        val count = browserTabs.size.coerceAtLeast(1)
        btnBrowserTabs.text = count.toString()
        if (count > 1) {
            btnBrowserTabs.background = makePillBg(pal.accentSoftColor, pal.accentColor, 8)
            btnBrowserTabs.setTextColor(pal.accentTextColor)
        } else {
            btnBrowserTabs.background = makePillBg(Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
            btnBrowserTabs.setTextColor(Color.parseColor("#F4F5F7"))
        }
    }

    private fun recordTabHistory(tab: BrowserTab, rawUrl: String, prevUrl: String = tab.url) {
        if (!rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) return
        if (FxRepository.getState().adBlockEnabled &&
            AdBlockEngine.shouldBlockNavigation(Uri.parse(rawUrl), prevUrl)
        ) {
            return
        }
        val now = System.currentTimeMillis()
        if (now < tab.navigatingBackUntilMs) {
            tab.navigatingBackUntilMs = 0L
            val existingIdx = tab.urlHistory.lastIndexOf(rawUrl)
            if (existingIdx >= 0) {
                while (tab.urlHistory.size > existingIdx + 1) {
                    tab.urlHistory.removeAt(tab.urlHistory.lastIndex)
                }
            } else if (tab.urlHistory.lastOrNull() != rawUrl) {
                tab.urlHistory.add(rawUrl)
            }
            return
        }
        if (tab.urlHistory.lastOrNull() != rawUrl) {
            tab.urlHistory.add(rawUrl)
            if (tab.urlHistory.size > 40) {
                tab.urlHistory.removeAt(0)
            }
        }
    }

    /**
     * Smart Brave-style Back navigation:
     * 1) If a cross-domain ad script used location.replace() on A/1 and wiped A/1 from Chromium's stack,
     *    restores A/1 directly instead of skipping back to A.
     * 2) Skips over intermediate ad redirect entries in Chromium's back list.
     * 3) If current tab is a Child Tab opened from A/1 (target="_blank" / window.open) and has no more
     *    back history, auto-closes the Child Tab and snaps instantaneously back to A/1 with 0 reload.
     */
    private fun handleBrowserBack(): Boolean {
        if (browserTabs.isEmpty()) return false
        val tab = activeBrowserTab
        val wv = tab.webView
        val bfList = wv.copyBackForwardList()
        val curIdx = bfList.currentIndex
        val curUrl = bfList.currentItem?.url ?: tab.url
        val prevWebUrl = if (curIdx > 0) bfList.getItemAtIndex(curIdx - 1)?.url else null

        // Non-destructively inspect shadow history before deciding whether Back will actually navigate
        val expectedPrev = tab.urlHistory.lastOrNull { it != curUrl }

        fun trimCurrentTailFromHistory() {
            while (tab.urlHistory.size > 1 && tab.urlHistory.last() == curUrl) {
                tab.urlHistory.removeAt(tab.urlHistory.lastIndex)
            }
        }

        // Case 1: Cross-domain ad redirect overwrote A/1 via location.replace() -> remember ad URL & restore A/1 directly!
        if (expectedPrev != null && isDifferentSite(expectedPrev, curUrl) && prevWebUrl != expectedPrev) {
            tab.replacedAdUrls.add(curUrl)
            trimCurrentTailFromHistory()
            tab.navigatingBackUntilMs = System.currentTimeMillis() + 1800L
            loadUrlInTab(tab, expectedPrev)
            return true
        }

        // Case 2: Normal WebView back (automatically jumping over any known/detected ad redirect hops)
        if (wv.canGoBack() && curIdx > 0) {
            var stepsBack = 1
            while (curIdx - stepsBack > 0) {
                val candidate = bfList.getItemAtIndex(curIdx - stepsBack)?.url
                val isBadHop = !candidate.isNullOrBlank() && (
                    tab.replacedAdUrls.contains(candidate) ||
                        (FxRepository.getState().adBlockEnabled &&
                            AdBlockEngine.shouldBlockNavigation(Uri.parse(candidate), expectedPrev))
                    )
                if (isBadHop) {
                    stepsBack++
                } else {
                    break
                }
            }
            trimCurrentTailFromHistory()
            tab.navigatingBackUntilMs = System.currentTimeMillis() + 1800L
            if (stepsBack == 1) wv.goBack() else wv.goBackOrForward(-stepsBack)
            return true
        }

        // Case 3: Child Tab opened from parent page A/1 -> auto-close & snap straight back to A/1!
        if (tab.parentTabId != null && browserTabs.size > 1) {
            closeBrowserTab(tab.id)
            return true
        }

        // Case 4: Same-tab location.replace() happened on very first page of tab (empty WebView stack)
        if (expectedPrev != null && expectedPrev != curUrl) {
            trimCurrentTailFromHistory()
            tab.navigatingBackUntilMs = System.currentTimeMillis() + 1800L
            loadUrlInTab(tab, expectedPrev)
            return true
        }

        return false
    }

    private fun openBrowserTabsDialog() {
        val pal = FxRepository.getState().palette
        val dm = resources.displayMetrics
        val isLand = isCurrentScreenLandscape()
        val bgSurface = Color.parseColor("#16181F")
        val bgSubtle = Color.parseColor("#1E2128")
        val dividerColor = Color.parseColor("#222630")
        val textMain = Color.parseColor("#F4F5F7")
        val textSub = Color.parseColor("#9CA3AF")
        val textFaint = Color.parseColor("#6B7280")
        val borderStroke = Color.parseColor("#2A303C")
        val emerald = Color.parseColor("#10B981")

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        var showingHistory = false

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makePillBg(bgSurface, borderStroke, 16)
            setPadding(0, dp(14), 0, dp(12))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(10), dp(10))
        }
        val tvTitle = TextView(this).apply {
            text = "Tab Browser (${browserTabs.size}/$MAX_BROWSER_TABS)"
            setTextColor(textMain)
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnNewTab = TextView(this).apply {
            text = "+ Tab Baru"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = makePillBg(pal.accentColor, pal.accentColor, 9)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(4) }
            setOnClickListener {
                if (browserTabs.size >= MAX_BROWSER_TABS) {
                    Toast.makeText(
                        this@MainActivity,
                        "Maksimal $MAX_BROWSER_TABS tab aktif. Tutup salah satu tab dulu.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                val newTab = createBrowserTab(
                    initialUrl = URL_GOOGLE,
                    parentTabId = null,
                    isPendingPopup = false,
                    makeActive = true
                )
                loadUrlInTab(newTab, URL_GOOGLE)
                dialog.dismiss()
            }
        }
        val btnCloseDlg = ImageView(this).apply {
            setImageResource(R.drawable.ic_clear)
            imageTintList = ColorStateList.valueOf(textSub)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(tvTitle)
        header.addView(btnNewTab)
        header.addView(btnCloseDlg)
        root.addView(header)

        // Clean 2-tab switcher: Tab Aktif | Riwayat (persistent across app restarts)
        val segWrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = makePillBg(Color.parseColor("#0E0F12"), dividerColor, 10)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
                bottomMargin = dp(10)
            }
        }
        val segTabs = TextView(this).apply {
            text = "Tab Aktif (${browserTabs.size})"
            gravity = Gravity.CENTER
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val segHistory = TextView(this).apply {
            text = "Riwayat"
            gravity = Gravity.CENTER
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        segWrap.addView(segTabs)
        segWrap.addView(segHistory)
        root.addView(segWrap)

        root.addView(View(this).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        })

        val maxScrollH = (dm.heightPixels * if (isLand) 0.46f else 0.50f).toInt().coerceAtLeast(dp(160))
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (isLand) maxScrollH else ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(listCol)
        root.addView(scroll)

        val footerDivider = View(this).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        }
        root.addView(footerDivider)

        val ftr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), 0)
        }
        root.addView(ftr)

        val timeFmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())

        fun openUrlAsTabOrCurrent(url: String, title: String, newTab: Boolean) {
            if (newTab && browserTabs.size < MAX_BROWSER_TABS) {
                val t = createBrowserTab(
                    initialUrl = url,
                    parentTabId = null,
                    isPendingPopup = false,
                    makeActive = true,
                    initialTitle = title
                )
                loadUrlInTab(t, url)
            } else {
                loadUrlInTab(activeBrowserTab, url)
            }
            dialog.dismiss()
        }

        fun renderModalContent() {
            listCol.removeAllViews()
            ftr.removeAllViews()
            tvTitle.text = "Tab Browser (${browserTabs.size}/$MAX_BROWSER_TABS)"
            segTabs.text = "Tab Aktif (${browserTabs.size})"
            val historyItems = BrowserSessionStore.getHistory(this)
            segHistory.text = if (historyItems.isEmpty()) "Riwayat" else "Riwayat (${historyItems.size})"
            val useBoundedHeight = isLand || (showingHistory && historyItems.size > 5)
            scroll.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (useBoundedHeight) maxScrollH else ViewGroup.LayoutParams.WRAP_CONTENT
            )

            if (!showingHistory) {
                segTabs.background = makePillBg(pal.accentSoftColor, pal.accentColor, 8)
                segTabs.setTextColor(pal.accentTextColor)
                segHistory.background = null
                segHistory.setTextColor(textSub)
            } else {
                segHistory.background = makePillBg(pal.accentSoftColor, pal.accentColor, 8)
                segHistory.setTextColor(pal.accentTextColor)
                segTabs.background = null
                segTabs.setTextColor(textSub)
            }

            if (!showingHistory) {
                browserTabs.forEachIndexed { idx, tab ->
                    val isSelected = idx == activeBrowserTabIndex
                    val isPlayingHere = tab.id == mediaOwnerTabId && BrowserMediaBridge.webMedia.isPlaying
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        if (isSelected) setBackgroundColor(Color.parseColor("#1D202A"))
                        setPadding(dp(16), dp(11), dp(10), dp(11))
                        setOnClickListener {
                            switchToBrowserTab(idx)
                            dialog.dismiss()
                        }
                    }

                    val dot = View(this).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(
                                when {
                                    isPlayingHere -> emerald
                                    isSelected -> pal.accentColor
                                    else -> Color.parseColor("#4B5563")
                                }
                            )
                        }
                        layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(12) }
                    }
                    row.addView(dot)

                    val col = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = dp(8)
                        }
                    }
                    val displayTitle = tab.title.ifBlank { hostOfUrl(tab.url).ifBlank { "Tab ${idx + 1}" } }
                    val playingSuffix = if (isPlayingHere) " · Memutar" else ""
                    col.addView(TextView(this).apply {
                        text = "$displayTitle$playingSuffix"
                        setTextColor(if (isSelected) pal.accentTextColor else textMain)
                        textSize = 13f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    col.addView(TextView(this).apply {
                        text = tab.url.removePrefix("https://").removePrefix("http://")
                        setTextColor(textSub)
                        textSize = 10.5f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(2) }
                    })
                    row.addView(col)

                    val btnCloseTab = ImageView(this).apply {
                        setImageResource(R.drawable.ic_clear)
                        imageTintList = ColorStateList.valueOf(textSub)
                        contentDescription = "Tutup Tab"
                        setPadding(dp(7), dp(7), dp(7), dp(7))
                        layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
                        setOnClickListener {
                            closeBrowserTab(tab.id)
                            renderModalContent()
                        }
                    }
                    row.addView(btnCloseTab)
                    listCol.addView(row)

                    if (idx < browserTabs.lastIndex) {
                        listCol.addView(View(this).apply {
                            setBackgroundColor(dividerColor)
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                                marginStart = dp(36)
                            }
                        })
                    }
                }

                val closedList = BrowserSessionStore.getClosedTabs(this)
                val showFooter = closedList.isNotEmpty() || browserTabs.size > 1
                footerDivider.visibility = if (showFooter) View.VISIBLE else View.GONE
                ftr.visibility = if (showFooter) View.VISIBLE else View.GONE
                if (closedList.isNotEmpty()) {
                    ftr.addView(TextView(this).apply {
                        text = "Buka Tab Ditutup"
                        setTextColor(pal.accentTextColor)
                        textSize = 11.5f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setPadding(dp(8), dp(7), dp(8), dp(7))
                        setOnClickListener {
                            val last = BrowserSessionStore.popLatestClosedTab(this@MainActivity) ?: return@setOnClickListener
                            openUrlAsTabOrCurrent(last.url, last.title, newTab = browserTabs.size < MAX_BROWSER_TABS)
                        }
                    })
                }
                ftr.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                if (browserTabs.size > 1) {
                    ftr.addView(TextView(this).apply {
                        text = "Tutup Lainnya"
                        setTextColor(Color.parseColor("#F87171"))
                        textSize = 11.5f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setPadding(dp(8), dp(7), dp(8), dp(7))
                        setOnClickListener {
                            val keepId = activeBrowserTab.id
                            val others = browserTabs.filter { it.id != keepId }.map { it.id }
                            for (oid in others) closeBrowserTab(oid)
                            renderModalContent()
                        }
                    })
                }
            } else {
                if (historyItems.isEmpty()) {
                    listCol.addView(TextView(this).apply {
                        text = "Belum ada riwayat halaman tersimpan."
                        setTextColor(textFaint)
                        textSize = 12f
                        gravity = Gravity.CENTER
                        setPadding(dp(20), dp(34), dp(20), dp(34))
                    })
                } else {
                    historyItems.forEachIndexed { idx, entry ->
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(16), dp(10), dp(8), dp(10))
                            setOnClickListener {
                                openUrlAsTabOrCurrent(entry.url, entry.title, newTab = false)
                            }
                        }

                        val col = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginEnd = dp(6)
                            }
                        }
                        col.addView(TextView(this).apply {
                            text = entry.title.ifBlank { hostOfUrl(entry.url).ifBlank { entry.url } }
                            setTextColor(textMain)
                            textSize = 12.5f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        })
                        val timeStr = if (entry.timestampMs > 0L) " · ${timeFmt.format(Date(entry.timestampMs))}" else ""
                        col.addView(TextView(this).apply {
                            text = "${entry.url.removePrefix("https://").removePrefix("http://")}$timeStr"
                            setTextColor(textSub)
                            textSize = 10f
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(2) }
                        })
                        row.addView(col)

                        if (browserTabs.size < MAX_BROWSER_TABS) {
                            row.addView(TextView(this).apply {
                                text = "+"
                                setTextColor(pal.accentTextColor)
                                textSize = 14f
                                setTypeface(null, android.graphics.Typeface.BOLD)
                                gravity = Gravity.CENTER
                                background = makePillBg(bgSubtle, borderStroke, 7)
                                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(4) }
                                setOnClickListener {
                                    openUrlAsTabOrCurrent(entry.url, entry.title, newTab = true)
                                }
                            })
                        }

                        row.addView(ImageView(this).apply {
                            setImageResource(R.drawable.ic_clear)
                            imageTintList = ColorStateList.valueOf(textFaint)
                            contentDescription = "Hapus dari Riwayat"
                            setPadding(dp(7), dp(7), dp(7), dp(7))
                            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                            setOnClickListener {
                                BrowserSessionStore.removeHistoryItem(this@MainActivity, entry.url)
                                renderModalContent()
                            }
                        })
                        listCol.addView(row)

                        if (idx < historyItems.lastIndex) {
                            listCol.addView(View(this).apply {
                                setBackgroundColor(dividerColor)
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                                    marginStart = dp(16)
                                }
                            })
                        }
                    }
                }

                val hasHist = historyItems.isNotEmpty()
                footerDivider.visibility = if (hasHist) View.VISIBLE else View.GONE
                ftr.visibility = if (hasHist) View.VISIBLE else View.GONE
                if (hasHist) {
                    ftr.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                    ftr.addView(TextView(this).apply {
                        text = "Hapus Semua Riwayat"
                        setTextColor(Color.parseColor("#F87171"))
                        textSize = 11.5f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setPadding(dp(10), dp(7), dp(10), dp(7))
                        setOnClickListener {
                            BrowserSessionStore.clearHistory(this@MainActivity)
                            BrowserSessionStore.clearClosedTabs(this@MainActivity)
                            renderModalContent()
                        }
                    })
                }
            }
        }

        segTabs.setOnClickListener {
            if (showingHistory) {
                showingHistory = false
                renderModalContent()
            }
        }
        segHistory.setOnClickListener {
            if (!showingHistory) {
                showingHistory = true
                renderModalContent()
            }
        }

        renderModalContent()
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxW = if (isLand) dp(390) else dp(336)
            val w = (dm.widthPixels * 0.88f).toInt().coerceAtMost(maxW)
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun syncTabUaForUrl(tab: BrowserTab, url: String) {
        val needTikTokDesktop = isTikTokUrl(url)
        val userDesktop = FxRepository.getState().desktopMode
        val effectiveDesktop = userDesktop || needTikTokDesktop
        if (needTikTokDesktop != tab.usingTikTokDesktopUa ||
            (effectiveDesktop && tab.webView.settings.userAgentString != UA_DESKTOP)
        ) {
            tab.usingTikTokDesktopUa = needTikTokDesktop
            tab.webView.settings.userAgentString = if (effectiveDesktop) UA_DESKTOP else UA_MOBILE_CLEAN
            tab.webView.settings.useWideViewPort = effectiveDesktop
            tab.webView.settings.loadWithOverviewMode = effectiveDesktop
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureTabWebView(tab: BrowserTab) {
        val wv = tab.webView
        val settings = wv.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowContentAccess = true
        settings.allowFileAccess = false
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = false
        wv.addJavascriptInterface(WebMediaJsBridge(tab.id), "UraiNadaBridge")

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(wv, true)

        applyDesktopSettingsToTab(tab, FxRepository.getState().desktopMode, reloadIfLoaded = false)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
                if (scheme != "http" && scheme != "https") {
                    if (tab.isPendingPopup) destroyPendingPopupTab(tab)
                    // Block forced app deep-links (snssdk1233://, intent://, market://) so TikTok/web stays inside browser
                    return true
                }
                val urlStr = uri.toString()
                val low = urlStr.lowercase(Locale.US)
                if (low.contains("play.google.com/store/apps/details?id=com.ss.android.ugc") ||
                    low.contains("play.google.com/store/apps/details?id=com.zhiliaoapp.musically") ||
                    low.contains("tiktok.com/download") ||
                    low.contains("onelink.me")
                ) {
                    if (tab.isPendingPopup) destroyPendingPopupTab(tab)
                    return true
                }

                // Anti-Popup & Anti-Redirect Shield: stop ad redirects BEFORE leaving page A/1 or creating a junk tab
                val parentUrl = tab.parentTabId?.let { pid ->
                    browserTabs.firstOrNull { it.id == pid }?.url
                } ?: tab.url
                if (FxRepository.getState().adBlockEnabled &&
                    AdBlockEngine.shouldBlockNavigation(uri, parentUrl)
                ) {
                    if (tab.isPendingPopup) destroyPendingPopupTab(tab)
                    return true
                }

                if (tab.isPendingPopup) {
                    promotePendingPopupTab(tab, urlStr)
                }

                // Auto-switch User-Agent to Desktop Web whenever navigating into TikTok so videos play without app,
                // and cleanly restore Mobile UA when leaving TikTok back to regular mobile sites.
                if (isTikTokUrl(urlStr) && !tab.usingTikTokDesktopUa && !FxRepository.getState().desktopMode) {
                    syncTabUaForUrl(tab, urlStr)
                    view?.loadUrl(urlStr.replace("://m.tiktok.com", "://www.tiktok.com"))
                    return true
                } else if (!isTikTokUrl(urlStr) && tab.usingTikTokDesktopUa && !FxRepository.getState().desktopMode) {
                    syncTabUaForUrl(tab, urlStr)
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (request != null && FxRepository.getState().adBlockEnabled &&
                    AdBlockEngine.shouldBlockRequest(request.url, request.isForMainFrame)
                ) {
                    return AdBlockEngine.emptyBlockedResponse()
                }
                // Thread-safe per-tab LRU stream capture (never touches UI-thread browserTabs list from Chromium IO thread)
                if (downloader.isAvailable && request != null && !tab.isPendingPopup) {
                    val reqUrl = request.url?.toString().orEmpty()
                    WebPageMediaScanner.detectDirectMediaFromUrl(reqUrl)?.let { detected ->
                        tab.recordCapturedStream(detected)
                    }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                val isHttp = !url.isNullOrBlank() && (url.startsWith("http://", true) || url.startsWith("https://", true))
                if (tab.isPendingPopup) {
                    val parentUrl = tab.parentTabId?.let { pid ->
                        browserTabs.firstOrNull { it.id == pid }?.url
                    } ?: ""
                    if (isHttp && FxRepository.getState().adBlockEnabled &&
                        AdBlockEngine.shouldBlockNavigation(Uri.parse(url), parentUrl)
                    ) {
                        destroyPendingPopupTab(tab)
                        return
                    }
                    if (isHttp && url != null) {
                        promotePendingPopupTab(tab, url)
                    } else {
                        return
                    }
                }

                tab.clearCapturedStreams()
                val isActiveTab = browserTabs.isNotEmpty() && tab.id == activeBrowserTab.id
                if (isHttp && url != null) {
                    val prevTabUrl = tab.url
                    syncTabUaForUrl(tab, url)
                    recordTabHistory(tab, url, prevTabUrl)
                    tab.url = url
                    tab.hasLoaded = true
                    browserLoadedOnce = true
                    persistBrowserSession()
                    if (isActiveTab) {
                        currentBrowserUrl = url
                        BrowserMediaBridge.updateBrowserUrl(url)
                        if (!etUrlBar.hasFocus()) {
                            etUrlBar.setText(url)
                        }
                        renderActiveBookmark(url, FxRepository.getState().palette)
                    }
                }
                val st = FxRepository.getState()
                if (st.adBlockEnabled) {
                    wv.evaluateJavascript(AdBlockEngine.ADBLOCK_INJECT_JS, null)
                }
                pushStateToTab(tab, st, force = true)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (tab.isPendingPopup || isReload) return
                if (url.isNullOrBlank() || (!url.startsWith("http://", true) && !url.startsWith("https://", true))) return
                val prevTabUrl = tab.url
                if (url == prevTabUrl) return
                recordTabHistory(tab, url, prevTabUrl)
                tab.url = url
                tab.hasLoaded = true
                if (!FxRepository.getState().adBlockEnabled ||
                    !AdBlockEngine.shouldBlockNavigation(Uri.parse(url), prevTabUrl)
                ) {
                    BrowserSessionStore.recordVisit(this@MainActivity, url, tab.title)
                }
                persistBrowserSession()
                if (browserTabs.isNotEmpty() && tab.id == activeBrowserTab.id) {
                    currentBrowserUrl = url
                    BrowserMediaBridge.updateBrowserUrl(url)
                    if (!etUrlBar.hasFocus()) {
                        etUrlBar.setText(url)
                    }
                    renderActiveBookmark(url, FxRepository.getState().palette)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (tab.isPendingPopup) return
                if (tab.clearHistoryOnNextFinish) {
                    tab.clearHistoryOnNextFinish = false
                    view?.clearHistory()
                }
                val isActiveTab = browserTabs.isNotEmpty() && tab.id == activeBrowserTab.id
                val prevTabUrl = tab.url
                if (!url.isNullOrBlank() && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                    recordTabHistory(tab, url, prevTabUrl)
                    tab.url = url
                    tab.hasLoaded = true
                    if (isActiveTab) {
                        currentBrowserUrl = url
                        BrowserMediaBridge.updateBrowserUrl(url)
                        if (!etUrlBar.hasFocus()) {
                            etUrlBar.setText(url)
                        }
                        renderActiveBookmark(url, FxRepository.getState().palette)
                    }
                }
                view?.title?.trim()?.takeIf { it.isNotEmpty() }?.let { tab.title = it }
                if (!url.isNullOrBlank() && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                    if (!FxRepository.getState().adBlockEnabled ||
                        !AdBlockEngine.shouldBlockNavigation(Uri.parse(url), prevTabUrl)
                    ) {
                        BrowserSessionStore.recordVisit(this@MainActivity, url, tab.title)
                    }
                }
                persistBrowserSession()
                val curState = FxRepository.getState()
                if (curState.desktopMode) {
                    injectDesktopViewportOverride(wv)
                }
                if (curState.adBlockEnabled) {
                    wv.evaluateJavascript(AdBlockEngine.ADBLOCK_INJECT_JS, null)
                }
                pushStateToTab(tab, curState, force = true)
                maybeTriggerAutoPlayTop(tab, url)
                // Clear stale Lock Screen card if media-owner tab navigated to a page with no audio/video
                wv.postDelayed({
                    if (!isFinishing && !isDestroyed && tab.id == mediaOwnerTabId && BrowserMediaBridge.webMedia.hasMedia) {
                        wv.evaluateJavascript(
                            "(function(){ if (window.__URAINADA_CHECK_EMPTY__) window.__URAINADA_CHECK_EMPTY__(); })();",
                            null
                        )
                    }
                }, 2200L)
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                if (view == null) return false
                if (tab.isPendingPopup) {
                    destroyPendingPopupTab(tab)
                    return true
                }
                if (isFinishing || isDestroyed) return true
                runCatching {
                    (view.parent as? ViewGroup)?.removeView(view)
                    view.destroy()
                }
                val isActive = browserTabs.isNotEmpty() && tab.id == activeBrowserTab.id
                val freshWv = BackgroundWebView(this@MainActivity).apply {
                    allowBackgroundPlayback = FxRepository.getState().backgroundPlay
                    setBackgroundColor(Color.parseColor("#0E0F12"))
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    visibility = if (isActive) View.VISIBLE else View.GONE
                }
                webViewHost.addView(freshWv)
                tab.webView = freshWv
                tab.lastPushedStateSig = null
                tab.hasLoaded = false
                configureTabWebView(tab)
                // Only reload immediately if active or currently owning playback (prevents multi-tab OOM reload loops)
                if (isActive || tab.id == mediaOwnerTabId) {
                    val reloadUrl = tab.url.takeIf {
                        it.startsWith("http://", true) || it.startsWith("https://", true)
                    } ?: URL_YT_MUSIC
                    loadUrlInTab(tab, reloadUrl)
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            // Eliminate Android WebView's giant grey Play-circle default video poster during video/ad transitions
            override fun getDefaultVideoPoster(): Bitmap = darkVideoPoster

            // Auto-confirm beforeunload so YT Music / YouTube never blocks Quick Search or background navigation
            // with the "Konfirmasi Navigasi / Yakin ingin menavigasi dari halaman ini?" dialog
            override fun onJsBeforeUnload(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                result?.confirm()
                return true
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                if (tab.isPendingPopup) return
                val clean = title?.trim().orEmpty()
                if (clean.isNotEmpty()) {
                    tab.title = clean
                    if (tab.url.startsWith("http://", true) || tab.url.startsWith("https://", true)) {
                        if (!FxRepository.getState().adBlockEnabled ||
                            !AdBlockEngine.shouldBlockNavigation(Uri.parse(tab.url), tab.url)
                        ) {
                            BrowserSessionStore.recordVisit(this@MainActivity, tab.url, clean)
                        }
                    }
                    persistBrowserSession()
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val adBlockOn = FxRepository.getState().adBlockEnabled
                // Block non-user-gesture background popunders immediately
                if (adBlockOn && !isUserGesture) return false

                // Pre-check link target if available from hitTestResult
                val hitExtra = view?.hitTestResult?.extra?.trim().orEmpty()
                if (adBlockOn && (hitExtra.startsWith("http://", true) || hitExtra.startsWith("https://", true))) {
                    if (AdBlockEngine.shouldBlockNavigation(Uri.parse(hitExtra), tab.url)) {
                        return false
                    }
                }

                // Stage a hidden child tab to inspect destination URL before ever showing it to the user:
                // - Known ad/popunder URLs are silently killed (0 flicker, stays on A/1)
                // - Valid links open in Child Tab (1-tap Back closes Child Tab and returns to A/1 instantly)
                val popupTab = createBrowserTab(
                    initialUrl = "",
                    parentTabId = tab.id,
                    isPendingPopup = true,
                    makeActive = false
                )
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: run {
                    destroyPendingPopupTab(popupTab)
                    return false
                }
                transport.webView = popupTab.webView
                resultMsg.sendToTarget()
                return true
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (browserTabs.isNotEmpty() && tab.id == activeBrowserTab.id) {
                    webProgress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                    webProgress.progress = newProgress
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) {
                    callback?.onCustomViewHidden()
                    return
                }
                if (customFullscreenView != null) {
                    exitWebFullscreen()
                }
                customFullscreenView = view
                customViewCallback = callback
                fullscreenWebContainer.removeAllViews()
                fullscreenWebContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                fullscreenWebContainer.visibility = View.VISIBLE
                val controller = WindowInsetsControllerCompat(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            override fun onHideCustomView() {
                exitWebFullscreen()
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = filePathCallback
                val intent = runCatching {
                    fileChooserParams?.createIntent()?.apply {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }.getOrNull() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    fileUploadCallback = null
                    false
                }
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return@setDownloadListener
            runWithStoragePermission {
                runCatching {
                    val req = DownloadManager.Request(Uri.parse(url))
                    val rawName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                    val dot = rawName.lastIndexOf('.')
                    val base = if (dot > 0) rawName.substring(0, dot) else rawName
                    val ext = if (dot > 0) rawName.substring(dot + 1).replace(Regex("[^A-Za-z0-9]"), "").take(10) else ""
                    val safeBase = DownloadFormatUtils.sanitizeFileName(base, 72)
                    val fileName = if (ext.isNotEmpty()) "$safeBase.$ext" else safeBase
                    req.setMimeType(mimeType)
                    val cleanUa = userAgent?.replace("\r", "")?.replace("\n", "")?.trim()
                    if (!cleanUa.isNullOrEmpty()) req.addRequestHeader("User-Agent", cleanUa)
                    val cleanCookie = currentWebViewCookie(url)?.replace("\r", "")?.replace("\n", "")?.trim()
                    if (!cleanCookie.isNullOrEmpty()) req.addRequestHeader("Cookie", cleanCookie)
                    val cleanRef = tab.url.replace("\r", "").replace("\n", "").trim()
                    if (cleanRef.startsWith("http://", true) || cleanRef.startsWith("https://", true)) {
                        req.addRequestHeader("Referer", cleanRef)
                    }
                    req.setTitle(fileName)
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                    dm.enqueue(req)
                    Toast.makeText(this, "Mengunduh $fileName...", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun rewriteUrlForDesktopMode(url: String, desktop: Boolean): String {
        return if (desktop) {
            url.replace("://m.youtube.com", "://www.youtube.com")
                .replace("://m.soundcloud.com", "://soundcloud.com")
                .replace("://m.facebook.com", "://www.facebook.com")
                .replace("://mobile.twitter.com", "://x.com")
        } else {
            url.replace("://www.youtube.com", "://m.youtube.com")
                .replace("://soundcloud.com", "://m.soundcloud.com")
                .replace("://www.facebook.com", "://m.facebook.com")
        }
    }

    private fun applyDesktopSettingsToTab(tab: BrowserTab, desktop: Boolean, reloadIfLoaded: Boolean) {
        val wv = tab.webView
        val effectiveDesktop = desktop || tab.usingTikTokDesktopUa
        val settings = wv.settings
        settings.userAgentString = if (effectiveDesktop) UA_DESKTOP else UA_MOBILE_CLEAN
        settings.useWideViewPort = effectiveDesktop
        settings.loadWithOverviewMode = effectiveDesktop
        settings.textZoom = if (effectiveDesktop) 95 else 100
        wv.setInitialScale(0)
        if (reloadIfLoaded && tab.hasLoaded) {
            val cur = wv.url ?: tab.url
            val target = rewriteUrlForDesktopMode(cur, desktop)
            // Only skip reload if audio/video is actively PLAYING; if paused, reload cleanly back to Mobile layout!
            val isMediaActive = (tab.id == mediaOwnerTabId) && BrowserMediaBridge.webMedia.isPlaying

            // Seamless 0ms switch whenever media is playing or URL host is identical:
            // adapt viewport live without reloading so audio/video never pauses or resets!
            if (isMediaActive || target == cur) {
                if (desktop) {
                    injectDesktopViewportOverride(wv)
                } else {
                    restoreMobileViewportOverride(wv)
                }
                return
            }
            wv.loadUrl(target)
        }
    }

    private fun applyWebViewDesktopMode(desktop: Boolean, reloadIfLoaded: Boolean) {
        for (tab in browserTabs) {
            applyDesktopSettingsToTab(tab, desktop, reloadIfLoaded = reloadIfLoaded)
        }
    }

    private fun restoreMobileViewportOverride(targetWv: WebView = webView) {
        val js = """
            (function() {
              try {
                var meta = document.querySelector('meta[name="viewport"]');
                if (meta) {
                  meta.setAttribute('content', 'width=device-width, initial-scale=1.0, user-scalable=yes');
                }
              } catch (e) {}
            })();
        """.trimIndent()
        targetWv.evaluateJavascript(js, null)
    }

    private fun injectDesktopViewportOverride(targetWv: WebView = webView) {
        val js = """
            (function() {
              try {
                var meta = document.querySelector('meta[name="viewport"]');
                if (!meta) {
                  meta = document.createElement('meta');
                  meta.name = 'viewport';
                  (document.head || document.documentElement).appendChild(meta);
                }
                meta.setAttribute('content', 'width=1180, user-scalable=yes');
              } catch (e) {}
            })();
        """.trimIndent()
        if (js.isNotEmpty()) {
            targetWv.evaluateJavascript(js, null)
        }
    }

    private fun buildContextSearchUrl(query: String, state: FxState): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        if (!state.searchInSiteMode) {
            return "https://www.google.com/search?q=$encoded"
        }
        val host = runCatching { URI(currentBrowserUrl).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        return when {
            host == "music.youtube.com" -> "https://music.youtube.com/search?q=$encoded"
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> {
                val ytHost = if (state.desktopMode) "www.youtube.com" else "m.youtube.com"
                "https://$ytHost/results?search_query=$encoded"
            }
            host == "tiktok.com" || host.endsWith(".tiktok.com") -> "https://www.tiktok.com/search?q=$encoded"
            host == "soundcloud.com" || host.endsWith(".soundcloud.com") -> "https://soundcloud.com/search?q=$encoded"
            host == "instagram.com" || host.endsWith(".instagram.com") -> "https://www.instagram.com/explore/search/keyword/?q=$encoded"
            else -> "https://www.google.com/search?q=$encoded"
        }
    }

    private fun navigateFromInput(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        // Close soft keyboard & unfocus URL bar cleanly so typing never appends to current path
        etUrlBar.clearFocus()
        btnUrlClear.visibility = View.GONE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(etUrlBar.windowToken, 0)

        val state = FxRepository.getState()
        val extracted = DownloadFormatUtils.extractFirstHttpUrl(trimmed)
        val looksLikeDomain = !trimmed.contains(" ") &&
            trimmed.contains(".") &&
            !trimmed.startsWith(".") &&
            !trimmed.endsWith(".")
        val rawTarget = when {
            extracted != null -> extracted
            looksLikeDomain -> "https://$trimmed"
            else -> buildContextSearchUrl(trimmed, state)
        }
        val finalTarget = rewriteUrlForDesktopMode(rawTarget, state.desktopMode)
        loadUrlInBrowser(finalTarget)
    }

    private fun loadUrlInBrowser(url: String) {
        if (browserTabs.isEmpty()) return
        loadUrlInTab(activeBrowserTab, url)
    }

    private fun loadUrlInTab(tab: BrowserTab, url: String) {
        val normalized = if (isTikTokUrl(url)) {
            url.replace("://m.tiktok.com", "://www.tiktok.com")
        } else {
            url
        }
        syncTabUaForUrl(tab, normalized)
        tab.hasLoaded = true
        tab.url = normalized
        browserLoadedOnce = true
        if (browserTabs.isNotEmpty() && tab.id == activeBrowserTab.id) {
            currentBrowserUrl = normalized
            BrowserMediaBridge.updateBrowserUrl(normalized)
            etUrlBar.setText(normalized)
            renderActiveBookmark(normalized, FxRepository.getState().palette)
        }
        val st = FxRepository.getState()
        if (st.backgroundPlay) {
            tab.webView.onResume()
            tab.webView.resumeTimers()
        }
        tab.webView.loadUrl(normalized)
        persistBrowserSession()
        if (st.backgroundPlay || (st.enabled && st.hasAnyFx())) {
            FloatingFxService.startAudioKeepAlive(this)
        }
    }

    private fun renderActiveBookmark(url: String?, pal: PaletteTheme) {
        val host = runCatching { URI(url.orEmpty()).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        val activeId = when {
            host == "music.youtube.com" -> R.id.bmYtMusic
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> R.id.bmYouTube
            host == "soundcloud.com" || host.endsWith(".soundcloud.com") -> R.id.bmSoundCloud
            host == "google.com" || host.endsWith(".google.com") || host.endsWith(".google.co.id") -> R.id.bmGoogle
            else -> -1
        }
        val bgSubtle = Color.parseColor("#1E2128")
        val border = Color.parseColor("#252932")
        val textMuted = Color.parseColor("#9CA3AF")

        for (chip in listOf(bmYtMusic, bmYouTube, bmSoundCloud, bmGoogle)) {
            val active = chip.id == activeId
            if (active) {
                chip.background = makePillBg(pal.accentSoftColor, pal.accentColor, 10)
                chip.setTextColor(pal.accentTextColor)
            } else {
                chip.background = makePillBg(bgSubtle, border, 10)
                chip.setTextColor(textMuted)
            }
        }
    }

    private fun nudgeWebViewBackgroundKeepAlive() {
        if (!browserLoadedOnce) return
        val js = """
            (function() {
              var c = window.__URAINADA_APK_CFG__;
              if (!c || !c.bgKeep) return;
              if (window.__URAINADA_USER_PAUSED__) return;
              window.__URAINADA_BG_UNTIL__ = Date.now() + 5000;
              window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 3500;
              function kick() {
                if (window.__URAINADA_USER_PAUSED__) return;
                var nodes = document.querySelectorAll('video, audio');
                for (var i = 0; i < nodes.length; i++) {
                  var el = nodes[i];
                  if (el.__urainadaShouldPlay && el.paused && !el.ended) {
                    el.play().catch(function(){});
                  }
                }
                if (window.__URAINADA_REAPPLY_FX__) window.__URAINADA_REAPPLY_FX__();
              }
              setTimeout(kick, 80);
              setTimeout(kick, 320);
              setTimeout(kick, 950);
            })();
        """.trimIndent()
        if (js.isNotEmpty()) {
            val targets = LinkedHashSet<BackgroundWebView>()
            browserTabs.firstOrNull { it.id == mediaOwnerTabId }?.let { targets.add(it.webView) }
            if (browserTabs.isNotEmpty()) targets.add(activeBrowserTab.webView)
            for (wv in targets) {
                wv.evaluateJavascript(js, null)
            }
        }
    }

    private fun pushStateToWebView(state: FxState, force: Boolean = true) {
        for (tab in browserTabs) {
            pushStateToTab(tab, state, force)
        }
    }

    private fun pushStateToTab(tab: BrowserTab, state: FxState, force: Boolean = true) {
        tab.webView.allowBackgroundPlayback = state.backgroundPlay
        if (!tab.hasLoaded) return
        val active = state.enabled && !state.bypassed && state.hasAnyFx()
        val rate = if (active) state.effectiveRate() else 1.0f
        val preserve = if (active) state.preservesPitch else true
        val bgKeep = state.backgroundPlay
        val sig = "$active|$rate|$preserve|$bgKeep"
        if (!force && sig == tab.lastPushedStateSig) return
        tab.lastPushedStateSig = sig

        val js = """
            (function() {
              var cfg = { active: $active, rate: $rate, preserve: $preserve, bgKeep: $bgKeep };
              window.__URAINADA_APK_CFG__ = cfg;

              // Resume auto-play & sound seamlessly after a full-page auto-next / Quick Search navigation
              try {
                var anTs = parseInt(sessionStorage.getItem('__urainada_autonext_ts') || '0', 10);
                if (anTs && (Date.now() - anTs) < 22000) {
                  sessionStorage.removeItem('__urainada_autonext_ts');
                  window.__URAINADA_USER_PAUSED__ = false;
                  window.__URAINADA_AUTONEXT_UNTIL__ = Date.now() + 18000;
                  window.__URAINADA_FORCE_UNMUTE_UNTIL__ = Date.now() + 10000;
                }
              } catch (e) {}

              if (!window.__URAINADA_TAP_TRACKED__) {
                window.__URAINADA_TAP_TRACKED__ = true;
                window.__URAINADA_LAST_TAP__ = 0;
                var markTap = function() { window.__URAINADA_LAST_TAP__ = Date.now(); };
                ['pointerdown', 'touchstart', 'mousedown', 'click', 'keydown'].forEach(function(ev) {
                  window.addEventListener(ev, markTap, true);
                });
              }

              if (cfg.bgKeep && !window.__URAINADA_BG_PATCHED__) {
                window.__URAINADA_BG_PATCHED__ = true;
                try {
                  Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                  Object.defineProperty(document, 'webkitHidden', { get: function() { return false; }, configurable: true });
                  Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                  Object.defineProperty(document, 'webkitVisibilityState', { get: function() { return 'visible'; }, configurable: true });
                  document.hasFocus = function() { return true; };
                  var stopBgEvt = function(e) {
                    if (e && e.type === 'blur' && e.target !== window && e.target !== document) {
                      return;
                    }
                    if (window.__URAINADA_APK_CFG__ && window.__URAINADA_APK_CFG__.bgKeep) {
                      e.stopImmediatePropagation();
                    }
                  };
                  ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'freeze', 'blur'].forEach(function(ev) {
                    document.addEventListener(ev, stopBgEvt, true);
                    window.addEventListener(ev, stopBgEvt, true);
                  });
                } catch (e) {}
              }

              function applyToEl(el) {
                if (!el) return;
                var c = window.__URAINADA_APK_CFG__;
                if (!c) return;
                try {
                  var adPlayer = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting');
                  if (adPlayer) return;
                  var preserveChanged = (el.__urainadaLastPreserve !== c.preserve);
                  el.__urainadaLastPreserve = c.preserve;
                  el.preservesPitch = c.preserve;
                  if ('webkitPreservesPitch' in el) el.webkitPreservesPitch = c.preserve;
                  if (preserveChanged || Math.abs(el.playbackRate - c.rate) > 0.004) {
                    if (preserveChanged && Math.abs(el.playbackRate - c.rate) <= 0.004) {
                      el.playbackRate = (c.rate > 1.0 ? c.rate - 0.01 : c.rate + 0.01);
                    }
                    el.playbackRate = c.rate;
                  }
                } catch (e) {}
              }

              function isAdShowing() {
                var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                return !!(p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting')));
              }

              function isAtTrackEnd(el) {
                if (!el) return false;
                if (el.ended) return true;
                return !!(el.paused && isFinite(el.duration) && el.duration > 8 && el.currentTime >= el.duration - 0.55);
              }

              function getCurrentYtVideoId() {
                try {
                  var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                  if (p && typeof p.getVideoData === 'function') {
                    var vd = p.getVideoData();
                    if (vd && vd.video_id) return String(vd.video_id);
                  }
                  var qv = new URLSearchParams(location.search).get('v');
                  if (qv) return qv;
                } catch (e) {}
                return '';
              }

              function extractWatchVid(href) {
                if (!href) return '';
                var m = String(href).match(/[?&]v=([A-Za-z0-9_-]{11})/);
                return m && m[1] ? m[1] : '';
              }

              function isPromotedNode(node) {
                return !!(node && node.closest && node.closest('ytm-promoted-video-renderer, ytm-promoted-sparkles-web-renderer, ytd-ad-slot-renderer, ytd-promoted-sparkles-web-renderer'));
              }

              function clickSafeNextButton() {
                var directSels = [
                  '.ytp-autonav-endscreen-upnext-play-button',
                  '.ytm-autonav-play-button',
                  '.autonav-endscreen-upnext-play-button',
                  'ytmusic-player-bar .next-button',
                  '.next-button',
                  'tp-yt-paper-icon-button.next-button',
                  '.ytp-next-button',
                  '[data-testid="control-button-skip-forward"]',
                  '.skipControl__next'
                ];
                for (var i = 0; i < directSels.length; i++) {
                  var btn = document.querySelector(directSels[i]);
                  if (btn && !btn.disabled && typeof btn.click === 'function') {
                    btn.click();
                    return true;
                  }
                }
                var allBtns = document.querySelectorAll('button[aria-label], [role="button"][aria-label]');
                for (var j = 0; j < allBtns.length; j++) {
                  var b = allBtns[j];
                  if (!b || b.disabled) continue;
                  var lbl = String(b.getAttribute('aria-label') || '').toLowerCase().trim();
                  if (!lbl) continue;
                  if (/antrean|queue|tambahkan|\badd\b|simpan|\bsave\b|bagikan|share|lainnya|more|subscribe/.test(lbl)) continue;
                  if (lbl === 'next' || lbl === 'berikutnya' ||
                      lbl.indexOf('next video') !== -1 || lbl.indexOf('next track') !== -1 ||
                      lbl.indexOf('video berikutnya') !== -1 || lbl.indexOf('lagu berikutnya') !== -1 ||
                      lbl.indexOf('putar berikutnya') !== -1 || lbl.indexOf('skip forward') !== -1) {
                    b.click();
                    return true;
                  }
                }
                return false;
              }

              function findNextWatchLink() {
                var host = (location.hostname || '').toLowerCase();
                if (host.indexOf('youtube.com') === -1 && host !== 'youtu.be') return null;
                var curVid = getCurrentYtVideoId();
                var played = window.__URAINADA_PLAYED_VIDS__ || {};

                // 1. Exact next item in active Mix / Playlist DOM (prevents jumping back to track #1)
                var plLinks = document.querySelectorAll(
                  'ytm-playlist-panel-renderer a[href*="/watch?v="], ytd-playlist-panel-renderer a[href*="/watch?v="], #playlist-items a[href*="/watch?v="]'
                );
                if (plLinks.length > 1) {
                  var curIdx = -1;
                  for (var p = 0; p < plLinks.length; p++) {
                    if (extractWatchVid(plLinks[p].href) === curVid) { curIdx = p; break; }
                  }
                  if (curIdx >= 0) {
                    for (var n = curIdx + 1; n < plLinks.length; n++) {
                      var nv = extractWatchVid(plLinks[n].href);
                      if (nv && nv !== curVid) return plLinks[n];
                    }
                  }
                }

                // 2. Up-Next / Autoplay / Related cards (prefer unplayed tracks so it never ping-pongs A <-> B)
                var groups = [
                  'ytm-playlist-panel-video-renderer[selected] ~ ytm-playlist-panel-video-renderer a[href*="/watch?v="]',
                  'ytd-playlist-panel-video-renderer[selected] ~ ytd-playlist-panel-video-renderer a[href*="/watch?v="]',
                  'ytm-autonav-bar-renderer a[href*="/watch?v="]',
                  'ytd-compact-autoplay-renderer a[href*="/watch?v="]',
                  'ytm-compact-autoplay-renderer a[href*="/watch?v="]',
                  'ytm-video-with-context-renderer a[href*="/watch?v="]',
                  'ytm-compact-video-renderer a[href*="/watch?v="]',
                  'ytd-compact-video-renderer a[href*="/watch?v="]'
                ];
                var fallbackLink = null;
                for (var g = 0; g < groups.length; g++) {
                  var links = document.querySelectorAll(groups[g]);
                  for (var k = 0; k < links.length; k++) {
                    var a = links[k];
                    if (!a || !a.href || isPromotedNode(a)) continue;
                    var vid = extractWatchVid(a.href);
                    if (!vid || vid === curVid) continue;
                    if (!played[vid]) return a;
                    if (!fallbackLink) fallbackLink = a;
                  }
                }
                return fallbackLink;
              }

              window.__URAINADA_SKIP_NEXT__ = function(allowDirectNav) {
                try {
                  if (clickSafeNextButton()) return true;
                  var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                  if (p) {
                    if (typeof p.getPlaylist === 'function' && typeof p.getPlaylistIndex === 'function' && typeof p.playVideoAt === 'function') {
                      var pl = p.getPlaylist();
                      var idx = p.getPlaylistIndex();
                      if (pl && pl.length > 0 && idx >= 0 && idx + 1 < pl.length) {
                        p.playVideoAt(idx + 1);
                        return true;
                      }
                    }
                    if (typeof p.nextVideo === 'function') {
                      var beforeVid = getCurrentYtVideoId();
                      p.nextVideo();
                      if (!allowDirectNav) return true;
                      if (getCurrentYtVideoId() !== beforeVid) return true;
                    }
                  }
                  if (allowDirectNav) {
                    var nextA = findNextWatchLink();
                    if (nextA && nextA.href) {
                      try { sessionStorage.setItem('__urainada_autonext_ts', String(Date.now())); } catch (e) {}
                      nextA.click();
                      setTimeout(function() {
                        if (getCurrentYtVideoId() === extractWatchVid(location.href) && nextA.href && location.href !== nextA.href) {
                          location.href = nextA.href;
                        }
                      }, 900);
                      return true;
                    }
                  }
                } catch (e) {}
                return false;
              };

              function tryAutoAdvanceEnded(el) {
                try {
                  var c = window.__URAINADA_APK_CFG__;
                  if (!c || !c.bgKeep || window.__URAINADA_USER_PAUSED__) return;
                  if (window.__URAINADA_LOOP_ONE__) {
                    el.loop = true;
                    try { el.currentTime = 0; } catch (e) {}
                    el.play().catch(function(){});
                    return;
                  }
                  if (isAdShowing()) return;
                  var now = Date.now();
                  var endedAt = window.__URAINADA_ENDED_AT__ || 0;
                  if (!endedAt || now > (window.__URAINADA_AUTONEXT_UNTIL__ || 0)) return;
                  var elapsed = now - endedAt;
                  var key = getCurrentYtVideoId() || (el.currentSrc || el.src || '') + '|' + location.href;
                  if (window.__URAINADA_AUTONEXT_KEY__ !== key) {
                    window.__URAINADA_AUTONEXT_KEY__ = key;
                    window.__URAINADA_AUTONEXT_STAGE__ = 0;
                  }
                  var stage = window.__URAINADA_AUTONEXT_STAGE__ || 0;

                  // Stage 1 (1.5s): Try native player Next / Up-Next button + playlist API
                  if (stage < 1 && elapsed >= 1500) {
                    window.__URAINADA_AUTONEXT_STAGE__ = 1;
                    window.__URAINADA_FORCE_UNMUTE_UNTIL__ = now + 8000;
                    if (!clickSafeNextButton()) {
                      var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                      if (p) {
                        var jumped = false;
                        if (typeof p.getPlaylist === 'function' && typeof p.getPlaylistIndex === 'function' && typeof p.playVideoAt === 'function') {
                          var pl = p.getPlaylist();
                          var idx = p.getPlaylistIndex();
                          if (pl && pl.length > 0 && idx >= 0 && idx + 1 < pl.length) {
                            p.playVideoAt(idx + 1);
                            jumped = true;
                          }
                        }
                        if (!jumped && typeof p.nextVideo === 'function') {
                          p.nextVideo();
                        }
                      }
                    }
                    return;
                  }

                  // Stage 2 (3.4s): If still stuck on ended track, SPA-click the real Mix/Up-Next watch link
                  if (stage < 2 && elapsed >= 3400) {
                    window.__URAINADA_AUTONEXT_STAGE__ = 2;
                    window.__URAINADA_FORCE_UNMUTE_UNTIL__ = now + 9000;
                    var link2 = findNextWatchLink();
                    if (link2) {
                      try { sessionStorage.setItem('__urainada_autonext_ts', String(now)); } catch (e) {}
                      link2.click();
                    }
                    return;
                  }

                  // Stage 3 (5.6s): Hard-navigate to next watch URL so locked-screen playback never stays dead
                  if (stage < 3 && elapsed >= 5600) {
                    window.__URAINADA_AUTONEXT_STAGE__ = 3;
                    window.__URAINADA_FORCE_UNMUTE_UNTIL__ = now + 10000;
                    var link3 = findNextWatchLink();
                    if (link3 && link3.href) {
                      try { sessionStorage.setItem('__urainada_autonext_ts', String(now)); } catch (e) {}
                      location.href = link3.href;
                    }
                  }
                } catch (e) {}
              }

              function maybeResumeAutoNext(el) {
                try {
                  var c = window.__URAINADA_APK_CFG__;
                  if (!el || !c || !c.bgKeep || window.__URAINADA_USER_PAUSED__) return;
                  var now = Date.now();
                  var inWindow = now < (window.__URAINADA_AUTONEXT_UNTIL__ || 0) || now < (window.__URAINADA_BG_UNTIL__ || 0);
                  if (inWindow && el.paused && !isAtTrackEnd(el) && el.readyState >= 1) {
                    el.__urainadaShouldPlay = true;
                    if (!isAdShowing() && (window.__URAINADA_FORCE_UNMUTE_UNTIL__ || 0) > now) {
                      el.defaultMuted = false;
                      if (el.muted) el.muted = false;
                      if (el.volume < 0.05) el.volume = 1.0;
                    }
                    el.play().catch(function(){});
                    var p = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                    if (p && typeof p.playVideo === 'function' && !isAdShowing()) {
                      try { p.playVideo(); } catch (e) {}
                    }
                  }
                } catch (e) {}
              }

              function hookEl(el) {
                if (!el || el.__urainadaHooked) return;
                el.__urainadaHooked = true;
                if (!el.paused && !el.ended) el.__urainadaShouldPlay = true;

                var reapply = function() {
                  if (!isAdShowing()) {
                    window.__URAINADA_USER_PAUSED__ = false;
                    window.__URAINADA_ENDED_AT__ = 0;
                    window.__URAINADA_AUTONEXT_STAGE__ = 0;
                    window.__URAINADA_AUTONEXT_KEY__ = '';
                    el.__urainadaShouldPlay = true;
                    var pv = getCurrentYtVideoId();
                    if (pv) {
                      if (!window.__URAINADA_PLAYED_VIDS__) window.__URAINADA_PLAYED_VIDS__ = {};
                      window.__URAINADA_PLAYED_VIDS__[pv] = Date.now();
                    }
                  }
                  applyToEl(el);
                };
                el.addEventListener('play', reapply);
                el.addEventListener('playing', reapply);
                var onTrackReady = function() {
                  applyToEl(el);
                  maybeResumeAutoNext(el);
                };
                el.addEventListener('loadedmetadata', onTrackReady);
                el.addEventListener('loadeddata', onTrackReady);
                el.addEventListener('canplay', onTrackReady);
                el.addEventListener('durationchange', onTrackReady);

                el.addEventListener('ended', function() {
                  var c = window.__URAINADA_APK_CFG__;
                  if (window.__URAINADA_LOOP_ONE__ && !isAdShowing()) {
                    el.loop = true;
                    el.__urainadaShouldPlay = true;
                    try { el.currentTime = 0; } catch (e) {}
                    el.play().catch(function(){});
                    return;
                  }
                  if (c && c.bgKeep && !window.__URAINADA_USER_PAUSED__) {
                    // Open 24s escalating auto-next window so Mix/Playlist transitions smoothly even when screen is off
                    el.__urainadaShouldPlay = true;
                    window.__URAINADA_AUTONEXT_UNTIL__ = Date.now() + 24000;
                    window.__URAINADA_ENDED_AT__ = Date.now();
                    window.__URAINADA_AUTONEXT_STAGE__ = 0;
                    setTimeout(function() {
                      if (isAtTrackEnd(el)) tryAutoAdvanceEnded(el);
                      else maybeResumeAutoNext(el);
                    }, 1600);
                  } else {
                    el.__urainadaShouldPlay = false;
                  }
                });

                el.addEventListener('pause', function() {
                  var c = window.__URAINADA_APK_CFG__;
                  var now = Date.now();
                  var userInitiated = (now - (window.__URAINADA_LAST_TAP__ || 0)) < 900;
                  if (userInitiated) {
                    window.__URAINADA_USER_PAUSED__ = true;
                    window.__URAINADA_AUTONEXT_UNTIL__ = 0;
                    el.__urainadaShouldPlay = false;
                    return;
                  }
                  if (el.ended || !c || !c.bgKeep || window.__URAINADA_USER_PAUSED__) {
                    return;
                  }
                  var keepWindow = now < (window.__URAINADA_BG_UNTIL__ || 0) || now < (window.__URAINADA_AUTONEXT_UNTIL__ || 0);
                  if (el.__urainadaShouldPlay && keepWindow) {
                    setTimeout(function() {
                      if (el.__urainadaShouldPlay && !window.__URAINADA_USER_PAUSED__ && el.paused && !el.ended) {
                        el.play().catch(function(){});
                      }
                    }, 90);
                  }
                });

                el.addEventListener('ratechange', function() {
                  var c = window.__URAINADA_APK_CFG__;
                  if (c && c.active && !isAdShowing() && Math.abs(el.playbackRate - c.rate) > 0.01) {
                    applyToEl(el);
                  }
                });
              }

              function pickActiveMediaEl() {
                var nodes = document.querySelectorAll('video, audio');
                var playingAudible = null, playingAny = null, loaded = null;
                for (var i = 0; i < nodes.length; i++) {
                  var n = nodes[i];
                  if (!n.paused && !n.ended && n.readyState >= 1) {
                    if (!n.muted && n.volume > 0) { playingAudible = n; break; }
                    if (!playingAny) playingAny = n;
                  }
                  if (!loaded && (n.currentSrc || n.src) && (n.duration > 0 || n.readyState >= 1)) { loaded = n; }
                }
                var chosen = playingAudible || playingAny || window.__URAINADA_ACTIVE_EL__ || loaded;
                if (chosen && document.contains(chosen)) { window.__URAINADA_ACTIVE_EL__ = chosen; return chosen; }
                return loaded || null;
              }

              function extractUniversalMetadata(el) {
                var host = (location.hostname || '').toLowerCase();
                var title = '', artist = '', artwork = '';

                function cleanText(s) {
                  return String(s || '').replace(/\s+/g, ' ').trim();
                }
                function isGenericTitle(t) {
                  var low = cleanText(t).toLowerCase();
                  return !low || /^(youtube|youtube music|spotify|soundcloud|tiktok|instagram|urainada|home|beranda|music|explore|shorts|watch|video)$/.test(low);
                }
                function isGenericArtwork(u) {
                  var low = cleanText(u).toLowerCase();
                  if (!low || low.indexOf('data:image/svg') === 0) return true;
                  return /on_platform_logo|yt_music_logo|youtube_logo|favicon|\.svg(\?|$)|\/logo[-_.]|default_avatar|apple-touch-icon|\/branding\//.test(low);
                }
                function absUrl(u) {
                  var s = cleanText(u);
                  if (!s) return '';
                  if (s.indexOf('//') === 0) return 'https:' + s;
                  try { return new URL(s, location.href).href; } catch (e) { return s; }
                }
                function upgradeThumb(u) {
                  var full = absUrl(u);
                  if (!full) return '';
                  if (full.indexOf('googleusercontent.com') !== -1 || full.indexOf('ggpht.com') !== -1) {
                    full = full.replace(/=w\d+-h\d+[^&\s]*/i, '=w544-h544-l90-rj');
                  }
                  return full;
                }
                function pickText(selectors) {
                  for (var i = 0; i < selectors.length; i++) {
                    var node = document.querySelector(selectors[i]);
                    if (node) {
                      var txt = cleanText(node.textContent || node.getAttribute('title') || '');
                      if (txt) return txt;
                    }
                  }
                  return '';
                }
                function pickImg(selectors) {
                  for (var i = 0; i < selectors.length; i++) {
                    var node = document.querySelector(selectors[i]);
                    if (!node) continue;
                    var src = node.currentSrc || node.src || node.getAttribute('src') || '';
                    if (!src && node.style && node.style.backgroundImage) {
                      var bgm = node.style.backgroundImage.match(/url\(["']?([^"')]+)["']?\)/i);
                      if (bgm && bgm[1]) src = bgm[1];
                    }
                    src = upgradeThumb(src);
                    if (src && !isGenericArtwork(src)) return src;
                  }
                  return '';
                }

                // Tier 1: navigator.mediaSession.metadata (only accept real non-generic title & artwork)
                try {
                  var ms = navigator.mediaSession && navigator.mediaSession.metadata;
                  if (ms) {
                    var msT = cleanText(ms.title);
                    var msA = cleanText(ms.artist || ms.album);
                    if (!isGenericTitle(msT)) title = msT;
                    if (!isGenericTitle(msA)) artist = msA;
                    if (ms.artwork && ms.artwork.length) {
                      var bestSrc = '', bestScore = -1;
                      for (var j = 0; j < ms.artwork.length; j++) {
                        var item = ms.artwork[j];
                        if (!item || !item.src) continue;
                        var cand = upgradeThumb(item.src);
                        if (isGenericArtwork(cand)) continue;
                        var sz = String(item.sizes || '').match(/(\d+)/);
                        var sc = sz ? parseInt(sz[1], 10) : (j + 1);
                        if (sc >= bestScore) { bestScore = sc; bestSrc = cand; }
                      }
                      if (bestSrc) artwork = bestSrc;
                    }
                  }
                } catch (e) {}

                // Tier 2: Live Platform Player API & SPA DOM (always fresh when switching songs)
                try {
                  if (host.indexOf('youtube.com') !== -1 || host === 'youtu.be') {
                    // 2A. YouTube Music live player bar DOM (gives crisp square album art + artist)
                    if (host === 'music.youtube.com') {
                      if (!title) {
                        var ymT = pickText([
                          'ytmusic-player-bar .title.ytmusic-player-bar',
                          'ytmusic-player-bar yt-formatted-string.title',
                          '.middle-controls .title',
                          'ytmusic-player-page .title'
                        ]);
                        if (!isGenericTitle(ymT)) title = ymT;
                      }
                      if (!artist) {
                        var ymA = pickText([
                          'ytmusic-player-bar .byline.ytmusic-player-bar',
                          'ytmusic-player-bar .subtitle.ytmusic-player-bar',
                          '.middle-controls .byline',
                          'ytmusic-player-page .subtitle'
                        ]);
                        if (ymA) {
                          artist = ymA.split('•').slice(0, 2).join(' • ').trim();
                        }
                      }
                      if (!artwork) {
                        artwork = pickImg([
                          'ytmusic-player-bar img.image',
                          'ytmusic-player-bar .thumbnail-image-wrapper img',
                          '#song-image img',
                          '.middle-controls img'
                        ]);
                      }
                    }

                    // 2B. YouTube / YT Music HTML5 Player getVideoData() (works on mobile & desktop!)
                    var player = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                    var vd = (player && typeof player.getVideoData === 'function') ? player.getVideoData() : null;
                    if (vd) {
                      if (!title && !isGenericTitle(vd.title)) title = cleanText(vd.title);
                      if (!artist && !isGenericTitle(vd.author)) {
                        artist = cleanText(vd.author).replace(/\s*-\s*Topic$/i, '').trim();
                      }
                    }

                    // 2C. YouTube Mobile / Desktop / Shorts DOM fallback
                    if (!title) {
                      var ytT = pickText([
                        'h2.slim-video-information-title',
                        'ytm-slim-video-metadata-section-renderer h2',
                        'h1.ytd-watch-metadata yt-formatted-string',
                        'h1.ytd-watch-metadata',
                        'ytm-reel-player-header-renderer h2',
                        '.reel-player-header-renderer h2'
                      ]);
                      if (!isGenericTitle(ytT)) title = ytT;
                    }
                    if (!artist) {
                      var ytA = pickText([
                        '.slim-owner-channel-name',
                        'ytm-slim-owner-renderer .slim-owner-channel-name',
                        'ytd-video-owner-renderer #channel-name a',
                        '#channel-name yt-formatted-string a',
                        '.reel-player-header-renderer .channel-name'
                      ]);
                      if (!isGenericTitle(ytA)) artist = ytA;
                    }

                    // 2D. Guaranteed real YouTube thumbnail from video_id (never YT Music logo!)
                    if (!artwork) {
                      var vid = (vd && vd.video_id) ? String(vd.video_id) : '';
                      if (!vid && player && typeof player.getVideoUrl === 'function') {
                        var vum = String(player.getVideoUrl() || '').match(/[?&]v=([A-Za-z0-9_-]{11})/);
                        if (vum && vum[1]) vid = vum[1];
                      }
                      if (!vid) {
                        var qp = new URLSearchParams(location.search).get('v');
                        if (qp) vid = qp;
                      }
                      if (!vid) {
                        var sm = location.pathname.match(/\/shorts\/([A-Za-z0-9_-]{11})/);
                        if (sm && sm[1]) vid = sm[1];
                      }
                      if (vid && /^[A-Za-z0-9_-]{11}$/.test(vid)) {
                        artwork = 'https://i.ytimg.com/vi/' + vid + '/hqdefault.jpg';
                      }
                    }
                  } else if (host.indexOf('spotify.com') !== -1) {
                    if (!title) {
                      var spT = pickText(['[data-testid="context-item-info-title"]', '[data-testid="now-playing-widget"] a[href*="/track/"]']);
                      if (!isGenericTitle(spT)) title = spT;
                    }
                    if (!artist) {
                      var spA = pickText(['[data-testid="context-item-info-subtitles"]', '[data-testid="now-playing-widget"] a[href*="/artist/"]']);
                      if (!isGenericTitle(spA)) artist = spA;
                    }
                    if (!artwork) {
                      artwork = pickImg(['[data-testid="cover-art-image"]', '[data-testid="now-playing-widget"] img']);
                    }
                  } else if (host.indexOf('soundcloud.com') !== -1) {
                    if (!title) {
                      var scT = pickText(['.playbackSoundBadge__titleLink', '.soundTitle__title span', '.fullHero__title span']);
                      if (!isGenericTitle(scT)) title = scT;
                    }
                    if (!artist) {
                      var scA = pickText(['.playbackSoundBadge__lightLink', '.soundTitle__usernameText']);
                      if (!isGenericTitle(scA)) artist = scA;
                    }
                    if (!artwork) {
                      artwork = pickImg(['.playbackSoundBadge__avatar span', '.listenArtworkWrapper span', 'img.sc-artwork']);
                    }
                  } else if (host.indexOf('tiktok.com') !== -1) {
                    if (!artist) {
                      var ttA = pickText(['[data-e2e="video-author-uniqueid"]', '[data-e2e="browse-username"]', '[data-e2e="search-card-user-unique-id"]']);
                      if (ttA) artist = ttA.charAt(0) === '@' ? ttA : ('@' + ttA);
                    }
                    if (!title) {
                      var ttT = pickText(['[data-e2e="video-desc"]', '[data-e2e="browse-video-desc"]', '[data-e2e="video-music"]']);
                      if (!isGenericTitle(ttT)) title = ttT;
                    }
                    if (!artwork && el) {
                      var wrap = el.closest('[data-e2e="recommend-list-item-container"], [data-e2e="browse-video"], article, div');
                      if (wrap) {
                        var wImg = wrap.querySelector('img[src]');
                        if (wImg && wImg.src && !isGenericArtwork(wImg.src)) artwork = absUrl(wImg.src);
                      }
                    }
                  } else if (host.indexOf('instagram.com') !== -1) {
                    if (!artist) {
                      var igA = pickText(['header a[href^="/"]']);
                      if (igA) artist = igA.charAt(0) === '@' ? igA : ('@' + igA);
                    }
                    if (!title) {
                      var igT = pickText(['article h1', 'article span[dir="auto"]']);
                      if (!isGenericTitle(igT)) title = igT;
                    }
                  }
                } catch (e) {}

                // Tier 3: Live document.title BEFORE static og:title (SPAs update document.title, not og:title)
                if (!title) {
                  var docT = cleanText(document.title).replace(/\s*[-|•]\s*(YouTube Music|YouTube|TikTok|SoundCloud|Spotify)\s*$/i, '').trim();
                  if (!isGenericTitle(docT)) title = docT;
                }
                if (!title) {
                  var ogT = document.querySelector('meta[property="og:title"]');
                  var ogVal = ogT && ogT.content ? cleanText(ogT.content).replace(/\s*[-|•]\s*(YouTube Music|YouTube|TikTok|SoundCloud|Spotify)\s*$/i, '').trim() : '';
                  if (!isGenericTitle(ogVal)) title = ogVal;
                }
                if (!artist) {
                  var pathMatch = location.pathname.match(/\/(@[A-Za-z0-9._-]+)/);
                  var metaAuthor = document.querySelector('meta[name="author"], meta[property="og:site_name"]');
                  artist = (pathMatch && pathMatch[1]) ? pathMatch[1] : ((metaAuthor && metaAuthor.content) ? cleanText(metaAuthor.content) : host.replace(/^www\./, ''));
                }
                if (!artwork) {
                  if (el && el.poster && !isGenericArtwork(el.poster)) artwork = absUrl(el.poster);
                  if (!artwork) {
                    var ogImg = document.querySelector('meta[property="og:image"]');
                    if (ogImg && ogImg.content && !isGenericArtwork(ogImg.content)) artwork = absUrl(ogImg.content);
                  }
                }
                return { title: title.slice(0, 140), artist: artist.slice(0, 90), artwork: artwork };
              }

              window.__URAINADA_REPORT_MEDIA__ = function(force) {
                if (!window.UraiNadaBridge || !window.UraiNadaBridge.onMediaUpdate) return;
                if (isAdShowing()) return;
                var now = Date.now();
                if (!force && (now - (window.__URAINADA_LAST_REP__ || 0)) < 1100) return;
                window.__URAINADA_LAST_REP__ = now;
                try {
                  var el = pickActiveMediaEl();
                  if (!el) {
                    if (window.__URAINADA_HAD_MEDIA__) {
                      window.__URAINADA_HAD_MEDIA__ = false;
                      window.UraiNadaBridge.onMediaUpdate(JSON.stringify({ hasMedia: false, isPlaying: false }));
                    }
                    return;
                  }
                  window.__URAINADA_HAD_MEDIA__ = true;
                  if (typeof window.__URAINADA_LOOP_ONE__ === 'boolean') {
                    el.loop = window.__URAINADA_LOOP_ONE__;
                  }
                  var meta = extractUniversalMetadata(el);
                  var dur = (isFinite(el.duration) && el.duration > 0) ? Math.round(el.duration * 1000) : 0;
                  var pos = (isFinite(el.currentTime) && el.currentTime >= 0) ? Math.round(el.currentTime * 1000) : 0;
                  var isPlaying = !el.paused && !el.ended;
                  window.UraiNadaBridge.onMediaUpdate(JSON.stringify({
                    hasMedia: true,
                    isPlaying: isPlaying,
                    title: meta.title,
                    artist: meta.artist,
                    artwork: meta.artwork,
                    durationMs: dur,
                    positionMs: pos,
                    loopOne: !!el.loop,
                    pageUrl: location.href
                  }));
                } catch (e) {}
              };

              window.__URAINADA_CHECK_EMPTY__ = function() {
                if (!window.UraiNadaBridge || !window.UraiNadaBridge.onMediaUpdate) return;
                if (isAdShowing()) return;
                var el = pickActiveMediaEl();
                if (!el) {
                  window.__URAINADA_HAD_MEDIA__ = false;
                  window.UraiNadaBridge.onMediaUpdate(JSON.stringify({ hasMedia: false, isPlaying: false }));
                }
              };

              function dismissYouTubeAutoMute() {
                try {
                  var player = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                  var adActive = !!(player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')));
                  if (adActive) return;
                  var unmuteBtns = document.querySelectorAll(
                    '.ytp-unmute, .ytp-unmute-inner, button.ytp-unmute, .ytm-unmute-button, button[class*="unmute"]'
                  );
                  var sawAutoMuteUi = false;
                  for (var u = 0; u < unmuteBtns.length; u++) {
                    var ub = unmuteBtns[u];
                    if (ub && ub.offsetParent !== null) {
                      sawAutoMuteUi = true;
                      if (typeof ub.click === 'function') ub.click();
                    }
                  }
                  if (sawAutoMuteUi || (window.__URAINADA_FORCE_UNMUTE_UNTIL__ || 0) > Date.now()) {
                    if (player) {
                      if (typeof player.unMute === 'function') player.unMute();
                      if (typeof player.setVolume === 'function') player.setVolume(100);
                    }
                    var vid = (player && player.querySelector('video')) || document.querySelector('video, audio');
                    if (vid) {
                      vid.defaultMuted = false;
                      if (vid.muted) vid.muted = false;
                      if (vid.volume < 0.05) vid.volume = 1.0;
                    }
                  }
                } catch (e) {}
              }

              function scanAll() {
                var nodes = document.querySelectorAll('video, audio');
                for (var i = 0; i < nodes.length; i++) {
                  var el = nodes[i];
                  if (!el.__urainadaMediaEvents) {
                    el.__urainadaMediaEvents = true;
                    ['play', 'playing', 'pause', 'ended', 'loadedmetadata', 'seeked'].forEach(function(ev) {
                      el.addEventListener(ev, function() {
                        if (ev === 'play' || ev === 'playing') window.__URAINADA_ACTIVE_EL__ = el;
                        window.__URAINADA_REPORT_MEDIA__(true);
                      });
                    });
                    el.addEventListener('timeupdate', function() { window.__URAINADA_REPORT_MEDIA__(false); });
                  }
                  hookEl(el);
                  applyToEl(el);
                  if (isAtTrackEnd(el)) {
                    var cEnd = window.__URAINADA_APK_CFG__;
                    if (cEnd && cEnd.bgKeep && !window.__URAINADA_USER_PAUSED__ && !isAdShowing() && !window.__URAINADA_ENDED_AT__) {
                      window.__URAINADA_ENDED_AT__ = Date.now();
                      window.__URAINADA_AUTONEXT_UNTIL__ = Date.now() + 24000;
                    }
                    tryAutoAdvanceEnded(el);
                  } else {
                    maybeResumeAutoNext(el);
                  }
                }
                dismissYouTubeAutoMute();
                window.__URAINADA_REPORT_MEDIA__(false);
              }
              window.__URAINADA_REAPPLY_FX__ = scanAll;

              if (!window.__URAINADA_OBS__) {
                window.__URAINADA_OBS__ = true;
                var obs = new MutationObserver(scanAll);
                obs.observe(document.documentElement, { childList: true, subtree: true });
                window.addEventListener('yt-navigate-finish', function() {
                  setTimeout(function(){
                    scanAll();
                    window.__URAINADA_REPORT_MEDIA__(true);
                  }, 300);
                });
                setInterval(function() {
                  var c = window.__URAINADA_APK_CFG__;
                  dismissYouTubeAutoMute();
                  if (c && (c.active || c.bgKeep)) scanAll();
                  else if (window.__URAINADA_HAD_MEDIA__) window.__URAINADA_REPORT_MEDIA__(false);
                }, 650);
              }
              scanAll();
            })();
        """.trimIndent()

        if (js.isNotEmpty()) {
            tab.webView.evaluateJavascript(js, null)
        }
    }

    private fun renderState(state: FxState) {
        val pal = state.palette
        val border = Color.parseColor("#252932")
        val bgSubtle = Color.parseColor("#1E2128")
        val textMain = Color.parseColor("#F4F5F7")
        val textMuted = Color.parseColor("#9CA3AF")
        val emerald = Color.parseColor("#10B981")

        renderBottomNav(pal)
        renderBrowserChromeToggle(pal)
        renderActiveBookmark(currentBrowserUrl, pal)
        renderTabsBadge(pal)
        fxBinder.render(state, isTempoAvailable = true)
        webProgress.progressTintList = ColorStateList.valueOf(pal.accentTextColor)
        pbActiveDl.progressTintList = ColorStateList.valueOf(pal.accentTextColor)
        pbActiveDl.indeterminateTintList = ColorStateList.valueOf(pal.accentTextColor)
        tvActiveDlStage.setTextColor(pal.accentTextColor)

        // Web vs Situs context-aware search scope toggle pill
        if (state.searchInSiteMode) {
            btnSearchScope.text = "Situs"
            btnSearchScope.background = makePillBg(pal.accentSoftColor, pal.accentColor, 7)
            btnSearchScope.setTextColor(pal.accentTextColor)
            etUrlBar.hint = "Cari di situs aktif (YT / TikTok / IG)..."
        } else {
            btnSearchScope.text = "Web"
            btnSearchScope.background = makePillBg(bgSubtle, border, 7)
            btnSearchScope.setTextColor(textMuted)
            etUrlBar.hint = "Cari di Google atau ketik situs..."
        }

        // 1-tap Exit Landscape pill right in Top Bar whenever Landscape lock is active
        btnExitLandscape.visibility = if (state.landscapeMode) View.VISIBLE else View.GONE
        if (state.landscapeMode) {
            btnExitLandscape.background = makePillBg(pal.accentSoftColor, pal.accentColor, 9)
            btnExitLandscape.setTextColor(pal.accentTextColor)
        }

        // Edition badge + Pro Download FAB & CTA
        if (downloader.isAvailable) {
            tvEditionBadge.background = makePillBg(pal.accentSoftColor, pal.accentColor, 6)
            tvEditionBadge.setTextColor(pal.accentTextColor)
            fabBrowserDownload.background = makeCircleBg(pal.accentColor, pal.accentTextColor)
            btnDlAnalyze.background = makePillBg(pal.accentColor, pal.accentColor, 9)
            btnDlAnalyze.setTextColor(Color.WHITE)
        } else {
            tvEditionBadge.background = makePillBg(bgSubtle, border, 6)
            tvEditionBadge.setTextColor(textMuted)
        }

        // Settings gear tint
        btnOpenSettings.imageTintList = ColorStateList.valueOf(textMain)

        // Active-only Anti-Blokir / Proxy indicator in Browser strip
        val netOn = state.networkMode != NetworkBypassMode.OFF
        badgeNetworkActive.visibility = if (netOn) View.VISIBLE else View.GONE
        if (netOn) {
            badgeNetworkActive.text = if (state.networkMode == NetworkBypassMode.CUSTOM_PROXY) "Proxy ON" else "Anti-Blokir ON"
            badgeNetworkActive.background = makePillBg(Color.parseColor("#1F10B981"), emerald, 8)
            badgeNetworkActive.setTextColor(emerald)
        }

        // Master power pill: disabled & dimmed until user picks an FX preset or nudges a slider
        val canToggleFx = state.hasAnyFx()
        val fxActive = state.enabled && canToggleFx
        btnMainPower.isEnabled = canToggleFx
        btnMainPower.isClickable = canToggleFx
        btnMainPower.alpha = if (canToggleFx) 1.0f else 0.42f
        if (fxActive) {
            btnMainPower.text = if (state.bypassed) "Asli" else "Aktif"
            btnMainPower.background = makePillBg(pal.accentColor, pal.accentColor, 9)
            btnMainPower.setTextColor(Color.WHITE)
        } else {
            btnMainPower.text = "Mati"
            btnMainPower.background = makePillBg(bgSubtle, border, 9)
            btnMainPower.setTextColor(textMuted)
        }

        renderServiceStatus(state)
        if (downloader.isAvailable && activeTab == 2) {
            renderDownloadHistory()
        }
    }

    private fun renderServiceStatus(state: FxState) {
        val bubbleOn = FloatingFxService.isBubbleVisible
        val target = AudioDspManager.getActiveTargetLabel()
        val emerald = Color.parseColor("#10B981")
        val border = Color.parseColor("#252932")
        val bgSubtle = Color.parseColor("#1E2128")
        val textMain = Color.parseColor("#F4F5F7")

        val fxActive = state.enabled && state.hasAnyFx()
        tvMainStatus.text = when {
            bubbleOn && fxActive -> "Panel Mengambang ON · $target"
            bubbleOn -> "Panel Mengambang ON · Pilih preset di bawah"
            fxActive -> target
            else -> "DSP Global siap · Pilih preset atau geser EQ"
        }

        val pal = state.palette
        if (bubbleOn) {
            btnQuickFloating.background = makePillBg(Color.parseColor("#2210B981"), emerald, 9)
            ivQuickFloating.imageTintList = ColorStateList.valueOf(emerald)
            tvQuickFloating.setTextColor(emerald)
            tvQuickFloating.text = "Mengambang"
            dotQuickFloating.visibility = View.VISIBLE
            dotQuickFloating.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(emerald)
            }
        } else {
            btnQuickFloating.background = makePillBg(bgSubtle, pal.accentColor, 9)
            ivQuickFloating.imageTintList = ColorStateList.valueOf(pal.accentTextColor)
            tvQuickFloating.setTextColor(textMain)
            tvQuickFloating.text = "Mengambang"
            dotQuickFloating.visibility = View.GONE
        }
    }
}
