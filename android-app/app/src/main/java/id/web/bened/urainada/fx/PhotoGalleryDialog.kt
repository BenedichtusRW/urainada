package id.web.bened.urainada.fx

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Adaptive Photo Downloader dialogs for UraiNada Pro:
 * 1) showSinglePhotoDialog: instant 1-photo preview + real KB/MB probe on WebView Long-Press
 * 2) showGalleryDialog: multi-photo selector (default 0 selected so storage never bloats),
 *    per-photo KB/MB size probe, 1-tap individual download pill, and live total MB counter.
 */
object PhotoGalleryDialog {

    private fun dp(context: Context, v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private fun pillBg(context: Context, fill: Int, stroke: Int, radiusDp: Int = 9): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(context, 1), stroke)
        }
    }

    fun showSinglePhotoDialog(
        context: Context,
        imageUrl: String,
        pageTitle: String,
        referer: String?,
        cookie: String?,
        userAgent: String?,
        palette: PaletteTheme,
        onConfirmDownload: (DetectedPhoto) -> Unit
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val mainHandler = Handler(Looper.getMainLooper())
        val loader = Executors.newFixedThreadPool(2)

        val guessedExt = WebPageMediaScanner.guessImageExtFromUrl(imageUrl)
        val photo = DetectedPhoto(
            url = imageUrl,
            width = 0,
            height = 0,
            alt = pageTitle,
            guessedExt = guessedExt,
            estimatedBytes = 0L,
            exactSizeKnown = false
        )

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(context, Color.parseColor("#16181D"), Color.parseColor("#353B47"), 14)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvTitle = TextView(context).apply {
            text = "Unduh Foto Asli"
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = TextView(context).apply {
            text = "X"
            setTextColor(Color.parseColor("#F87171"))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = pillBg(context, Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
            layoutParams = LinearLayout.LayoutParams(dp(context, 28), dp(context, 28))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(tvTitle)
        header.addView(btnClose)
        root.addView(header)

        val ivPreview = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = pillBg(context, Color.parseColor("#0E0F12"), Color.parseColor("#252932"), 10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(context, 180)
            ).apply {
                topMargin = dp(context, 10)
            }
        }
        root.addView(ivPreview)

        val tvMeta = TextView(context).apply {
            text = "Format: ${guessedExt.uppercase(Locale.US)} · Mengecek ukuran..."
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 8), 0, dp(context, 4))
        }
        root.addView(tvMeta)

        val tvHint = TextView(context).apply {
            text = "Disimpan mentah sesuai format aslinya ke Download/UraiNada"
            setTextColor(Color.parseColor("#6B7280"))
            textSize = 9.5f
            gravity = Gravity.CENTER
        }
        root.addView(tvHint)

        val btnDownload = TextView(context).apply {
            text = "Unduh Foto Ini"
            gravity = Gravity.CENTER
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = pillBg(context, palette.accentColor, palette.accentColor, 10)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(context, 10)
            }
            setOnClickListener {
                dialog.dismiss()
                onConfirmDownload(photo)
            }
        }
        root.addView(btnDownload)

        dialog.setOnDismissListener { loader.shutdownNow() }

        loader.execute {
            val bmp = WebPhotoDownloader.loadThumbnail(imageUrl, referer, cookie, userAgent, 420)
            mainHandler.post {
                if (dialog.isShowing && bmp != null) {
                    ivPreview.setImageBitmap(bmp)
                }
            }
        }

        loader.execute {
            val (bytes, realExt) = WebPhotoDownloader.probeImageSizeAndExt(imageUrl, referer, cookie, userAgent)
            val extLabel = (realExt ?: guessedExt).uppercase(Locale.US)
            if (bytes > 0L) {
                photo.estimatedBytes = bytes
                photo.exactSizeKnown = true
            }
            mainHandler.post {
                if (dialog.isShowing) {
                    val sizeStr = if (bytes > 0L) DownloadFormatUtils.formatExactBytes(bytes) else "Ukuran menyesuaikan"
                    tvMeta.text = "Format Asli: $extLabel · $sizeStr"
                }
            }
        }

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = context.resources.displayMetrics
            setLayout((dm.widthPixels * 0.88f).toInt().coerceAtMost(dp(context, 420)), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    fun showGalleryDialog(
        context: Context,
        scanResult: PageScanResult,
        referer: String?,
        cookie: String?,
        userAgent: String?,
        palette: PaletteTheme,
        onDownloadSelected: (List<DetectedPhoto>) -> Unit
    ) {
        val photos = scanResult.photos
        if (photos.isEmpty()) return

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val mainHandler = Handler(Looper.getMainLooper())
        val loaderPool = Executors.newFixedThreadPool(4)

        val dm = context.resources.displayMetrics
        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            dm.widthPixels > dm.heightPixels

        // Default 0 selected so user explicitly picks 1 or multiple without bloating phone storage
        val selectedIndices = LinkedHashSet<Int>()
        val cardViews = ArrayList<LinearLayout>()
        val checkBadges = ArrayList<TextView>()
        val sizeLabels = ArrayList<TextView>()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(context, Color.parseColor("#16181D"), Color.parseColor("#353B47"), 14)
            setPadding(dp(context, 13), dp(context, 11), dp(context, 13), dp(context, 11))
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headerLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvTitle = TextView(context).apply {
            text = "Foto di Halaman (${photos.size})"
            setTextColor(Color.parseColor("#F4F5F7"))
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setSingleLine(true)
        }
        val tvSub = TextView(context).apply {
            text = "Disimpan sesuai format asli (PNG/JPG/WEBP) ke Download/UraiNada"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 9.5f
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        }
        headerLeft.addView(tvTitle)
        headerLeft.addView(tvSub)

        val btnSelectAll = TextView(context).apply {
            text = "Pilih Semua"
            setTextColor(palette.accentTextColor)
            textSize = 10f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = pillBg(context, palette.accentSoftColor, palette.accentColor, 8)
            setPadding(dp(context, 9), dp(context, 5), dp(context, 9), dp(context, 5))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(context, 6)
            }
        }

        val btnClose = TextView(context).apply {
            text = "X"
            setTextColor(Color.parseColor("#F87171"))
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = pillBg(context, Color.parseColor("#1E2128"), Color.parseColor("#353B47"), 8)
            layoutParams = LinearLayout.LayoutParams(dp(context, 28), dp(context, 28))
            setOnClickListener { dialog.dismiss() }
        }

        header.addView(headerLeft)
        header.addView(btnSelectAll)
        header.addView(btnClose)
        root.addView(header)

        // Scrollable Photo Grid
        val scroll = ScrollView(context).apply {
            val maxH = (dm.heightPixels * if (isLandscape) 0.56f else 0.58f).toInt().coerceAtLeast(dp(context, 180))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH).apply {
                topMargin = dp(context, 9)
            }
        }
        val gridContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val btnDownloadAll = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(context, 9)
            }
        }

        fun updateSelectionUi() {
            val border = Color.parseColor("#252932")
            val dark = Color.parseColor("#0E0F12")
            val subtle = Color.parseColor("#1E2128")
            val muted = Color.parseColor("#9CA3AF")

            for (idx in photos.indices) {
                val chosen = selectedIndices.contains(idx)
                cardViews[idx].background = if (chosen) {
                    pillBg(context, palette.accentSoftColor, palette.accentColor, 10)
                } else {
                    pillBg(context, dark, border, 10)
                }
                checkBadges[idx].text = if (chosen) "DIPILIH" else "PILIH"
                checkBadges[idx].background = if (chosen) {
                    pillBg(context, palette.accentColor, palette.accentColor, 6)
                } else {
                    pillBg(context, Color.parseColor("#B30E0F12"), border, 6)
                }
                checkBadges[idx].setTextColor(if (chosen) Color.WHITE else Color.parseColor("#D1D5DB"))
            }

            btnSelectAll.text = if (selectedIndices.size == photos.size) "Batal Semua" else "Pilih Semua"

            if (selectedIndices.isEmpty()) {
                btnDownloadAll.text = "Ketuk foto untuk memilih, atau klik Unduh di tiap foto"
                btnDownloadAll.background = pillBg(context, subtle, border, 10)
                btnDownloadAll.setTextColor(muted)
            } else {
                var sumBytes = 0L
                for (idx in selectedIndices) {
                    sumBytes += photos[idx].estimatedBytes.coerceAtLeast(0L)
                }
                val sumLabel = DownloadFormatUtils.formatBytes(sumBytes)
                btnDownloadAll.text = "Unduh Terpilih (${selectedIndices.size} Foto · $sumLabel)"
                btnDownloadAll.background = pillBg(context, palette.accentColor, palette.accentColor, 10)
                btnDownloadAll.setTextColor(Color.WHITE)
            }
        }

        btnSelectAll.setOnClickListener {
            if (selectedIndices.size == photos.size) {
                selectedIndices.clear()
            } else {
                for (i in photos.indices) selectedIndices.add(i)
            }
            updateSelectionUi()
        }

        btnDownloadAll.setOnClickListener {
            if (selectedIndices.isEmpty()) return@setOnClickListener
            val chosenList = selectedIndices.sorted().map { photos[it] }
            dialog.dismiss()
            onDownloadSelected(chosenList)
        }

        val cols = if (isLandscape) 3 else 2
        var i = 0
        while (i < photos.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (i > 0) topMargin = dp(context, 7)
                }
            }

            for (c in 0 until cols) {
                val idx = i + c
                if (idx < photos.size) {
                    val photo = photos[idx]
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (c > 0) marginStart = dp(context, 7)
                        }
                        setOnClickListener {
                            if (!selectedIndices.add(idx)) selectedIndices.remove(idx)
                            updateSelectionUi()
                        }
                    }

                    val thumbFrame = FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(context, if (isLandscape) 94 else 112)
                        )
                    }
                    val iv = ImageView(context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(Color.parseColor("#181A20"))
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                    val badgeCheck = TextView(context).apply {
                        text = "PILIH"
                        textSize = 8.5f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setPadding(dp(context, 6), dp(context, 2), dp(context, 6), dp(context, 2))
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.END
                        ).apply {
                            topMargin = dp(context, 4)
                            marginEnd = dp(context, 4)
                        }
                    }
                    val badgeExt = TextView(context).apply {
                        text = photo.guessedExt.uppercase(Locale.US)
                        setTextColor(Color.WHITE)
                        textSize = 8.5f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        background = pillBg(context, Color.parseColor("#B30E0F12"), Color.parseColor("#353B47"), 5)
                        setPadding(dp(context, 5), dp(context, 2), dp(context, 5), dp(context, 2))
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM or Gravity.START
                        ).apply {
                            bottomMargin = dp(context, 4)
                            marginStart = dp(context, 4)
                        }
                    }
                    thumbFrame.addView(iv)
                    thumbFrame.addView(badgeCheck)
                    thumbFrame.addView(badgeExt)
                    card.addView(thumbFrame)

                    val metaRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply {
                            topMargin = dp(context, 5)
                        }
                    }
                    val infoCol = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val resText = if (photo.width > 0 && photo.height > 0) "${photo.width}x${photo.height}" else "Foto Asli"
                    val tvRes = TextView(context).apply {
                        text = resText
                        setTextColor(Color.parseColor("#F4F5F7"))
                        textSize = 9.5f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setSingleLine(true)
                    }
                    val tvSize = TextView(context).apply {
                        text = DownloadFormatUtils.formatBytes(photo.estimatedBytes)
                        setTextColor(Color.parseColor("#9CA3AF"))
                        textSize = 9f
                        setSingleLine(true)
                    }
                    infoCol.addView(tvRes)
                    infoCol.addView(tvSize)

                    val btnSingle = TextView(context).apply {
                        text = "Unduh"
                        setTextColor(palette.accentTextColor)
                        textSize = 9f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        background = pillBg(context, Color.parseColor("#1E2128"), palette.accentColor, 6)
                        setPadding(dp(context, 7), dp(context, 4), dp(context, 7), dp(context, 4))
                        setOnClickListener {
                            dialog.dismiss()
                            onDownloadSelected(listOf(photo))
                        }
                    }

                    metaRow.addView(infoCol)
                    metaRow.addView(btnSingle)
                    card.addView(metaRow)

                    cardViews.add(card)
                    checkBadges.add(badgeCheck)
                    sizeLabels.add(tvSize)
                    row.addView(card)

                    // Async thumbnail & real HTTP HEAD size probe
                    loaderPool.execute {
                        val bmp = WebPhotoDownloader.loadThumbnail(photo.url, referer, cookie, userAgent, 220)
                        mainHandler.post {
                            if (dialog.isShowing && bmp != null) {
                                iv.setImageBitmap(bmp)
                            }
                        }
                    }
                    loaderPool.execute {
                        val (exactBytes, realExt) = WebPhotoDownloader.probeImageSizeAndExt(
                            photo.url, referer, cookie, userAgent
                        )
                        if (exactBytes > 0L) {
                            photo.estimatedBytes = exactBytes
                            photo.exactSizeKnown = true
                        }
                        mainHandler.post {
                            if (dialog.isShowing) {
                                if (!realExt.isNullOrBlank()) {
                                    badgeExt.text = realExt.uppercase(Locale.US)
                                }
                                if (exactBytes > 0L) {
                                    tvSize.text = DownloadFormatUtils.formatExactBytes(exactBytes)
                                    if (selectedIndices.contains(idx)) {
                                        updateSelectionUi()
                                    }
                                }
                            }
                        }
                    }
                } else {
                    row.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                            if (c > 0) marginStart = dp(context, 7)
                        }
                    })
                }
            }
            gridContainer.addView(row)
            i += cols
        }

        scroll.addView(gridContainer)
        root.addView(scroll)
        root.addView(btnDownloadAll)

        dialog.setOnDismissListener { loaderPool.shutdownNow() }
        updateSelectionUi()

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val widthPx = if (isLandscape) {
                (dm.widthPixels * 0.84f).toInt().coerceAtMost(dp(context, 620))
            } else {
                (dm.widthPixels * 0.94f).toInt()
            }
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
