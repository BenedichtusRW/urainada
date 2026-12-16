package id.web.bened.urainada.fx

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * VidMate-style Obsidian format, quality, size & UraiNada FX selector dialog for UraiNada Pro.
 * Adapts smoothly to both Portrait (2-column cards) and Landscape (3-column cards, bounded height).
 */
class DownloadSheetDialog(
    private val context: Context,
    private val analysis: MediaAnalysis,
    private val currentFxState: FxState,
    private val detectedPhotoCount: Int = 0,
    private val onOpenPhotos: (() -> Unit)? = null,
    private val onStartDownload: (
        option: FormatOption,
        videoContainer: String,
        applyFx: Boolean,
        fxState: FxState,
        fxLabel: String
    ) -> Unit
) {

    private val pal = currentFxState.palette
    private var selectedKind = DownloadMediaKind.AUDIO
    private var selectedOption: FormatOption =
        analysis.audioOptions.firstOrNull { it.id == "audio_mp3_128" }
            ?: analysis.audioOptions.first()
    private var selectedVideoContainer = "mp4"
    private var applyFx = false
    private var selectedFxProfileId = "control" // "control" or FxPreset.id

    private lateinit var dialog: Dialog
    private lateinit var tabAudio: TextView
    private lateinit var tabVideo: TextView
    private lateinit var containerRow: LinearLayout
    private lateinit var optionsGrid: LinearLayout
    private lateinit var btnModeOriginal: TextView
    private lateinit var btnModeFx: TextView
    private lateinit var fxPresetSection: LinearLayout
    private lateinit var tvFxPreview: TextView
    private lateinit var btnConfirm: TextView

    private val containerButtons = LinkedHashMap<String, TextView>()
    private val fxProfileButtons = LinkedHashMap<String, TextView>()

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun pillBg(fill: Int, stroke: Int, radiusDp: Int = 9): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }
    }

    fun show() {
        dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val dm = context.resources.displayMetrics
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            dm.widthPixels > dm.heightPixels

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.parseColor("#16181D"), Color.parseColor("#353B47"), 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        // 1. Header: Title + Meta + Close X
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvTitle = TextView(context).apply {
            text = analysis.title
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val metaParts = listOf(
            analysis.extractor,
            analysis.uploader,
            DownloadFormatUtils.formatDuration(analysis.durationSec)
        ).filter { it.isNotBlank() && it != "--:--" }
        val tvMeta = TextView(context).apply {
            text = metaParts.joinToString(" · ")
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 10.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        titleCol.addView(tvTitle)
        titleCol.addView(tvMeta)

        val btnClose = TextView(context).apply {
            text = "X"
            setTextColor(Color.parseColor("#F87171"))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
                marginStart = dp(8)
            }
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(titleCol)
        if (detectedPhotoCount > 0 && onOpenPhotos != null) {
            val btnPhotos = TextView(context).apply {
                text = "Foto ($detectedPhotoCount)"
                setTextColor(pal.accentTextColor)
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                background = pillBg(pal.accentSoftColor, pal.accentColor, 8)
                setPadding(dp(8), dp(5), dp(8), dp(5))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(6)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onOpenPhotos.invoke()
                }
            }
            header.addView(btnPhotos)
        }
        header.addView(btnClose)
        root.addView(header)

        // 2. Scrollable Body
        val scroll = ScrollView(context).apply {
            val maxH = (dm.heightPixels * if (isLandscape) 0.56f else 0.58f).toInt().coerceAtLeast(dp(180))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH).apply {
                topMargin = dp(10)
            }
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Audio / Video Switcher
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#252932"), 10)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        tabAudio = TextView(context).apply {
            text = "Audio (MP3 / M4A / WAV / FLAC)"
            gravity = Gravity.CENTER
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                selectedKind = DownloadMediaKind.AUDIO
                if (selectedOption.kind != DownloadMediaKind.AUDIO) {
                    selectedOption = analysis.audioOptions.firstOrNull { it.id == "audio_mp3_128" }
                        ?: analysis.audioOptions.first()
                }
                renderAll(isLandscape)
            }
        }
        tabVideo = TextView(context).apply {
            text = "Video (144p - 1080p HD)"
            gravity = Gravity.CENTER
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                selectedKind = DownloadMediaKind.VIDEO
                if (selectedOption.kind != DownloadMediaKind.VIDEO && analysis.videoOptions.isNotEmpty()) {
                    selectedOption = analysis.videoOptions.firstOrNull { it.videoHeight == 720 }
                        ?: analysis.videoOptions.last()
                }
                renderAll(isLandscape)
            }
        }
        tabRow.addView(tabAudio)
        tabRow.addView(tabVideo)
        body.addView(tabRow)

        // Video Container Picker (MP4 / MOV / MKV / WEBM)
        containerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(9)
            }
        }
        val lblContainer = TextView(context).apply {
            text = "Format Video:"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 10.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
        }
        containerRow.addView(lblContainer)
        for (ext in listOf("mp4", "mov", "mkv", "webm")) {
            val pill = TextView(context).apply {
                text = ext.uppercase(Locale.US)
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setPadding(dp(10), dp(5), dp(10), dp(5))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    selectedVideoContainer = ext
                    renderAll(isLandscape)
                }
            }
            containerButtons[ext] = pill
            containerRow.addView(pill)
        }
        body.addView(containerRow)

        // Format / Quality Option Grid
        optionsGrid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(9)
            }
        }
        body.addView(optionsGrid)

        // Audio Effect Mode Card (Original vs Pakai Efek UraiNada)
        val fxCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#252932"), 10)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
        }

        val tvFxHeader = TextView(context).apply {
            text = "MODE SUARA HASIL UNDUHAN"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 9.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        fxCard.addView(tvFxHeader)

        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }
        btnModeOriginal = TextView(context).apply {
            text = "Original (Asli)"
            gravity = Gravity.CENTER
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                applyFx = false
                renderAll(isLandscape)
            }
        }
        btnModeFx = TextView(context).apply {
            text = "Pakai Efek UraiNada"
            gravity = Gravity.CENTER
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                applyFx = true
                // Default to Slowed Reverb if Kontrol tab currently has flat Neutral FX
                if (selectedFxProfileId == "control" && !currentFxState.hasAnyFx()) {
                    selectedFxProfileId = "slowed_reverb"
                }
                renderAll(isLandscape)
            }
        }
        modeRow.addView(btnModeOriginal)
        modeRow.addView(btnModeFx)
        fxCard.addView(modeRow)

        fxPresetSection = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }

        val hScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val presetStrip = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val profileEntries = ArrayList<Pair<String, String>>()
        profileEntries.add(Pair("control", "Sesuai Kontrol"))
        for (p in FxCatalog.FX_PRESETS) {
            if (p.id != "normal") {
                profileEntries.add(Pair(p.id, p.label))
            }
        }
        for ((id, label) in profileEntries) {
            val chip = TextView(context).apply {
                text = label
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setSingleLine(true)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    selectedFxProfileId = id
                    renderAll(isLandscape)
                }
            }
            fxProfileButtons[id] = chip
            presetStrip.addView(chip)
        }
        hScroll.addView(presetStrip)
        fxPresetSection.addView(hScroll)

        tvFxPreview = TextView(context).apply {
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 10f
            setPadding(0, dp(6), 0, 0)
        }
        fxPresetSection.addView(tvFxPreview)
        fxCard.addView(fxPresetSection)

        body.addView(fxCard)
        scroll.addView(body)
        root.addView(scroll)

        // 3. Footer Confirm Button
        btnConfirm = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = pillBg(pal.accentColor, pal.accentColor, 10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
            }
            setOnClickListener {
                val (fxStateToUse, fxName) = resolveSelectedFx()
                dialog.dismiss()
                onStartDownload(
                    selectedOption,
                    selectedVideoContainer,
                    applyFx && fxStateToUse.hasAnyFx(),
                    fxStateToUse,
                    fxName
                )
            }
        }
        root.addView(btnConfirm)

        renderAll(isLandscape)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val widthPx = if (isLandscape) {
                (dm.widthPixels * 0.78f).toInt().coerceAtMost(dp(580))
            } else {
                (dm.widthPixels * 0.94f).toInt()
            }
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun resolveSelectedFx(): Pair<FxState, String> {
        if (!applyFx) return Pair(FxState(), "Asli")
        if (selectedFxProfileId == "control") {
            val active = currentFxState.copy(enabled = true, bypassed = false)
            return Pair(active, DownloadFormatUtils.describeFxShort(active))
        }
        val preset = FxCatalog.FX_PRESETS.firstOrNull { it.id == selectedFxProfileId }
            ?: return Pair(currentFxState.copy(enabled = true, bypassed = false), "Efek Kustom")
        val state = currentFxState.copy(
            enabled = true,
            bypassed = false,
            speed = preset.speed,
            pitch = preset.pitch,
            preservesPitch = preset.preservesPitch,
            bass = preset.bass,
            mid = preset.mid,
            treble = preset.treble,
            reverbWet = preset.reverbWet,
            limiterEnabled = preset.limiterEnabled
        )
        return Pair(state, preset.label)
    }

    private fun renderAll(isLandscape: Boolean) {
        val muted = Color.parseColor("#9CA3AF")
        val textMain = Color.parseColor("#F4F5F7")
        val subtle = Color.parseColor("#1E2128")
        val border = Color.parseColor("#252932")

        // Audio / Video Tabs
        if (selectedKind == DownloadMediaKind.AUDIO) {
            tabAudio.background = pillBg(pal.accentColor, pal.accentColor, 8)
            tabAudio.setTextColor(Color.WHITE)
            tabVideo.background = null
            tabVideo.setTextColor(muted)
            containerRow.visibility = View.GONE
        } else {
            tabVideo.background = pillBg(pal.accentColor, pal.accentColor, 8)
            tabVideo.setTextColor(Color.WHITE)
            tabAudio.background = null
            tabAudio.setTextColor(muted)
            containerRow.visibility = View.VISIBLE
        }

        // Video container pills
        for ((ext, view) in containerButtons) {
            if (ext == selectedVideoContainer) {
                view.background = pillBg(pal.accentSoftColor, pal.accentColor, 8)
                view.setTextColor(pal.accentTextColor)
            } else {
                view.background = pillBg(subtle, border, 8)
                view.setTextColor(muted)
            }
        }

        // Rebuild option grid
        optionsGrid.removeAllViews()
        val list = if (selectedKind == DownloadMediaKind.AUDIO) {
            analysis.audioOptions
        } else {
            analysis.videoOptions
        }
        val cols = if (isLandscape) 3 else 2
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (i > 0) topMargin = dp(6)
                }
            }
            for (c in 0 until cols) {
                val idx = i + c
                if (idx < list.size) {
                    val opt = list[idx]
                    val active = opt.id == selectedOption.id
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        background = if (active) {
                            pillBg(pal.accentSoftColor, pal.accentColor, 9)
                        } else {
                            pillBg(Color.parseColor("#0E0F12"), border, 9)
                        }
                        setPadding(dp(9), dp(8), dp(9), dp(8))
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f
                        ).apply {
                            if (c > 0) marginStart = dp(6)
                        }
                        setOnClickListener {
                            selectedOption = opt
                            renderAll(isLandscape)
                        }
                    }
                    val tvQ = TextView(context).apply {
                        text = if (opt.kind == DownloadMediaKind.VIDEO) {
                            "${selectedVideoContainer.uppercase(Locale.US)} · ${opt.qualityLabel}"
                        } else {
                            opt.qualityLabel
                        }
                        setTextColor(if (active) pal.accentTextColor else textMain)
                        textSize = 11f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setSingleLine(true)
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    val tvD = TextView(context).apply {
                        text = opt.detailLabel
                        setTextColor(muted)
                        textSize = 9.5f
                        setSingleLine(true)
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2), 0, 0)
                    }
                    card.addView(tvQ)
                    card.addView(tvD)
                    row.addView(card)
                } else {
                    row.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                            if (c > 0) marginStart = dp(6)
                        }
                    })
                }
            }
            optionsGrid.addView(row)
            i += cols
        }

        // Sound Mode (Original vs Efek)
        if (!applyFx) {
            btnModeOriginal.background = pillBg(pal.accentColor, pal.accentColor, 8)
            btnModeOriginal.setTextColor(Color.WHITE)
            btnModeFx.background = pillBg(subtle, border, 8)
            btnModeFx.setTextColor(muted)
            fxPresetSection.visibility = View.GONE
        } else {
            btnModeFx.background = pillBg(pal.accentColor, pal.accentColor, 8)
            btnModeFx.setTextColor(Color.WHITE)
            btnModeOriginal.background = pillBg(subtle, border, 8)
            btnModeOriginal.setTextColor(muted)
            fxPresetSection.visibility = View.VISIBLE
        }

        for ((id, chip) in fxProfileButtons) {
            if (id == selectedFxProfileId) {
                chip.background = pillBg(pal.accentSoftColor, pal.accentColor, 8)
                chip.setTextColor(pal.accentTextColor)
            } else {
                chip.background = pillBg(subtle, border, 8)
                chip.setTextColor(textMain)
            }
        }

        val (resolvedFx, resolvedName) = resolveSelectedFx()
        tvFxPreview.text = if (applyFx) {
            if (!resolvedFx.hasAnyFx()) {
                "Kontrol sedang Netral (Asli) — pilih preset di atas seperti Slowed Reverb / Nightcore."
            } else {
                val extra = if (selectedOption.kind == DownloadMediaKind.VIDEO &&
                    absSpeedChanged(resolvedFx)
                ) {
                    " · Tempo video ikut disesuaikan (butuh waktu render ekstra)"
                } else {
                    ""
                }
                "Akan dirender lokal: $resolvedName (${DownloadFormatUtils.describeFxShort(resolvedFx)})$extra"
            }
        } else {
            ""
        }

        val formatSummary = if (selectedOption.kind == DownloadMediaKind.VIDEO) {
            "${selectedVideoContainer.uppercase(Locale.US)} ${selectedOption.qualityLabel}"
        } else {
            selectedOption.qualityLabel
        }
        val modeSummary = if (applyFx && resolvedFx.hasAnyFx()) resolvedName else "Asli"
        btnConfirm.text = "Unduh ke Download/UraiNada ($formatSummary · $modeSummary)"
    }

    private fun absSpeedChanged(fx: FxState): Boolean {
        val factor = if (!fx.preservesPitch) fx.effectiveRate() else fx.speed
        return kotlin.math.abs(factor - 1.0f) > 0.005f
    }
}
