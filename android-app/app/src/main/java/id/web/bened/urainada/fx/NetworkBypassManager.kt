package id.web.bened.urainada.fx

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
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
import android.widget.FrameLayout
import android.widget.ImageView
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
                        setWebViewProxy(proxyUrl) { applied ->
                            val msg = if (applied) {
                                "Anti-Blokir bawaan aktif (DoH + Bypass DPI)"
                            } else {
                                "Anti-Blokir aktif untuk unduhan (WebView HP tidak mendukung override proxy)"
                            }
                            onApplied?.invoke(msg)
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
                        setWebViewProxy(normalized) { applied ->
                            val msg = if (applied) {
                                "Proxy sendiri aktif ($normalized)"
                            } else {
                                "WebView HP menolak aturan proxy ini ($normalized) — gunakan format host:port tanpa kredensial"
                            }
                            onApplied?.invoke(msg)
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

    private fun setWebViewProxy(proxyRule: String, onDone: (Boolean) -> Unit) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            onDone(false)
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
                { onDone(true) }
            )
        }.onFailure { onDone(false) }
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
     * Compact, sleek flat-row Material 3 dark modal matching SettingsSheetDialog 1:1:
     * Normal / Bawaan Aplikasi (Anti-Blokir) / Proxy Sendiri.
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
        fun roundedBg(fill: Int, stroke: Int = Color.TRANSPARENT, radiusDp: Int = 12): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(radiusDp).toFloat()
                setColor(fill)
                if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
            }

        val bgSurface = Color.parseColor("#16181F")
        val dividerColor = Color.parseColor("#222630")
        val textMain = Color.parseColor("#F4F5F7")
        val textSub = Color.parseColor("#9CA3AF")
        val borderStroke = Color.parseColor("#2A303C")

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(bgSurface, borderStroke, 16)
            setPadding(0, dp(14), 0, dp(12))
        }

        // Clean header (no bulky red X box)
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(10), dp(10))
        }
        header.addView(TextView(context).apply {
            text = "Anti-Blokir & Proxy"
            setTextColor(textMain)
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_clear)
            imageTintList = ColorStateList.valueOf(textSub)
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(header)

        root.addView(View(context).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        })

        val scroll = ScrollView(context).apply {
            val maxH = (dm.heightPixels * 0.54f).toInt().coerceAtLeast(dp(160))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (isLandscape) maxH else ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val radioOuters = LinkedHashMap<NetworkBypassMode, FrameLayout>()
        val radioInners = LinkedHashMap<NetworkBypassMode, View>()
        val optionTitles = LinkedHashMap<NetworkBypassMode, TextView>()

        val proxyInputWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(10))
        }
        val etCustomProxy = EditText(context).apply {
            setText(current.customProxyUrl)
            hint = "http://ip:port atau socks5://ip:port"
            setTextColor(textMain)
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 12f
            setSingleLine(true)
            background = roundedBg(Color.parseColor("#0E0F12"), borderStroke, 10)
            setPadding(dp(11), dp(9), dp(11), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        proxyInputWrap.addView(etCustomProxy)

        fun renderSelection() {
            val ringOff = Color.parseColor("#4B5563")
            for (mode in NetworkBypassMode.entries) {
                val active = mode == selectedMode
                optionTitles[mode]?.setTextColor(if (active) pal.accentTextColor else textMain)
                radioOuters[mode]?.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), if (active) pal.accentColor else ringOff)
                }
                radioInners[mode]?.apply {
                    visibility = if (active) View.VISIBLE else View.GONE
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(pal.accentColor)
                    }
                }
            }
            proxyInputWrap.visibility = if (selectedMode == NetworkBypassMode.CUSTOM_PROXY) View.VISIBLE else View.GONE
        }

        val entries = listOf(
            Triple(NetworkBypassMode.OFF, "Normal", "Koneksi standar HP atau VPN sistem"),
            Triple(NetworkBypassMode.ANTI_BLOCK, "Bawaan Aplikasi", "Anti-Blokir DoH + bypass DPI lokal"),
            Triple(NetworkBypassMode.CUSTOM_PROXY, "Proxy Sendiri", "Alamat HTTP atau SOCKS5 pribadi")
        )

        entries.forEachIndexed { idx, (mode, title, sub) ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setOnClickListener {
                    selectedMode = mode
                    renderSelection()
                }
            }

            val outer = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginEnd = dp(13)
                }
            }
            val inner = View(context).apply {
                layoutParams = FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER)
            }
            outer.addView(inner)
            radioOuters[mode] = outer
            radioInners[mode] = inner

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val t = TextView(context).apply {
                text = title
                textSize = 13.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val s = TextView(context).apply {
                text = sub
                setTextColor(textSub)
                textSize = 11f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            textCol.addView(t)
            textCol.addView(s)
            row.addView(outer)
            row.addView(textCol)
            optionTitles[mode] = t
            body.addView(row)

            if (idx < entries.lastIndex) {
                body.addView(View(context).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                        marginStart = dp(47)
                    }
                })
            }
        }

        body.addView(proxyInputWrap)
        scroll.addView(body)
        root.addView(scroll)

        root.addView(View(context).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        })

        // Compact native right-aligned footer (Batal | Terapkan)
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), 0)
        }
        footer.addView(TextView(context).apply {
            text = "Batal"
            setTextColor(textSub)
            textSize = 12.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { dialog.dismiss() }
        })
        footer.addView(TextView(context).apply {
            text = "Terapkan"
            setTextColor(Color.WHITE)
            textSize = 12.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = roundedBg(pal.accentColor, pal.accentColor, 10)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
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
                val changed = selectedMode != current.networkMode ||
                    (selectedMode == NetworkBypassMode.CUSTOM_PROXY && proxyInput != current.customProxyUrl)
                FxRepository.update(context) {
                    it.copy(networkMode = selectedMode, customProxyUrl = proxyInput)
                }
                val updated = FxRepository.getState()
                dialog.dismiss()
                if (changed) {
                    onChanged(updated)
                }
            }
        })
        root.addView(footer)

        renderSelection()
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val maxW = if (isLandscape) dp(350) else dp(312)
            val w = (dm.widthPixels * 0.84f).toInt().coerceAtMost(maxW)
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
