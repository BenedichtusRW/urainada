package id.web.bened.urainada.fx

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Full-screen Native Android Settings page (Material 3 dark grouped lists,
 * real SwitchCompat toggles, leading monochrome icons, right chevrons,
 * circular theme swatches, and Download Location selector).
 */
object SettingsSheetDialog {

    fun show(
        context: Context,
        isPro: Boolean,
        engineVersionText: String,
        onToggleDesktopLandscape: (Boolean) -> Unit,
        onToggleBackgroundPlay: (Boolean) -> Unit,
        onToggleQuickSearchNotif: (Boolean) -> Unit,
        onToggleAdBlock: (Boolean) -> Unit,
        onOpenNetworkSettings: () -> Unit,
        onDownloadLocationChanged: (String) -> Unit,
        onUpdateEngine: (nightly: Boolean) -> Unit,
        onClearCache: () -> Unit
    ) {
        val dialog = Dialog(context, R.style.Theme_UraiNadaFX)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val dm = context.resources.displayMetrics
        fun dp(v: Int): Int = (v * dm.density).toInt()

        val bgMain = Color.parseColor("#0E0F12")
        val bgGroup = Color.parseColor("#16181F")
        val dividerColor = Color.parseColor("#222630")
        val textMain = Color.parseColor("#F4F5F7")
        val textSub = Color.parseColor("#9CA3AF")
        val textFaint = Color.parseColor("#6B7280")
        val iconTintMuted = Color.parseColor("#9CA3AF")

        fun groupBg(): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(bgGroup)
        }

