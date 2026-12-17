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
import androidx.core.app.NotificationManagerCompat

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
        onToggleDesktopLandscape: (Boolean) -> Unit,
        onToggleBackgroundPlay: (Boolean) -> Unit,
        onToggleQuickSearchNotif: (Boolean) -> Unit,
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
        fun pillBg(fill: Int, stroke: Int, radiusDp: Int = 10, strokeDp: Int = 1): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(strokeDp), stroke)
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
        lateinit var badgeDesktopLandscape: TextView
        lateinit var badgeBgPlay: TextView
        lateinit var badgeQuickSearch: TextView
        lateinit var tvQuickSearchDesc: TextView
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
                    tv.background = pillBg(theme.accentColor, Color.WHITE, 9, strokeDp = 2)
                    tv.setTextColor(Color.WHITE)
                    tv.alpha = 1.0f
                } else {
                    val dimmedBorder = Color.argb(
                        120,
                        Color.red(theme.accentColor),
                        Color.green(theme.accentColor),
                        Color.blue(theme.accentColor)
                    )
                    tv.background = pillBg(theme.accentSoftColor, dimmedBorder, 9, strokeDp = 1)
                    tv.setTextColor(theme.accentTextColor)
                    tv.alpha = 0.58f
                }
            }

            styleBadge(badgeDesktopLandscape, st.landscapeMode, "AKTIF", "MATI", pal.accentColor)
            styleBadge(badgeBgPlay, st.backgroundPlay, "AKTIF", "MATI", pal.accentColor)

            val notifAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (!notifAllowed) {
                styleBadge(badgeQuickSearch, false, "AKTIF", "IZIN MATI", pal.accentColor)
                tvQuickSearchDesc.text = "Izin notifikasi HP mati · Ketuk untuk membuka Pengaturan Notifikasi"
            } else {
                styleBadge(badgeQuickSearch, st.quickSearchNotif, "AKTIF", "MATI", pal.accentColor)
                tvQuickSearchDesc.text = "Bilah cari cepat di panel notifikasi (tersembunyi di Layar Kunci)"
            }

            val netOn = st.networkMode != NetworkBypassMode.OFF
            val netLabel = when (st.networkMode) {
                NetworkBypassMode.OFF -> "NORMAL"
                NetworkBypassMode.ANTI_BLOCK -> "BAWAAN"
                NetworkBypassMode.CUSTOM_PROXY -> "PROXY"
            }
            styleBadge(badgeNetwork, netOn, netLabel, "NORMAL", emerald)
            tvNetDesc.text = when (st.networkMode) {
                NetworkBypassMode.OFF -> "Pilih Normal, Bawaan Aplikasi (Anti-Blokir), atau Proxy Sendiri"
                NetworkBypassMode.ANTI_BLOCK -> "Bawaan Aplikasi aktif (DoH + bypass DPI lokal)"
                NetworkBypassMode.CUSTOM_PROXY -> "Proxy Sendiri: ${st.customProxyUrl.take(42)}"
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

        badgeDesktopLandscape = addToggleRow(
            "Mode Desktop (Landscape)",
            "Putar layar horizontal & sesuaikan Browser + Studio ke tampilan layar lebar PC. Ketuk 'Mode HP ×' di bar atas untuk keluar."
        ) {
            val next = !FxRepository.getState().landscapeMode
            dialog.dismiss()
            onToggleDesktopLandscape(next)
        }.first

        // Section 2: Playback & Notification
        addSectionTitle("Pemutaran & Notifikasi")

        badgeBgPlay = addToggleRow(
            "Putar di Latar Belakang (Layar Mati)",
            "Musik di tab Browser tetap menyala meski layar HP dikunci atau pindah aplikasi"
        ) {
            val next = !FxRepository.getState().backgroundPlay
            onToggleBackgroundPlay(next)
            refreshUi()
        }.first

        val qsPair = addToggleRow(
            "Bar Pencarian Cepat di Notifikasi",
            "Bilah cari cepat di panel notifikasi (tersembunyi di Layar Kunci)"
        ) {
            val notifAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (!notifAllowed) {
                dialog.dismiss()
                onToggleQuickSearchNotif(true)
            } else {
                val next = !FxRepository.getState().quickSearchNotif
                onToggleQuickSearchNotif(next)
                refreshUi()
            }
        }
        badgeQuickSearch = qsPair.first
        tvQuickSearchDesc = qsPair.second

        // Section 3: Network & Anti-Blokir
        addSectionTitle("Jaringan & Anti-Blokir")
        val netPair = addToggleRow(
            "Anti-Blokir & Proxy",
            "Pilih Normal, Bawaan Aplikasi (Anti-Blokir), atau Proxy Sendiri"
        ) {
            dialog.dismiss()
            onOpenNetworkSettings()
        }
        badgeNetwork = netPair.first
        tvNetDesc = netPair.second

        // Section 4: Pro Downloader Update & Temporary Web Cache
        addSectionTitle(if (isPro) "Mesin Unduh & Cache Web" else "Data Sementara Browser")

        if (isPro) {
            val engCard = LinearLayout(context).apply {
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
            }
            val engInfo = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            engInfo.addView(TextView(context).apply {
                text = "Perbarui Mesin Unduh"
                setTextColor(Color.parseColor("#F4F5F7"))
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
            })
            engInfo.addView(TextView(context).apply {
                text = "$engineVersionText · Pakai jika unduhan YouTube error"
                setTextColor(Color.parseColor("#9CA3AF"))
                textSize = 9.5f
                setPadding(0, dp(2), 0, 0)
            })
            val btnUpdate = TextView(context).apply {
                text = "Perbarui"
                gravity = Gravity.CENTER
                setTextColor(FxRepository.getState().palette.accentTextColor)
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = pillBg(
                    FxRepository.getState().palette.accentSoftColor,
                    FxRepository.getState().palette.accentColor,
                    8
                )
                setPadding(dp(11), dp(6), dp(11), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onUpdateEngine(true)
                }
            }
            btnNightlyRef = btnUpdate
            engCard.addView(engInfo)
            engCard.addView(btnUpdate)
            body.addView(engCard)
        }

        val cacheCard = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#252932"), 10)
            setPadding(dp(11), dp(9), dp(11), dp(9))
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
        val cacheInfo = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        cacheInfo.addView(TextView(context).apply {
            text = "Hapus Cache Halaman Web"
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        cacheInfo.addView(TextView(context).apply {
            text = "Hanya hapus cache sementara browser. File MP3/MP4 di Download/UraiNada tetap aman."
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 9.5f
            setPadding(0, dp(2), 0, 0)
        })
        val btnClearCache = TextView(context).apply {
            text = "Bersihkan"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F87171"))
            textSize = 10f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8)
            }
        }
        cacheCard.addView(cacheInfo)
        cacheCard.addView(btnClearCache)
        body.addView(cacheCard)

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
