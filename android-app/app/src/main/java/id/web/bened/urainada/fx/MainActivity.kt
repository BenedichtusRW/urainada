package id.web.bened.urainada.fx

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.net.URLEncoder

class MainActivity : AppCompatActivity() {

    companion object {
        private const val URL_YT_MUSIC = "https://music.youtube.com/"
        private const val URL_YOUTUBE = "https://m.youtube.com/"
        private const val URL_SOUNDCLOUD = "https://m.soundcloud.com/"
        private const val URL_URAINADA = "https://urainada.bened.web.id/"

        private const val UA_MOBILE_CLEAN =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val UA_DESKTOP =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private lateinit var topHeaderBar: View
    private lateinit var panelFxTab: View
    private lateinit var panelBrowserTab: View
    private lateinit var browserChromeContainer: View
    private lateinit var btnToggleBrowserBars: TextView
    private lateinit var tabFx: TextView
    private lateinit var tabBrowser: TextView
    private lateinit var btnLandscape: TextView
    private lateinit var btnMainPower: TextView
    private lateinit var btnToggleBubble: TextView
    private lateinit var tvMainStatus: TextView
    private lateinit var tvBgPlayBadge: TextView
    private lateinit var btnBackgroundPlay: View
    private lateinit var btnDesktopMode: TextView
    private lateinit var etUrlBar: EditText
    private lateinit var webProgress: ProgressBar
    private lateinit var webView: BackgroundWebView

    private lateinit var dotGold: View
    private lateinit var dotIndigo: View
    private lateinit var dotTeal: View

    private lateinit var fxBinder: FxPanelBinder

    private var activeTab = 0 // 0 = Kontrol FX, 1 = Browser Musik
    private var browserLoadedOnce = false
    private var browserBarsHidden = false
    private var pendingBubbleAfterPermission = false
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = fileUploadCallback
            fileUploadCallback = null
            if (cb == null) return@registerForActivityResult

            if (result.resultCode != RESULT_OK || result.data == null) {
                cb.onReceiveValue(null)
                return@registerForActivityResult
            }

            val data = result.data!!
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
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            // Service still runs cleanly either way
        }

