package id.web.bened.urainada.fx

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Unified network routing controller for UraiNada Lite & Pro:
 * - Starts/stops LocalBypassProxy on a dedicated background thread (prevents NetworkOnMainThreadException)
 * - Applies Anti-Blokir (DoH + TCP SNI Split) or Custom Proxy cleanly to WebView via ProxyController
 * - Exposes active proxy URL for yt-dlp (--proxy) and java.net.Proxy for direct HTML5 media downloads
 */
object NetworkBypassManager {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeProxyUrl: String? = null

    fun getActiveProxyUrl(): String? = activeProxyUrl

    fun applyFromState(context: Context, state: FxState, onApplied: ((String) -> Unit)? = null) {
        when (state.networkMode) {
            NetworkBypassMode.OFF -> {
                ioExecutor.execute {
                    LocalBypassProxy.stop()
                    activeProxyUrl = null
                    mainHandler.post {
                        clearWebViewProxy { onApplied?.invoke("Mode Normal aktif (koneksi standar HP)") }
                    }
                }
            }

            NetworkBypassMode.ANTI_BLOCK -> {
                ioExecutor.execute {
                    val port = runCatching { LocalBypassProxy.start() }.getOrElse { -1 }
                    if (port <= 0) {
                        activeProxyUrl = null
                        mainHandler.post {
                            clearWebViewProxy { onApplied?.invoke("Gagal menyalakan Anti-Blokir lokal") }
                        }
                        return@execute
                    }
                    val proxyUrl = "http://127.0.0.1:$port"
                    activeProxyUrl = proxyUrl
                    mainHandler.post {
                        setWebViewProxy(proxyUrl) {
                            onApplied?.invoke("Anti-Blokir bawaan aktif (DoH + Bypass DPI)")
                        }
                    }
                }
            }

            NetworkBypassMode.CUSTOM_PROXY -> {
                val normalized = normalizeProxyUrl(state.customProxyUrl)
                ioExecutor.execute {
                    LocalBypassProxy.stop()
                    if (normalized == null) {
                        activeProxyUrl = null
                        mainHandler.post {
                            clearWebViewProxy { onApplied?.invoke("Alamat proxy sendiri tidak valid") }
                        }
                        return@execute
                    }
                    activeProxyUrl = normalized
                    mainHandler.post {
                        setWebViewProxy(normalized) {
                            onApplied?.invoke("Proxy sendiri aktif ($normalized)")
                        }
                    }
                }
            }
        }
    }

    fun shutdown() {
        ioExecutor.execute {
            LocalBypassProxy.stop()
            activeProxyUrl = null
        }
    }

