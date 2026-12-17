package id.web.bened.urainada.fx

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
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
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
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
        engineVersionProvider: () -> String,
        onToggleDesktopLandscape: (Boolean) -> Unit,
        onToggleBackgroundPlay: (Boolean) -> Unit,
        onToggleQuickSearchNotif: (Boolean) -> Unit,
        onToggleAdBlock: (Boolean) -> Unit,
        onOpenNetworkSettings: (onUpdated: () -> Unit) -> Unit,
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
        var tvEngineVersionSub: TextView? = null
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
            tvEngineVersionSub?.text = engineVersionProvider()
            syncing = false
        }

        fun roundedBg(fill: Int, stroke: Int = Color.TRANSPARENT, radiusDp: Int = 12): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(radiusDp).toFloat()
                setColor(fill)
                if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
            }

        fun openDownloadLocationPicker() {
            val curState = FxRepository.getState()
            val pal = curState.palette
            val curLoc = DownloadHistoryStore.sanitizeLocation(curState.downloadLocation)
            val isLand = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
                dm.widthPixels > dm.heightPixels
            var selectedIdx = when (curLoc) {
                DownloadHistoryStore.DEFAULT_LOCATION -> 0
                DownloadHistoryStore.LOCATION_DOWNLOAD_ROOT -> 1
                DownloadHistoryStore.LOCATION_AUTO -> 2
                else -> 3
            }

            val subDlg = Dialog(context)
            subDlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
            val borderStroke = Color.parseColor("#2A303C")

            val modal = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(bgGroup, borderStroke, 16)
                setPadding(0, dp(14), 0, dp(12))
            }

            val hdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(10), dp(10))
            }
            hdr.addView(TextView(context).apply {
                text = "Lokasi Penyimpanan"
                setTextColor(textMain)
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            hdr.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_clear)
                imageTintList = ColorStateList.valueOf(textSub)
                setPadding(dp(7), dp(7), dp(7), dp(7))
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                setOnClickListener { subDlg.dismiss() }
            })
            modal.addView(hdr)
            modal.addView(View(context).apply {
                setBackgroundColor(dividerColor)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            })

            val options = listOf(
                Pair("Download/UraiNada", "Folder khusus UraiNada (Default)"),
                Pair("Download (Utama)", "Langsung di folder Download HP"),
                Pair("Otomatis (Music & Movies)", "Audio ke Music, Video ke Movies"),
                Pair("Folder Kustom", "Subfolder pilihan di Download/...")
            )

            val radioOuters = ArrayList<FrameLayout>()
            val radioInners = ArrayList<View>()
            val optionTitles = ArrayList<TextView>()

            val customWrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(2), dp(16), dp(10))
            }
            val currentSub = curLoc.removePrefix("Download/").takeIf {
                curLoc.startsWith("Download/")
            } ?: "UraiNada"
            val etSubfolder = EditText(context).apply {
                inputType = InputType.TYPE_CLASS_TEXT
                setText(currentSub)
                hint = "Nama folder di Download/ (mis. MusikSaya)"
                setTextColor(textMain)
                setHintTextColor(textFaint)
                textSize = 12f
                setSingleLine(true)
                background = roundedBg(bgMain, borderStroke, 10)
                setPadding(dp(11), dp(9), dp(11), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            customWrap.addView(etSubfolder)

            fun renderChoices() {
                val ringOff = Color.parseColor("#4B5563")
                for (i in options.indices) {
                    val active = i == selectedIdx
                    optionTitles[i].setTextColor(if (active) pal.accentTextColor else textMain)
                    radioOuters[i].background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(2), if (active) pal.accentColor else ringOff)
                    }
                    radioInners[i].apply {
                        visibility = if (active) View.VISIBLE else View.GONE
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(pal.accentColor)
                        }
                    }
                }
                customWrap.visibility = if (selectedIdx == 3) View.VISIBLE else View.GONE
            }

            val listScroll = ScrollView(context).apply {
                val maxH = (dm.heightPixels * 0.54f).toInt().coerceAtLeast(dp(160))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    if (isLand) maxH else ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val listCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

            options.forEachIndexed { idx, (title, sub) ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(11), dp(16), dp(11))
                    setOnClickListener {
                        selectedIdx = idx
                        renderChoices()
                    }
                }
                val outer = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(13) }
                }
                val inner = View(context).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER)
                }
                outer.addView(inner)
                radioOuters.add(outer)
                radioInners.add(inner)

                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                val t = TextView(context).apply {
                    text = title
                    textSize = 13.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                col.addView(t)
                col.addView(TextView(context).apply {
                    text = sub
                    setTextColor(textSub)
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(2) }
                })
                optionTitles.add(t)
                row.addView(outer)
                row.addView(col)
                listCol.addView(row)

                if (idx < options.lastIndex) {
                    listCol.addView(View(context).apply {
                        setBackgroundColor(dividerColor)
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                            marginStart = dp(47)
                        }
                    })
                }
            }
            listCol.addView(customWrap)
            listScroll.addView(listCol)
            modal.addView(listScroll)

            modal.addView(View(context).apply {
                setBackgroundColor(dividerColor)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            })

            val ftr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), 0)
            }
            ftr.addView(TextView(context).apply {
                text = "Buka Folder"
                setTextColor(pal.accentTextColor)
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener {
                    val previewLoc = when (selectedIdx) {
                        0 -> DownloadHistoryStore.DEFAULT_LOCATION
                        1 -> DownloadHistoryStore.LOCATION_DOWNLOAD_ROOT
                        2 -> DownloadHistoryStore.LOCATION_AUTO
                        else -> DownloadHistoryStore.sanitizeLocation("Download/${etSubfolder.text}")
                    }
                    DownloadHistoryStore.openDownloadFolder(context, previewLoc)
                }
            })
            ftr.addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })
            ftr.addView(TextView(context).apply {
                text = "Batal"
                setTextColor(textSub)
                textSize = 12.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setOnClickListener { subDlg.dismiss() }
            })
            ftr.addView(TextView(context).apply {
                text = "Simpan"
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = roundedBg(pal.accentColor, pal.accentColor, 10)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(4) }
                setOnClickListener {
                    val chosenLoc = when (selectedIdx) {
                        0 -> DownloadHistoryStore.DEFAULT_LOCATION
                        1 -> DownloadHistoryStore.LOCATION_DOWNLOAD_ROOT
                        2 -> DownloadHistoryStore.LOCATION_AUTO
                        else -> DownloadHistoryStore.sanitizeLocation("Download/${etSubfolder.text}")
                    }
                    FxRepository.update(context) { it.copy(downloadLocation = chosenLoc) }
                    onDownloadLocationChanged(chosenLoc)
                    refreshUi()
                    Toast.makeText(
                        context,
                        "Lokasi unduhan: ${DownloadHistoryStore.displayLocationLabel(chosenLoc)}",
                        Toast.LENGTH_SHORT
                    ).show()
                    subDlg.dismiss()
                }
            })
            modal.addView(ftr)

            renderChoices()
            subDlg.setContentView(modal)
            subDlg.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val maxW = if (isLand) dp(350) else dp(312)
                val w = (dm.widthPixels * 0.84f).toInt().coerceAtMost(maxW)
                setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            subDlg.show()
        }

        fun openEngineUpdatePicker() {
            val pal = FxRepository.getState().palette
            val isLand = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
                dm.widthPixels > dm.heightPixels
            val borderStroke = Color.parseColor("#2A303C")
            val subDlg = Dialog(context)
            subDlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

            val modal = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(bgGroup, borderStroke, 16)
                setPadding(0, dp(14), 0, dp(10))
            }
            val hdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(10), dp(10))
            }
            hdr.addView(TextView(context).apply {
                text = "Perbarui Mesin Unduh"
                setTextColor(textMain)
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            hdr.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_clear)
                imageTintList = ColorStateList.valueOf(textSub)
                setPadding(dp(7), dp(7), dp(7), dp(7))
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                setOnClickListener { subDlg.dismiss() }
            })
            modal.addView(hdr)
            modal.addView(View(context).apply {
                setBackgroundColor(dividerColor)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            })

            fun addChannelOption(title: String, sub: String, highlight: Boolean, onPick: () -> Unit) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(16), dp(12), dp(14), dp(12))
                    setOnClickListener {
                        subDlg.dismiss()
                        onPick()
                    }
                }
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(context).apply {
                    text = title
                    setTextColor(if (highlight) pal.accentTextColor else textMain)
                    textSize = 13.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                col.addView(TextView(context).apply {
                    text = sub
                    setTextColor(textSub)
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(2) }
                })
                row.addView(col)
                row.addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_chevron_right)
                    imageTintList = ColorStateList.valueOf(textFaint)
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                })
                modal.addView(row)
            }

            addChannelOption(
                "Nightly (Disarankan)",
                "Perbaikan tercepat saat YouTube berubah",
                highlight = true
            ) {
                dialog.dismiss()
                onUpdateEngine(true)
            }
            modal.addView(View(context).apply {
                setBackgroundColor(dividerColor)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                    marginStart = dp(16)
                }
            })
            addChannelOption(
                "Stable",
                "Rilis stabil standar yt-dlp",
                highlight = false
            ) {
                dialog.dismiss()
                onUpdateEngine(false)
            }

            subDlg.setContentView(modal)
            subDlg.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val maxW = if (isLand) dp(340) else dp(304)
                val w = (dm.widthPixels * 0.82f).toInt().coerceAtMost(maxW)
                setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            subDlg.show()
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
                setPadding(dp(4), dp(4), dp(4), dp(4))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0) marginStart = dp(2) }
                setOnClickListener {
                    FxRepository.update(context) { it.copy(palette = theme) }
                    refreshUi()
                }
            }
            val dot = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16))
            }
            val lbl = TextView(context).apply {
                text = name
                textSize = 11f
                setSingleLine(true)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(4) }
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
            onOpenNetworkSettings { refreshUi() }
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

            val enginePair = addChevronRow(
                groupStorage,
                R.drawable.ic_reload,
                "Perbarui Mesin Unduh",
                engineVersionProvider()
            ) {
                openEngineUpdatePicker()
            }
            tvEngineVersionSub = enginePair.second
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
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        dialog.setContentView(root)
        dialog.window?.apply {
            WindowCompat.setDecorFitsSystemWindows(this, false)
            setBackgroundDrawable(ColorDrawable(bgMain))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        refreshUi()
        dialog.show()
    }
}
