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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Dedicated Settings modal triggered from the top-right Gear icon in both UraiNada Lite & Pro.
 * Centralizes Theme, Orientation, Desktop Mode, Panel Mengambang, Background Play,
 * Anti-Blokir / Custom Proxy, yt-dlp Updater (Pro), and Cache Management so main screens stay clean.
 */
object SettingsSheetDialog {

    fun show(
        context: Context,
        isPro: Boolean,
        engineVersionText: String,
        onToggleLandscape: (Boolean) -> Unit,
        onToggleDesktop: (Boolean) -> Unit,
        onToggleBackgroundPlay: (Boolean) -> Unit,
        onOpenNetworkSettings: () -> Unit,
        onUpdateEngine: (nightly: Boolean) -> Unit,
        onClearCache: () -> Unit
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val dm = context.resources.displayMetrics
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            dm.widthPixels > dm.heightPixels

        fun dp(v: Int): Int = (v * dm.density).toInt()
        fun pillBg(fill: Int, stroke: Int, radiusDp: Int = 10): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.parseColor("#16181D"), Color.parseColor("#353B47"), 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvTitle = TextView(context).apply {
            text = "Setelan · ${context.getString(R.string.app_name)}"
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 13.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val tvSub = TextView(context).apply {
            text = "v${BuildConfig.VERSION_NAME} · 100% Lokal di HP · Rp 0 Server"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 9.5f
        }
        titleCol.addView(tvTitle)
        titleCol.addView(tvSub)

        val btnClose = TextView(context).apply {
            text = "X"
            setTextColor(Color.parseColor("#F87171"))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(titleCol)
        header.addView(btnClose)
        root.addView(header)

        // Scrollable Body
        val scroll = ScrollView(context).apply {
            val maxH = (dm.heightPixels * if (isLandscape) 0.68f else 0.72f).toInt().coerceAtLeast(dp(220))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH).apply {
                topMargin = dp(10)
            }
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val paletteBtns = LinkedHashMap<PaletteTheme, TextView>()
        lateinit var badgeLandscape: TextView
        lateinit var badgeDesktop: TextView
        lateinit var badgeBgPlay: TextView
        lateinit var badgeNetwork: TextView
        lateinit var tvNetDesc: TextView
        var btnNightlyRef: TextView? = null

        fun addSectionTitle(label: String, topMarginDp: Int = 8) {
            body.addView(TextView(context).apply {
                text = label.uppercase()
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 9.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                letterSpacing = 0.05f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(topMarginDp)
                    bottomMargin = dp(5)
                }
            })
        }

        fun addToggleRow(
            title: String,
            subtitle: String,
            onClick: () -> Unit
        ): Pair<TextView, TextView> {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#252932"), 10)
                setPadding(dp(11), dp(9), dp(11), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(6)
                }
                setOnClickListener { onClick() }
            }
            val left = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val t = TextView(context).apply {
                text = title
                setTextColor(Color.parseColor("#F4F5F7"))
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }
            val s = TextView(context).apply {
                text = subtitle
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 9.5f
                setPadding(0, dp(2), 0, 0)
            }
            left.addView(t)
            left.addView(s)

            val badge = TextView(context).apply {
                textSize = 9.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8)
                }
            }
            row.addView(left)
            row.addView(badge)
            body.addView(row)
            return Pair(badge, s)
        }

        fun styleBadge(tv: TextView, active: Boolean, labelOn: String, labelOff: String, activeColor: Int) {
            tv.text = if (active) labelOn else labelOff
            if (active) {
                tv.background = pillBg(activeColor, activeColor, 7)
                tv.setTextColor(Color.WHITE)
            } else {
                tv.background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#252932"), 7)
                tv.setTextColor(Color.parseColor("#9CA3AF"))
            }
        }

        fun refreshUi() {
            val st = FxRepository.getState()
            val pal = st.palette
            val emerald = Color.parseColor("#10B981")

            for ((theme, tv) in paletteBtns) {
                val active = theme == st.palette
                if (active) {
                    tv.background = pillBg(theme.accentColor, Color.WHITE, 9)
                    tv.setTextColor(Color.WHITE)
                } else {
                    tv.background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#252932"), 9)
                    tv.setTextColor(Color.parseColor("#9CA3AF"))
                }
            }

            styleBadge(badgeLandscape, st.landscapeMode, "AKTIF", "MATI", pal.accentColor)
            styleBadge(badgeDesktop, st.desktopMode, "AKTIF", "MATI", pal.accentColor)
            styleBadge(badgeBgPlay, st.backgroundPlay, "AKTIF", "MATI", pal.accentColor)

            val netOn = st.networkMode != NetworkBypassMode.OFF
            val netLabel = when (st.networkMode) {
                NetworkBypassMode.OFF -> "MATI"
                NetworkBypassMode.ANTI_BLOCK -> "ANTI-BLOKIR"
                NetworkBypassMode.CUSTOM_PROXY -> "PROXY"
            }
            styleBadge(badgeNetwork, netOn, netLabel, "MATI", emerald)
            tvNetDesc.text = when (st.networkMode) {
                NetworkBypassMode.OFF -> "DoH 1.1.1.1 + SNI Split lokal atau Proxy luar negeri khusus UraiNada"
                NetworkBypassMode.ANTI_BLOCK -> "Aktif: DoH 1.1.1.1 + TLS SNI Split (tembus blokir DNS & DPI ISP)"
                NetworkBypassMode.CUSTOM_PROXY -> "Aktif: ${st.customProxyUrl.take(42)}"
            }
            btnNightlyRef?.let { btn ->
                btn.setTextColor(pal.accentTextColor)
                btn.background = pillBg(pal.accentSoftColor, pal.accentColor, 8)
            }
        }

        // Section 1: Theme & Display
        addSectionTitle("Tema & Tampilan", topMarginDp = 0)
        val themeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(7)
            }
        }
        val themeEntries = listOf(
            Pair(PaletteTheme.GOLD, "Emas"),
            Pair(PaletteTheme.INDIGO, "Indigo"),
            Pair(PaletteTheme.TEAL, "Teal")
        )
        themeEntries.forEachIndexed { idx, (theme, name) ->
            val btn = TextView(context).apply {
                text = name
                gravity = Gravity.CENTER
                textSize = 11f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    FxRepository.update(context) { it.copy(palette = theme) }
                    refreshUi()
                }
            }
            paletteBtns[theme] = btn
            themeRow.addView(btn)
        }
        body.addView(themeRow)

        badgeLandscape = addToggleRow(
            "Kunci Layar Landscape",
            "Putar otomatis horizontal tanpa notifikasi sistem Android"
        ) {
            val next = !FxRepository.getState().landscapeMode
            dialog.dismiss()
            onToggleLandscape(next)
        }.first

        badgeDesktop = addToggleRow(
            "Mode Browser Desktop (1180px)",
            "Tampilkan situs penuh seperti komputer & YouTube www.youtube.com"
        ) {
            val next = !FxRepository.getState().desktopMode
            onToggleDesktop(next)
            refreshUi()
        }.first

        // Section 2: Playback
        addSectionTitle("Pemutaran")

        badgeBgPlay = addToggleRow(
            "Putar di Latar Belakang (Layar Mati)",
            "Musik di tab Browser tetap menyala meski layar HP dikunci atau pindah aplikasi"
        ) {
            val next = !FxRepository.getState().backgroundPlay
            onToggleBackgroundPlay(next)
            refreshUi()
        }.first

        // Section 3: Network & Anti-Blokir
        addSectionTitle("Jaringan & Anti-Blokir")
        val netPair = addToggleRow(
            "Anti-Blokir & Proxy Kustom",
            "DoH 1.1.1.1 + SNI Split lokal atau Proxy luar negeri khusus UraiNada"
        ) {
            dialog.dismiss()
            onOpenNetworkSettings()
        }
        badgeNetwork = netPair.first
        tvNetDesc = netPair.second

        // Section 4: Pro Downloader Engine & Storage
        addSectionTitle(if (isPro) "Mesin Unduh & Penyimpanan" else "Penyimpanan")

        if (isPro) {
            val engCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#252932"), 10)
                setPadding(dp(11), dp(9), dp(11), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(6)
                }
            }
            engCard.addView(TextView(context).apply {
                text = "Mesin Unduh Lokal (yt-dlp + FFmpeg)"
                setTextColor(Color.parseColor("#F4F5F7"))
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            engCard.addView(TextView(context).apply {
                text = "$engineVersionText · Folder: Download/UraiNada"
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 9.5f
                setPadding(0, dp(2), 0, dp(7))
            })

            val engBtnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val btnStable = TextView(context).apply {
                text = "Update Stable"
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#F4F5F7"))
                textSize = 10.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onUpdateEngine(false)
                }
            }
            val btnNightly = TextView(context).apply {
                text = "Update Nightly"
                gravity = Gravity.CENTER
                setTextColor(FxRepository.getState().palette.accentTextColor)
                textSize = 10.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = pillBg(
                    FxRepository.getState().palette.accentSoftColor,
                    FxRepository.getState().palette.accentColor,
                    8
                )
                setPadding(dp(10), dp(7), dp(10), dp(7))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    dialog.dismiss()
                    onUpdateEngine(true)
                }
            }
            btnNightlyRef = btnNightly
            engBtnRow.addView(btnStable)
            engBtnRow.addView(btnNightly)
            engCard.addView(engBtnRow)
            body.addView(engCard)
        }

        val btnClearCache = TextView(context).apply {
            text = "Bersihkan Cache Browser"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F87171"))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#353B47"), 10)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
            setOnClickListener {
                onClearCache()
                dialog.dismiss()
            }
        }
        body.addView(btnClearCache)

        scroll.addView(body)
        root.addView(scroll)

        refreshUi()

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val w = if (isLandscape) {
                (dm.widthPixels * 0.72f).toInt().coerceAtMost(dp(520))
            } else {
                (dm.widthPixels * 0.93f).toInt()
            }
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
