package id.web.bened.urainada.fx

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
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

/**
 * Unified network routing controller for UraiNada Lite & Pro:
 * - Applies Anti-Blokir (LocalBypassProxy DoH 1.1.1.1 + TLS SNI Split) or Custom Proxy to WebView via ProxyController
 * - Exposes active proxy URL for yt-dlp (--proxy) and java.net.Proxy for Photo/Web Media downloads
 */
object NetworkBypassManager {

    @Volatile
    private var activeProxyUrl: String? = null

    fun getActiveProxyUrl(): String? = activeProxyUrl

    fun applyFromState(context: Context, state: FxState, onApplied: ((String) -> Unit)? = null) {
        when (state.networkMode) {
            NetworkBypassMode.OFF -> {
                LocalBypassProxy.stop()
                activeProxyUrl = null
                clearWebViewProxy { onApplied?.invoke("Jaringan normal (Anti-Blokir mati)") }
            }

            NetworkBypassMode.ANTI_BLOCK -> {
                val port = runCatching { LocalBypassProxy.start() }.getOrElse { -1 }
                if (port <= 0) {
                    activeProxyUrl = null
                    onApplied?.invoke("Gagal menyalakan proxy lokal Anti-Blokir")
                    return
                }
                val proxyUrl = "http://127.0.0.1:$port"
                activeProxyUrl = proxyUrl
                setWebViewProxy(proxyUrl) {
                    onApplied?.invoke("Anti-Blokir aktif (DoH 1.1.1.1 + SNI Split)")
                }
            }

            NetworkBypassMode.CUSTOM_PROXY -> {
                LocalBypassProxy.stop()
                val normalized = normalizeProxyUrl(state.customProxyUrl)
                if (normalized == null) {
                    activeProxyUrl = null
                    clearWebViewProxy { onApplied?.invoke("Alamat proxy kustom tidak valid") }
                    return
                }
                activeProxyUrl = normalized
                setWebViewProxy(normalized) {
                    onApplied?.invoke("Proxy Kustom aktif ($normalized)")
                }
            }
        }
    }

    fun shutdown() {
        LocalBypassProxy.stop()
        activeProxyUrl = null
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
     * Sleek Obsidian modal dialog for switching between Normal, Anti-Blokir (DoH + SNI Split), and Custom Proxy.
     */
    fun showSettingsDialog(context: Context, onChanged: (FxState) -> Unit) {
        val current = FxRepository.getState()
        val pal = current.palette
        var selectedMode = current.networkMode

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()
        fun pillBg(fill: Int, stroke: Int, radius: Int = 10): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.parseColor("#16181D"), Color.parseColor("#353B47"), 14)
            setPadding(dp(14), dp(13), dp(14), dp(13))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvTitle = TextView(context).apply {
            text = "Jaringan, Anti-Blokir & Proxy"
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnX = TextView(context).apply {
            text = "X"
            setTextColor(Color.parseColor("#F87171"))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(tvTitle)
        header.addView(btnX)
        root.addView(header)

        val dm = context.resources.displayMetrics
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            dm.widthPixels > dm.heightPixels

        val scroll = ScrollView(context).apply {
            val maxH = (dm.heightPixels * if (isLandscape) 0.56f else 0.62f).toInt().coerceAtLeast(dp(160))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (isLandscape) maxH else ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val tvDesc = TextView(context).apply {
            text = if (BuildConfig.ENABLE_DOWNLOADER) {
                "Hanya berlaku di dalam UraiNada Pro (Browser + Mesin Unduh yt-dlp). Tidak mengganggu aplikasi lain."
            } else {
                "Hanya berlaku di dalam Browser UraiNada Lite. 0 KB beban saat dimatikan, tidak mengganggu aplikasi lain."
            }
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 10f
            setPadding(0, dp(2), 0, dp(10))
        }
        body.addView(tvDesc)

        val optionCards = LinkedHashMap<NetworkBypassMode, LinearLayout>()
        val optionTitles = LinkedHashMap<NetworkBypassMode, TextView>()

        val etCustomProxy = EditText(context).apply {
            setText(current.customProxyUrl)
            hint = "Contoh: http://1.2.3.4:8080 atau socks5://host:1080"
            setTextColor(Color.parseColor("#F4F5F7"))
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 11.5f
            setSingleLine(true)
            background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#353B47"), 9)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }

        fun renderSelection() {
            val border = Color.parseColor("#252932")
            val bgDark = Color.parseColor("#0E0F12")
            val textMain = Color.parseColor("#F4F5F7")
            for ((mode, card) in optionCards) {
                val active = mode == selectedMode
                card.background = if (active) {
                    pillBg(pal.accentSoftColor, pal.accentColor, 10)
                } else {
                    pillBg(bgDark, border, 10)
                }
                optionTitles[mode]?.setTextColor(if (active) pal.accentTextColor else textMain)
            }
            etCustomProxy.visibility = if (selectedMode == NetworkBypassMode.CUSTOM_PROXY) View.VISIBLE else View.GONE
        }

        val entries = listOf(
            Triple(
                NetworkBypassMode.OFF,
                "Mati (Koneksi Normal HP)",
                "Menggunakan koneksi standar HP atau VPN eksternal yang sedang aktif."
            ),
            Triple(
                NetworkBypassMode.ANTI_BLOCK,
                "Anti-Blokir Bawaan (DoH 1.1.1.1 + SNI Split)",
                "Tembus blokir DNS & DPI/SNI ISP Indonesia secara lokal, 100% full speed tanpa server luar."
            ),
            Triple(
                NetworkBypassMode.CUSTOM_PROXY,
                "Proxy Kustom (HTTP / SOCKS5 Luar Negeri)",
                "Pakai server proxy pribadi / VPS luar negeri untuk ganti IP negara & tembus blokir IP."
            )
        )

        for ((mode, title, sub) in entries) {
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(7)
                }
                setOnClickListener {
                    selectedMode = mode
                    renderSelection()
                }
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
                setPadding(0, dp(2), 0, 0)
            }
            card.addView(t)
            card.addView(s)
            optionCards[mode] = card
            optionTitles[mode] = t
            body.addView(card)
        }

        body.addView(etCustomProxy)
        scroll.addView(body)
        root.addView(scroll)

        val btnSave = TextView(context).apply {
            text = "Terapkan Pengaturan Jaringan"
            gravity = Gravity.CENTER
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = pillBg(pal.accentColor, pal.accentColor, 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
            setOnClickListener {
                val proxyInput = etCustomProxy.text?.toString()?.trim().orEmpty()
                if (selectedMode == NetworkBypassMode.CUSTOM_PROXY && normalizeProxyUrl(proxyInput) == null) {
                    Toast.makeText(
                        context,
                        "Format proxy tidak valid. Gunakan host:port atau socks5://host:port",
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
            val dm = context.resources.displayMetrics
            val w = (dm.widthPixels * 0.92f).toInt().coerceAtMost(dp(480))
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