    private val stateListener: (FxState) -> Unit = { state ->
        runOnUiThread {
            renderState(state)
            pushStateToWebView(state)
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

        // Android 15 (targetSdk 35) edge-to-edge safe system-bar inset padding
        val root = findViewById<View>(R.id.mainRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        bindViews()
        setupWebView()
        setupInteractions()
        setupBackNavigation()
        requestNotificationPermissionIfNeeded()

        val initial = FxRepository.getState()
        webView.allowBackgroundPlayback = initial.backgroundPlay
        applyOrientation(initial.landscapeMode)
        applyResponsiveLayout(initial.landscapeMode || isCurrentScreenLandscape())
        renderState(initial)
        selectTab(0)

        // Ensure foreground audio DSP + background service is active when effects or background play are enabled
        if (initial.enabled || initial.backgroundPlay) {
            FloatingFxService.startAudioKeepAlive(this)
        }

        FxRepository.addListener(stateListener)
        FloatingFxService.addServiceStateListener(serviceStateListener)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.resumeTimers()
        if (pendingBubbleAfterPermission && Settings.canDrawOverlays(this)) {
            pendingBubbleAfterPermission = false
            FloatingFxService.startWithBubble(this)
            Toast.makeText(this, "Panel Mengambang UraiNada FX aktif!", Toast.LENGTH_SHORT).show()
        }
        applyResponsiveLayout(isCurrentScreenLandscape())
        renderServiceStatus(FxRepository.getState())
    }

    override fun onPause() {
        super.onPause()
        val bg = FxRepository.getState().backgroundPlay
        webView.allowBackgroundPlayback = bg
        // Keep WebView + HTML5 <video> alive while Background Play is ON so YouTube & YT Music continue on screen lock
        if (!bg) {
            webView.onPause()
        } else if (browserLoadedOnce) {
            FloatingFxService.startAudioKeepAlive(this)
            nudgeWebViewBackgroundKeepAlive()
        }
    }

    override fun onStop() {
        super.onStop()
        if (FxRepository.getState().backgroundPlay && browserLoadedOnce) {
            FloatingFxService.startAudioKeepAlive(this)
            nudgeWebViewBackgroundKeepAlive()
        }
    }

    override fun onDestroy() {
        FxRepository.removeListener(stateListener)
        FloatingFxService.removeServiceStateListener(serviceStateListener)
        fileUploadCallback?.onReceiveValue(null)
        fileUploadCallback = null
        webView.destroy()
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

    private fun isCurrentScreenLandscape(): Boolean {
        val dm = resources.displayMetrics
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            dm.widthPixels > dm.heightPixels
    }

    private fun applyResponsiveLayout(isLandscape: Boolean) {
        // Slimmer top bar in landscape so Browser & Controls get maximum vertical breathing room
        val lp = topHeaderBar.layoutParams
        lp.height = dp(if (isLandscape) 38 else 48)
        topHeaderBar.layoutParams = lp

        tabFx.text = if (isLandscape) "Kontrol FX" else "Kontrol"
        fxBinder.setLandscapeLayout(isLandscape)

        // Update Browser bar collapse button visibility & state
        renderBrowserChromeToggle(FxRepository.getState().palette)
    }

    private fun bindViews() {
        topHeaderBar = findViewById(R.id.topHeaderBar)
        panelFxTab = findViewById(R.id.panelFxTab)
        panelBrowserTab = findViewById(R.id.panelBrowserTab)
        browserChromeContainer = findViewById(R.id.browserChromeContainer)
        btnToggleBrowserBars = findViewById(R.id.btnToggleBrowserBars)
        tabFx = findViewById(R.id.tabFx)
        tabBrowser = findViewById(R.id.tabBrowser)
        btnLandscape = findViewById(R.id.btnLandscape)
        btnMainPower = findViewById(R.id.btnMainPower)
        btnToggleBubble = findViewById(R.id.btnToggleBubble)
        tvMainStatus = findViewById(R.id.tvMainStatus)
        tvBgPlayBadge = findViewById(R.id.tvBgPlayBadge)
        btnBackgroundPlay = findViewById(R.id.btnBackgroundPlay)
        btnDesktopMode = findViewById(R.id.btnDesktopMode)
        etUrlBar = findViewById(R.id.etUrlBar)
        webProgress = findViewById(R.id.webProgress)
        webView = findViewById(R.id.musicWebView)

        dotGold = findViewById(R.id.dotGold)
        dotIndigo = findViewById(R.id.dotIndigo)
        dotTeal = findViewById(R.id.dotTeal)

        fxBinder = FxPanelBinder(this, panelFxTab)
    }

    private fun setupInteractions() {
        tabFx.setOnClickListener { selectTab(0) }
        tabBrowser.setOnClickListener { selectTab(1) }

        dotGold.setOnClickListener {
            FxRepository.update(this) { it.copy(palette = PaletteTheme.GOLD) }
        }
        dotIndigo.setOnClickListener {
            FxRepository.update(this) { it.copy(palette = PaletteTheme.INDIGO) }
        }
        dotTeal.setOnClickListener {
            FxRepository.update(this) { it.copy(palette = PaletteTheme.TEAL) }
        }

        btnToggleBrowserBars.setOnClickListener {
            browserBarsHidden = !browserBarsHidden
            renderBrowserChromeToggle(FxRepository.getState().palette)
        }

        btnLandscape.setOnClickListener {
            val next = !FxRepository.getState().landscapeMode
            FxRepository.update(this) { it.copy(landscapeMode = next) }
            applyOrientation(next)
            applyResponsiveLayout(next)
        }

        btnMainPower.setOnClickListener {
            val next = !FxRepository.getState().enabled
            FxRepository.update(this) { it.copy(enabled = next, bypassed = false) }
            if (next) {
                FloatingFxService.startAudioKeepAlive(this)
            }
        }

        btnToggleBubble.setOnClickListener {
            toggleFloatingBubble()
        }

        findViewById<View>(R.id.btnOpenMusicBrowser).setOnClickListener {
            selectTab(1)
            loadUrlInBrowser(URL_YT_MUSIC)
        }

        btnBackgroundPlay.setOnClickListener {
            val next = !FxRepository.getState().backgroundPlay
            webView.allowBackgroundPlayback = next
            FxRepository.update(this) { it.copy(backgroundPlay = next) }
            if (next) {
                FloatingFxService.startAudioKeepAlive(this)
            }
        }

        findViewById<View>(R.id.btnClearCache).setOnClickListener {
            webView.clearCache(true)
            Toast.makeText(this, "Cache browser berhasil dibersihkan.", Toast.LENGTH_SHORT).show()
        }

        // Mini-Browser controls
        findViewById<View>(R.id.btnWebBack).setOnClickListener {
            if (webView.canGoBack()) webView.goBack()
        }
        findViewById<View>(R.id.btnWebReload).setOnClickListener {
            webView.reload()
        }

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

        btnDesktopMode.setOnClickListener {
            val next = !FxRepository.getState().desktopMode
            FxRepository.update(this) { it.copy(desktopMode = next) }
            applyWebViewDesktopMode(next, reloadIfLoaded = true)
        }

        findViewById<View>(R.id.bmYtMusic).setOnClickListener { loadUrlInBrowser(URL_YT_MUSIC) }
        findViewById<View>(R.id.bmYouTube).setOnClickListener { loadUrlInBrowser(URL_YOUTUBE) }
        findViewById<View>(R.id.bmSoundCloud).setOnClickListener { loadUrlInBrowser(URL_SOUNDCLOUD) }
        findViewById<View>(R.id.bmUraiNadaWeb).setOnClickListener { loadUrlInBrowser(URL_URAINADA) }
        findViewById<View>(R.id.bmQuickBubble).setOnClickListener { toggleFloatingBubble() }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeTab == 1 && webView.canGoBack()) {
                    webView.goBack()
                } else if (activeTab == 1) {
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
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun toggleFloatingBubble() {
        if (FloatingFxService.isBubbleVisible) {
            val intent = Intent(this, FloatingFxService::class.java).apply {
                action = FloatingFxService.ACTION_HIDE_OVERLAY
            }
            startService(intent)
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            pendingBubbleAfterPermission = true
            Toast.makeText(
                this,
                "Izinkan 'Tampilkan di atas aplikasi lain' untuk memunculkan Panel Mengambang UraiNada FX.",
                Toast.LENGTH_LONG
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }

        FloatingFxService.startWithBubble(this)
    }

    private fun applyOrientation(landscape: Boolean) {
        requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun selectTab(index: Int) {
        activeTab = index
        panelFxTab.visibility = if (index == 0) View.VISIBLE else View.GONE
        panelBrowserTab.visibility = if (index == 1) View.VISIBLE else View.GONE
        if (index == 1 && !browserLoadedOnce) {
            loadUrlInBrowser(URL_YT_MUSIC)
        }
        renderTabButtons(FxRepository.getState().palette)
        renderBrowserChromeToggle(FxRepository.getState().palette)
    }

    private fun renderBrowserChromeToggle(pal: PaletteTheme) {
        val onBrowser = activeTab == 1
        btnToggleBrowserBars.visibility = if (onBrowser) View.VISIBLE else View.GONE
        browserChromeContainer.visibility = if (onBrowser && !browserBarsHidden) View.VISIBLE else View.GONE
        if (browserBarsHidden) {
            btnToggleBrowserBars.text = "Bar"
            btnToggleBrowserBars.background = makePillBg(pal.accentColor, pal.accentColor, 8)
            btnToggleBrowserBars.setTextColor(Color.WHITE)
        } else {
            btnToggleBrowserBars.text = "Penuh"
            btnToggleBrowserBars.background = makePillBg(Color.parseColor("#1E2128"), Color.parseColor("#252932"), 8)
            btnToggleBrowserBars.setTextColor(Color.parseColor("#9CA3AF"))
        }
    }

    private fun renderTabButtons(pal: PaletteTheme) {
        val muted = Color.parseColor("#9CA3AF")
        if (activeTab == 0) {
            tabFx.background = makePillBg(pal.accentColor, pal.accentColor, 8)
            tabFx.setTextColor(Color.WHITE)
            tabBrowser.background = null
            tabBrowser.setTextColor(muted)
        } else {
            tabBrowser.background = makePillBg(pal.accentColor, pal.accentColor, 8)
            tabBrowser.setTextColor(Color.WHITE)
            tabFx.background = null
            tabFx.setTextColor(muted)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowContentAccess = true
        settings.allowFileAccess = false
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(webView, true)

        applyWebViewDesktopMode(FxRepository.getState().desktopMode, reloadIfLoaded = false)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase() ?: return false
                if (scheme == "http" || scheme == "https") {
                    return false
                }
                // Block forced intent:// redirects to YouTube/Spotify Play Store apps so media stays inside browser
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!url.isNullOrBlank()) {
                    etUrlBar.setText(url)
                }
                pushStateToWebView(FxRepository.getState())
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!url.isNullOrBlank()) {
                    etUrlBar.setText(url)
                }
                pushStateToWebView(FxRepository.getState())
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                webProgress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                webProgress.progress = newProgress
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

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@setDownloadListener
            runCatching {
                val req = DownloadManager.Request(Uri.parse(url))
                val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                req.setMimeType(mimeType)
                req.addRequestHeader("User-Agent", userAgent)
                req.setTitle(fileName)
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                dm.enqueue(req)
                Toast.makeText(this, "Mengunduh $fileName...", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun applyWebViewDesktopMode(desktop: Boolean, reloadIfLoaded: Boolean) {
        val settings = webView.settings
        settings.userAgentString = if (desktop) UA_DESKTOP else UA_MOBILE_CLEAN
        settings.useWideViewPort = desktop
        settings.loadWithOverviewMode = desktop
        if (reloadIfLoaded && browserLoadedOnce) {
            val cur = webView.url ?: URL_YT_MUSIC
            val target = if (desktop && cur.contains("://m.youtube.com")) {
                cur.replace("://m.youtube.com", "://www.youtube.com")
            } else if (!desktop && cur.contains("://www.youtube.com")) {
                cur.replace("://www.youtube.com", "://m.youtube.com")
            } else {
                cur
            }
            webView.loadUrl(target)
        }
    }

    private fun navigateFromInput(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return
        val target = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                "https://music.youtube.com/search?q=$encoded"
            }
        }
        loadUrlInBrowser(target)
    }

    private fun loadUrlInBrowser(url: String) {
        browserLoadedOnce = true
        etUrlBar.setText(url)
        webView.loadUrl(url)
        if (FxRepository.getState().backgroundPlay || FxRepository.getState().enabled) {
            FloatingFxService.startAudioKeepAlive(this)
        }
    }

    private fun nudgeWebViewBackgroundKeepAlive() {
        if (!browserLoadedOnce) return
        val js = """
            (function() {
              var c = window.__URAINADA_APK_CFG__;
              if (!c || !c.bgKeep) return;
              window.__URAINADA_BG_UNTIL__ = Date.now() + 4000;
              function kick() {
                var nodes = document.querySelectorAll('video, audio');
                for (var i = 0; i < nodes.length; i++) {
                  var el = nodes[i];
                  if (el.__urainadaShouldPlay && el.paused && !el.ended) {
                    el.play().catch(function(){});
                  }
                }
              }
              setTimeout(kick, 80);
              setTimeout(kick, 320);
              setTimeout(kick, 900);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun pushStateToWebView(state: FxState) {
        webView.allowBackgroundPlayback = state.backgroundPlay
        if (!browserLoadedOnce) return
        val active = state.enabled && !state.bypassed
        val rate = if (active) state.effectiveRate() else 1.0f
        val preserve = if (active) state.preservesPitch else true
        val bgKeep = state.backgroundPlay

        val js = """
            (function() {
              var cfg = { active: $active, rate: $rate, preserve: $preserve, bgKeep: $bgKeep };
              window.__URAINADA_APK_CFG__ = cfg;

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
                  el.preservesPitch = c.preserve;
                  if ('webkitPreservesPitch' in el) el.webkitPreservesPitch = c.preserve;
                  if (Math.abs(el.playbackRate - c.rate) > 0.004) {
                    el.playbackRate = c.rate;
                  }
                } catch (e) {}
              }

              function hookEl(el) {
                if (!el || el.__urainadaHooked) return;
                el.__urainadaHooked = true;
                if (!el.paused && !el.ended) el.__urainadaShouldPlay = true;

                var reapply = function() {
                  el.__urainadaShouldPlay = true;
                  applyToEl(el);
                };
                el.addEventListener('play', reapply);
                el.addEventListener('playing', reapply);
                el.addEventListener('loadedmetadata', function() { applyToEl(el); });
                el.addEventListener('durationchange', function() { applyToEl(el); });
                el.addEventListener('ended', function() { el.__urainadaShouldPlay = false; });

                el.addEventListener('pause', function() {
                  var c = window.__URAINADA_APK_CFG__;
                  var now = Date.now();
                  var userInitiated = (now - (window.__URAINADA_LAST_TAP__ || 0)) < 900;
                  if (userInitiated || el.ended || !c || !c.bgKeep) {
                    el.__urainadaShouldPlay = false;
                    return;
                  }
                  // Auto-resume non-user pauses fired by YouTube mobile when screen locks or app backgrounds
                  if (el.__urainadaShouldPlay && now < (window.__URAINADA_BG_UNTIL__ || 0)) {
                    setTimeout(function() {
                      if (el.__urainadaShouldPlay && el.paused && !el.ended) {
                        el.play().catch(function(){});
                      }
                    }, 90);
                  }
                });

                el.addEventListener('ratechange', function() {
                  var c = window.__URAINADA_APK_CFG__;
                  if (c && c.active && Math.abs(el.playbackRate - c.rate) > 0.01) {
                    applyToEl(el);
                  }
                });
              }

              function scanAll() {
                var nodes = document.querySelectorAll('video, audio');
                for (var i = 0; i < nodes.length; i++) {
                  hookEl(nodes[i]);
                  applyToEl(nodes[i]);
                }
              }

              if (!window.__URAINADA_OBS__) {
                window.__URAINADA_OBS__ = true;
                var obs = new MutationObserver(scanAll);
                obs.observe(document.documentElement, { childList: true, subtree: true });
                window.addEventListener('yt-navigate-finish', function() { setTimeout(scanAll, 250); });
              }
              scanAll();
            })();
        """.trimIndent()

        webView.evaluateJavascript(js, null)
    }

    private fun renderState(state: FxState) {
        val pal = state.palette
        val border = Color.parseColor("#252932")
        val bgSubtle = Color.parseColor("#1E2128")
        val textMain = Color.parseColor("#F4F5F7")
        val textMuted = Color.parseColor("#9CA3AF")

        renderTabButtons(pal)
        renderBrowserChromeToggle(pal)
        fxBinder.render(state)

        // Palette swatch circles
        fun styleSwatch(view: View, fill: Int, selected: Boolean) {
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
                setStroke(dp(if (selected) 2 else 1), if (selected) Color.WHITE else border)
            }
        }
        styleSwatch(dotGold, Color.parseColor("#F59E0B"), pal == PaletteTheme.GOLD)
        styleSwatch(dotIndigo, Color.parseColor("#6366F1"), pal == PaletteTheme.INDIGO)
        styleSwatch(dotTeal, Color.parseColor("#14B8A6"), pal == PaletteTheme.TEAL)

        // Landscape button
        if (state.landscapeMode) {
            btnLandscape.background = makePillBg(pal.accentColor, pal.accentColor, 8)
            btnLandscape.setTextColor(Color.WHITE)
        } else {
            btnLandscape.background = makePillBg(bgSubtle, border, 8)
            btnLandscape.setTextColor(textMain)
        }

        // Desktop mode button
        if (state.desktopMode) {
            btnDesktopMode.background = makePillBg(pal.accentColor, pal.accentColor, 8)
            btnDesktopMode.setTextColor(Color.WHITE)
        } else {
            btnDesktopMode.background = makePillBg(bgSubtle, border, 8)
            btnDesktopMode.setTextColor(textMuted)
        }

        // Main power pill
        if (state.enabled) {
            btnMainPower.text = if (state.bypassed) "Asli" else "Aktif"
            btnMainPower.background = makePillBg(pal.accentColor, pal.accentColor, 9)
            btnMainPower.setTextColor(Color.WHITE)
        } else {
            btnMainPower.text = "Mati"
            btnMainPower.background = makePillBg(bgSubtle, border, 9)
            btnMainPower.setTextColor(textMuted)
        }

        // Background play toggle
        btnBackgroundPlay.background = if (state.backgroundPlay) {
            makePillBg(pal.accentSoftColor, pal.accentColor, 10)
        } else {
            makePillBg(Color.parseColor("#0E0F12"), border, 10)
        }
        tvBgPlayBadge.text = if (state.backgroundPlay) "AKTIF" else "MATI"
        tvBgPlayBadge.background = if (state.backgroundPlay) {
            makePillBg(pal.accentColor, pal.accentColor, 6)
        } else {
            makePillBg(bgSubtle, border, 6)
        }
        tvBgPlayBadge.setTextColor(if (state.backgroundPlay) Color.WHITE else textMuted)

        renderServiceStatus(state)
    }

    private fun renderServiceStatus(state: FxState) {
        val pal = state.palette
        val bubbleOn = FloatingFxService.isBubbleVisible
        val target = AudioDspManager.getActiveTargetLabel()
        tvMainStatus.text = when {
            bubbleOn && state.enabled -> "Panel Mengambang Aktif · $target"
            bubbleOn -> "Panel Mengambang Aktif · Pilih preset untuk mulai efek"
            state.enabled -> "DSP Aktif · $target"
            else -> "Tombol pintas di atas Spotify, YouTube, YT Music & TikTok"
        }

        if (bubbleOn) {
            btnToggleBubble.text = "Sembunyikan Panel Mengambang"
            btnToggleBubble.background = makePillBg(pal.accentSoftColor, pal.accentColor, 11)
            btnToggleBubble.setTextColor(pal.accentTextColor)
        } else {
            btnToggleBubble.text = "Tampilkan Panel Mengambang"
            btnToggleBubble.background = makePillBg(pal.accentColor, pal.accentColor, 11)
            btnToggleBubble.setTextColor(Color.WHITE)
        }
    }
}