        fun applySwitchTint(sw: SwitchCompat, accent: Int) {
            val states = arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf(-android.R.attr.state_checked)
            )
            sw.thumbTintList = ColorStateList(
                states,
                intArrayOf(Color.WHITE, Color.parseColor("#CBD5E1"))
            )
            sw.trackTintList = ColorStateList(
                states,
                intArrayOf(accent, Color.parseColor("#2F3542"))
            )
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgMain)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Standard Android Settings Top App Bar (<- Setelan)
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#12141A"))
            setPadding(dp(8), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val btnBack = ImageView(context).apply {
            setImageResource(R.drawable.ic_back)
            imageTintList = ColorStateList.valueOf(textMain)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setOnClickListener { dialog.dismiss() }
        }
        val tvHeader = TextView(context).apply {
            text = "Setelan"
            setTextColor(textMain)
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
        }
        topBar.addView(btnBack)
        topBar.addView(tvHeader)
        root.addView(topBar)

        root.addView(View(context).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
        })

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(28))
        }

        val categoryHeaders = ArrayList<TextView>()
        val swatchContainers = LinkedHashMap<PaletteTheme, Pair<View, TextView>>()
        lateinit var swDesktop: SwitchCompat
        lateinit var swBgPlay: SwitchCompat
        lateinit var swQuickSearch: SwitchCompat
        lateinit var tvQuickSearchSub: TextView
        lateinit var swAdBlock: SwitchCompat
        lateinit var tvNetValue: TextView
        var tvDownloadLocValue: TextView? = null
        var syncing = false

        fun addCategoryHeader(title: String, topDp: Int = 14) {
            val tv = TextView(context).apply {
                text = title
                setTextColor(FxRepository.getState().palette.accentTextColor)
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(6), dp(topDp), dp(6), dp(6))
            }
            categoryHeaders.add(tv)
            body.addView(tv)
        }

        fun createGroupContainer(): LinearLayout {
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = groupBg()
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        }

        fun addDivider(group: LinearLayout) {
            group.addView(View(context).apply {
                setBackgroundColor(dividerColor)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                    marginStart = dp(52)
                }
            })
        }

        fun addLeadingIcon(row: LinearLayout, iconRes: Int, tint: Int = iconTintMuted) {
            row.addView(ImageView(context).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(tint)
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginEnd = dp(16)
                }
            })
        }

        fun addSwitchRow(
            group: LinearLayout,
            iconRes: Int,
            title: String,
            subtitle: String,
            onToggle: (Boolean) -> Unit
        ): Pair<SwitchCompat, TextView> {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(13), dp(14), dp(13))
            }
            addLeadingIcon(row, iconRes)

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(12)
                }
            }
            textCol.addView(TextView(context).apply {
                text = title
                setTextColor(textMain)
                textSize = 14f
            })
            val tvSub = TextView(context).apply {
                text = subtitle
                setTextColor(textSub)
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            textCol.addView(tvSub)
            row.addView(textCol)

            val sw = SwitchCompat(context).apply {
                showText = false
                setOnCheckedChangeListener { _, isChecked ->
                    if (!syncing) onToggle(isChecked)
                }
            }
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            group.addView(row)
            return Pair(sw, tvSub)
        }

        fun addChevronRow(
            group: LinearLayout,
            iconRes: Int,
            title: String,
            subtitle: String,
            rightValue: String? = null,
            iconTint: Int = iconTintMuted,
            titleColor: Int = textMain,
            onClick: () -> Unit
        ): Pair<TextView, TextView> {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(13), dp(12), dp(13))
                setOnClickListener { onClick() }
            }
            addLeadingIcon(row, iconRes, iconTint)

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            }
            textCol.addView(TextView(context).apply {
                text = title
                setTextColor(titleColor)
                textSize = 14f
            })
            val tvSub = TextView(context).apply {
                text = subtitle
                setTextColor(textSub)
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }
            textCol.addView(tvSub)
            row.addView(textCol)

            val tvVal = TextView(context).apply {
                text = rightValue.orEmpty()
                setTextColor(textSub)
                textSize = 12f
                visibility = if (rightValue.isNullOrBlank()) View.GONE else View.VISIBLE
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(4) }
            }
            row.addView(tvVal)

            row.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_chevron_right)
                imageTintList = ColorStateList.valueOf(textFaint)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })

            group.addView(row)
            return Pair(tvVal, tvSub)
        }

        fun refreshUi() {
            val st = FxRepository.getState()
            val accent = st.palette.accentColor
            syncing = true

            categoryHeaders.forEach { it.setTextColor(st.palette.accentTextColor) }

            swatchContainers.forEach { (theme, pair) ->
                val (dot, lbl) = pair
                val active = st.palette == theme
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(theme.accentColor)
                    if (active) {
                        setStroke(dp(2), Color.WHITE)
                    } else {
                        setStroke(dp(1), Color.parseColor("#353B47"))
                    }
                }
                dot.alpha = if (active) 1.0f else 0.52f
                lbl.setTextColor(if (active) textMain else textFaint)
            }

            applySwitchTint(swDesktop, accent)
            swDesktop.isChecked = st.landscapeMode

            applySwitchTint(swBgPlay, accent)
            swBgPlay.isChecked = st.backgroundPlay

            val notifAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
            applySwitchTint(swQuickSearch, accent)
            swQuickSearch.isChecked = notifAllowed && st.quickSearchNotif
            tvQuickSearchSub.text = if (!notifAllowed) {
                "Izin notifikasi HP mati · Ketuk untuk mengaktifkan"
            } else {
                "Bilah cari cepat di panel notifikasi (tersembunyi di Layar Kunci)"
            }

            applySwitchTint(swAdBlock, accent)
            swAdBlock.isChecked = st.adBlockEnabled

            tvNetValue.text = when (st.networkMode) {
                NetworkBypassMode.OFF -> "Normal"
                NetworkBypassMode.ANTI_BLOCK -> "Anti-Blokir"
                NetworkBypassMode.CUSTOM_PROXY -> "Proxy"
            }
            tvNetValue.visibility = View.VISIBLE

            tvDownloadLocValue?.text = DownloadHistoryStore.displayLocationLabel(st.downloadLocation)
            syncing = false
        }

        fun openDownloadLocationPicker() {
            val curLoc = DownloadHistoryStore.sanitizeLocation(FxRepository.getState().downloadLocation)
            val labels = arrayOf(
                "Download/UraiNada (Default)",
                "Download (Folder Utama)",
                "Otomatis (Audio ke Music, Video ke Movies)",
                "Folder Kustom di dalam Download/..."
            )
            val checkedIdx = when (curLoc) {
                DownloadHistoryStore.DEFAULT_LOCATION -> 0
                DownloadHistoryStore.LOCATION_DOWNLOAD_ROOT -> 1
                DownloadHistoryStore.LOCATION_AUTO -> 2
                else -> 3
            }

            AlertDialog.Builder(context)
                .setTitle("Lokasi Penyimpanan Unduhan")
                .setSingleChoiceItems(labels, checkedIdx) { dlg, which ->
                    when (which) {
                        0 -> {
                            FxRepository.update(context) { it.copy(downloadLocation = DownloadHistoryStore.DEFAULT_LOCATION) }
                            onDownloadLocationChanged(DownloadHistoryStore.DEFAULT_LOCATION)
                            refreshUi()
                            dlg.dismiss()
                        }
                        1 -> {
                            FxRepository.update(context) { it.copy(downloadLocation = DownloadHistoryStore.LOCATION_DOWNLOAD_ROOT) }
                            onDownloadLocationChanged(DownloadHistoryStore.LOCATION_DOWNLOAD_ROOT)
                            refreshUi()
                            dlg.dismiss()
                        }
                        2 -> {
                            FxRepository.update(context) { it.copy(downloadLocation = DownloadHistoryStore.LOCATION_AUTO) }
                            onDownloadLocationChanged(DownloadHistoryStore.LOCATION_AUTO)
                            refreshUi()
                            dlg.dismiss()
                        }
                        3 -> {
                            dlg.dismiss()
                            val currentSub = curLoc.removePrefix("Download/").takeIf {
                                curLoc.startsWith("Download/")
                            } ?: "UraiNada"
                            val input = EditText(context).apply {
                                inputType = InputType.TYPE_CLASS_TEXT
                                setText(currentSub)
                                hint = "Contoh: MusikSaya"
                                setSelection(text.length)
                                setPadding(dp(18), dp(14), dp(18), dp(14))
                            }
                            AlertDialog.Builder(context)
                                .setTitle("Nama Subfolder di Download/")
                                .setMessage("File akan disimpan ke Penyimpanan Internal/Download/<nama folder>.")
                                .setView(input)
                                .setPositiveButton("Simpan") { _, _ ->
                                    val clean = DownloadHistoryStore.sanitizeLocation("Download/${input.text}")
                                    FxRepository.update(context) { it.copy(downloadLocation = clean) }
                                    onDownloadLocationChanged(clean)
                                    refreshUi()
                                    Toast.makeText(context, "Lokasi disimpan: $clean", Toast.LENGTH_SHORT).show()
                                }
                                .setNegativeButton("Batal", null)
                                .show()
                        }
                    }
                }
                .setNeutralButton("Buka Folder") { _, _ ->
                    DownloadHistoryStore.openDownloadFolder(context)
                }
                .setNegativeButton("Tutup", null)
                .show()
        }

        // ===================== SECTION 1: TAMPILAN =====================
        addCategoryHeader("Tampilan", topDp = 4)
        val groupDisplay = createGroupContainer()

        // Row 1: Warna Aksen (Sleek circular theme dots — native settings style)
        val themeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(13))
        }
        addLeadingIcon(themeRow, R.drawable.ic_nav_fx)
        themeRow.addView(TextView(context).apply {
            text = "Warna Tema"
            setTextColor(textMain)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val swatchRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            Pair(PaletteTheme.GOLD, "Emas"),
            Pair(PaletteTheme.INDIGO, "Indigo"),
            Pair(PaletteTheme.TEAL, "Teal")
        ).forEachIndexed { idx, (theme, name) ->
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0) marginStart = dp(4) }
                setOnClickListener {
                    FxRepository.update(context) { it.copy(palette = theme) }
                    refreshUi()
                }
            }
            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            }
            val lbl = TextView(context).apply {
                text = name
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(5) }
            }
            item.addView(dot)
            item.addView(lbl)
            swatchRow.addView(item)
            swatchContainers[theme] = Pair(dot, lbl)
        }
        themeRow.addView(swatchRow)
        groupDisplay.addView(themeRow)
        addDivider(groupDisplay)

        // Row 2: Mode Desktop (Landscape)
        swDesktop = addSwitchRow(
            groupDisplay,
            R.drawable.ic_fullscreen,
            "Mode Desktop (Landscape)",
            "Putar layar mendatar & tampilkan halaman versi PC"
        ) { next ->
            dialog.dismiss()
            onToggleDesktopLandscape(next)
        }.first
        body.addView(groupDisplay)

        // ===================== SECTION 2: PEMUTARAN & NOTIFIKASI =====================
        addCategoryHeader("Pemutaran & Notifikasi")
        val groupPlayback = createGroupContainer()

        swBgPlay = addSwitchRow(
            groupPlayback,
            R.drawable.ic_music_note,
            "Putar di Latar Belakang",
            "Musik tetap berjalan saat layar HP mati atau pindah aplikasi"
        ) { next ->
            onToggleBackgroundPlay(next)
            refreshUi()
        }.first
        addDivider(groupPlayback)

        val qsPair = addSwitchRow(
            groupPlayback,
            R.drawable.ic_bell,
            "Bar Pencarian Cepat",
            "Bilah cari cepat di panel notifikasi (tersembunyi di Layar Kunci)"
        ) { next ->
            val notifAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (!notifAllowed && next) {
                dialog.dismiss()
                onToggleQuickSearchNotif(true)
            } else {
                onToggleQuickSearchNotif(next)
                refreshUi()
            }
        }
        swQuickSearch = qsPair.first
        tvQuickSearchSub = qsPair.second
        body.addView(groupPlayback)

        // ===================== SECTION 3: PRIVASI & JARINGAN =====================
        addCategoryHeader("Privasi & Jaringan")
        val groupNetwork = createGroupContainer()

        swAdBlock = addSwitchRow(
            groupNetwork,
            R.drawable.ic_shield,
            "Blokir Iklan (AdBlock)",
            "Lewati iklan YouTube, YT Music & banner web tanpa login"
        ) { next ->
            onToggleAdBlock(next)
            refreshUi()
        }.first
        addDivider(groupNetwork)

        tvNetValue = addChevronRow(
            groupNetwork,
            R.drawable.ic_nav_browser,
            "Anti-Blokir & Proxy",
            "Normal, Bawaan Aplikasi (DoH + SNI), atau Proxy Sendiri",
            rightValue = "Normal"
        ) {
            dialog.dismiss()
            onOpenNetworkSettings()
        }.first
        body.addView(groupNetwork)

        // ===================== SECTION 4: PENYIMPANAN & UNDUHAN =====================
        addCategoryHeader(if (isPro) "Unduhan & Penyimpanan" else "Penyimpanan")
        val groupStorage = createGroupContainer()

        if (isPro) {
            val locPair = addChevronRow(
                groupStorage,
                R.drawable.ic_folder,
                "Lokasi Penyimpanan Unduhan",
                DownloadHistoryStore.displayLocationLabel(FxRepository.getState().downloadLocation)
            ) {
                openDownloadLocationPicker()
            }
            tvDownloadLocValue = locPair.second
            addDivider(groupStorage)

            addChevronRow(
                groupStorage,
                R.drawable.ic_reload,
                "Perbarui Mesin Unduh",
                engineVersionText
            ) {
                AlertDialog.Builder(context)
                    .setTitle("Perbarui Mesin Unduh (yt-dlp)")
                    .setMessage("Pilih kanal pembaruan jika unduhan YouTube mengalami kendala:")
                    .setPositiveButton("Nightly (Disarankan)") { _, _ ->
                        dialog.dismiss()
                        onUpdateEngine(true)
                    }
                    .setNeutralButton("Stable") { _, _ ->
                        dialog.dismiss()
                        onUpdateEngine(false)
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
            addDivider(groupStorage)
        }

        addChevronRow(
            groupStorage,
            R.drawable.ic_trash,
            "Hapus Cache Halaman Web",
            if (isPro) "File unduhan di folder penyimpanan tetap aman" else "Kosongkan cache sementara browser",
            iconTint = Color.parseColor("#F87171"),
            titleColor = Color.parseColor("#F87171")
        ) {
            onClearCache()
        }
        body.addView(groupStorage)

        // Subtle Footer Version & Author Info (no SociaBuzz)
        val edition = if (isPro) "UraiNada Pro" else "UraiNada Lite"
        body.addView(TextView(context).apply {
            text = "$edition · v${BuildConfig.VERSION_NAME}"
            setTextColor(textSub)
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(24) }
        })
        body.addView(TextView(context).apply {
            text = "Built by ben_dev"
            setTextColor(textFaint)
            textSize = 11f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        })

        scroll.addView(body)
        root.addView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(bgMain))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        refreshUi()
        dialog.show()
    }
}