    fun normalizeProxyUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.contains("://")) trimmed else "http://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme !in listOf("http", "https", "socks", "socks4", "socks5")) return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port in 1..65535) uri.port else return null
        val userInfo = uri.rawUserInfo?.let { "$it@" } ?: ""
        return "$scheme://$userInfo$host:$port"
    }

    fun toJavaProxy(): Proxy {
        val raw = activeProxyUrl ?: return Proxy.NO_PROXY
        val uri = runCatching { URI(raw) }.getOrNull() ?: return Proxy.NO_PROXY
        val host = uri.host ?: return Proxy.NO_PROXY
        val port = uri.port.takeIf { it in 1..65535 } ?: return Proxy.NO_PROXY
        val type = if (uri.scheme?.startsWith("socks", ignoreCase = true) == true) {
            Proxy.Type.SOCKS
        } else {
            Proxy.Type.HTTP
        }
        return Proxy(type, InetSocketAddress(host, port))
    }

    fun openProxiedConnection(
        urlStr: String,
        referer: String? = null,
        cookie: String? = null,
        userAgent: String? = null,
        method: String = "GET",
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 20_000
    ): HttpURLConnection {
        val conn = URL(urlStr).openConnection(toJavaProxy()) as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = true
        if (!userAgent.isNullOrBlank()) conn.setRequestProperty("User-Agent", userAgent)
        if (!referer.isNullOrBlank()) conn.setRequestProperty("Referer", referer)
        if (!cookie.isNullOrBlank()) conn.setRequestProperty("Cookie", cookie)
        return conn
    }

    private fun setWebViewProxy(proxyRule: String, onDone: () -> Unit) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onDone()
            return
        }
        runCatching {
            val config = ProxyConfig.Builder()
                .addProxyRule(proxyRule)
                .addBypassRule("127.0.0.1")
                .addBypassRule("localhost")
                .addBypassRule("<local>")
                .build()
            ProxyController.getInstance().setProxyOverride(
                config,
                { cmd -> cmd.run() },
                { onDone() }
            )
        }.onFailure { onDone() }
    }

    private fun clearWebViewProxy(onDone: () -> Unit) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onDone()
            return
        }
        runCatching {
            ProxyController.getInstance().clearProxyOverride(
                { cmd -> cmd.run() },
                { onDone() }
            )
        }.onFailure { onDone() }
    }

    /**
     * Compact, sleek 3-choice Obsidian modal: Normal / Bawaan Aplikasi / Proxy Sendiri.
     */
    fun showSettingsDialog(context: Context, onChanged: (FxState) -> Unit) {
        val current = FxRepository.getState()
        val pal = current.palette
        var selectedMode = current.networkMode

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val dm = context.resources.displayMetrics
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            dm.widthPixels > dm.heightPixels

        fun dp(v: Int): Int = (v * dm.density).toInt()
        fun pillBg(fill: Int, stroke: Int, radius: Int = 9): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.parseColor("#16181D"), Color.parseColor("#353B47"), 14)
            setPadding(dp(12), dp(11), dp(12), dp(11))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvTitle = TextView(context).apply {
            text = "Anti-Blokir & Proxy"
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 12.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnX = TextView(context).apply {
            text = "X"
            setTextColor(Color.parseColor("#F87171"))
            textSize = 10.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 7)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(tvTitle)
        header.addView(btnX)
        root.addView(header)

        val scroll = ScrollView(context).apply {
            val maxH = (dm.heightPixels * 0.56f).toInt().coerceAtLeast(dp(150))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (isLandscape) maxH else ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val optionCards = LinkedHashMap<NetworkBypassMode, LinearLayout>()
        val optionTitles = LinkedHashMap<NetworkBypassMode, TextView>()
        val optionDots = LinkedHashMap<NetworkBypassMode, View>()

        val etCustomProxy = EditText(context).apply {
            setText(current.customProxyUrl)
            hint = "http://ip:port atau socks5://ip:port"
            setTextColor(Color.parseColor("#F4F5F7"))
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 11f
            setSingleLine(true)
            background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#353B47"), 8)
            setPadding(dp(9), dp(7), dp(9), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            }
        }

        fun renderSelection() {
            val border = Color.parseColor("#252932")
            val bgDark = Color.parseColor("#0E0F12")
            val textMain = Color.parseColor("#F4F5F7")
            val dotOff = Color.parseColor("#353B47")
            for ((mode, card) in optionCards) {
                val active = mode == selectedMode
                card.background = if (active) {
                    pillBg(pal.accentSoftColor, pal.accentColor, 9)
                } else {
                    pillBg(bgDark, border, 9)
                }
                optionTitles[mode]?.setTextColor(if (active) pal.accentTextColor else textMain)
                optionDots[mode]?.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (active) pal.accentColor else Color.TRANSPARENT)
                    setStroke(dp(2), if (active) pal.accentTextColor else dotOff)
                }
            }
            etCustomProxy.visibility = if (selectedMode == NetworkBypassMode.CUSTOM_PROXY) View.VISIBLE else View.GONE
        }

        val entries = listOf(
            Triple(NetworkBypassMode.OFF, "Normal", "Koneksi standar HP / VPN HP"),
            Triple(NetworkBypassMode.ANTI_BLOCK, "Bawaan Aplikasi", "Anti-Blokir DoH + bypass DPI lokal"),
            Triple(NetworkBypassMode.CUSTOM_PROXY, "Proxy Sendiri", "HTTP / SOCKS5 kustom")
        )

        for ((mode, title, sub) in entries) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(5)
                }
                setOnClickListener {
                    selectedMode = mode
                    renderSelection()
                }
            }
            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply {
                    marginEnd = dp(9)
                }
            }
            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val t = TextView(context).apply {
                text = title
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val s = TextView(context).apply {
                text = sub
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 9.5f
                setSingleLine(true)
            }
            textCol.addView(t)
            textCol.addView(s)
            card.addView(dot)
            card.addView(textCol)
            optionCards[mode] = card
            optionTitles[mode] = t
            optionDots[mode] = dot
            body.addView(card)
        }

        body.addView(etCustomProxy)
        scroll.addView(body)
        root.addView(scroll)

        val btnSave = TextView(context).apply {
            text = "Simpan"
            gravity = Gravity.CENTER
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = pillBg(pal.accentColor, pal.accentColor, 9)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
            setOnClickListener {
                val proxyInput = etCustomProxy.text?.toString()?.trim().orEmpty()
                if (selectedMode == NetworkBypassMode.CUSTOM_PROXY && normalizeProxyUrl(proxyInput) == null) {
                    Toast.makeText(
                        context,
                        "Format proxy tidak valid. Contoh: host:port atau socks5://host:port",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }
                FxRepository.update(context) {
                    it.copy(networkMode = selectedMode, customProxyUrl = proxyInput)
                }
                val updated = FxRepository.getState()
                dialog.dismiss()
                onChanged(updated)
            }
        }
        root.addView(btnSave)

        renderSelection()
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxW = if (isLandscape) dp(360) else dp(316)
            val w = (dm.widthPixels * 0.84f).toInt().coerceAtMost(maxW)
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
