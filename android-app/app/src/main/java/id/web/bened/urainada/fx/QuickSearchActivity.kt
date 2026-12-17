package id.web.bened.urainada.fx

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Lightweight translucent floating search bar triggered by tapping the Quick Search
 * notification. Keeps the user on their current app (e.g. WhatsApp / Home) when searching
 * & auto-playing music on YT Music / YouTube / SoundCloud, and switches seamlessly to
 * standard Web/Google search when no music site is active. Zero RemoteInput -> zero SystemUI crash.
 */
class QuickSearchActivity : AppCompatActivity() {

    private var detectedSite: ActiveSiteKind = ActiveSiteKind.WEB
    private var selectedSite: ActiveSiteKind = ActiveSiteKind.WEB

    private lateinit var tvModeBadge: TextView
    private lateinit var tvSwitchMode: TextView
    private lateinit var etQuery: EditText
    private lateinit var btnPrimary: TextView
    private lateinit var btnSecondary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FxRepository.init(this)

        detectedSite = BrowserMediaBridge.detectActiveSite()
        selectedSite = detectedSite

        val dm = resources.displayMetrics
        fun dp(v: Int): Int = (v * dm.density).toInt()
        fun pillBg(fill: Int, stroke: Int, radiusDp: Int = 12): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

        val pal = FxRepository.getState().palette
        val textMain = Color.parseColor("#F4F5F7")
        val textMuted = Color.parseColor("#9CA3AF")

        val backdrop = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setOnClickListener { finish() }
        }

        val cardWidth = minOf(dp(460), dm.widthPixels - dp(24)).coerceAtLeast(dp(260))
        val cardScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                cardWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(10)
            }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.parseColor("#16181F"), Color.parseColor("#2A303C"), 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Top context row: Active site label + optional 1-tap switch between Site and Google Web
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(9) }
        }

        topRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_urainada_mark)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(7) }
        })

        tvModeBadge = TextView(this).apply {
            setTextColor(pal.accentTextColor)
            textSize = 11.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topRow.addView(tvModeBadge)

        tvSwitchMode = TextView(this).apply {
            setTextColor(textMuted)
            textSize = 10.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#2E3440"), 8)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            setOnClickListener {
                selectedSite = if (selectedSite == ActiveSiteKind.WEB) detectedSite else ActiveSiteKind.WEB
                renderModeUi(pal)
            }
        }
        topRow.addView(tvSwitchMode)

        topRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_clear)
            imageTintList = ColorStateList.valueOf(textMuted)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(6) }
            setOnClickListener { finish() }
        })
        card.addView(topRow)

        // Input box row
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg(Color.parseColor("#0E0F12"), Color.parseColor("#2A303C"), 11)
            setPadding(dp(10), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            )
        }

        inputRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(pal.accentTextColor)
            layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(8) }
        })

        etQuery = EditText(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(textMain)
            setHintTextColor(Color.parseColor("#6B7280"))
            textSize = 13.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    actionId == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    submitSearch(autoPlayTop = selectedSite.supportsAutoPlay)
                    true
                } else {
                    false
                }
            }
        }
        inputRow.addView(etQuery)
        card.addView(inputRow)

        // Action buttons row
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        btnSecondary = TextView(this).apply {
            text = "Lihat Daftar"
            setTextColor(textMain)
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = pillBg(Color.parseColor("#1E2128"), Color.parseColor("#2F3542"), 10)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
            setOnClickListener { submitSearch(autoPlayTop = false) }
        }
        btnRow.addView(btnSecondary)

        btnPrimary = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = pillBg(pal.accentColor, pal.accentColor, 10)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { submitSearch(autoPlayTop = selectedSite.supportsAutoPlay) }
        }
        btnRow.addView(btnPrimary)
        card.addView(btnRow)

        cardScroll.addView(card)
        backdrop.addView(cardScroll)
        ViewCompat.setOnApplyWindowInsetsListener(backdrop) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(backdrop)

        renderModeUi(pal)
        etQuery.post {
            etQuery.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(etQuery, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun renderModeUi(pal: PaletteTheme) {
        val canSwitch = detectedSite != ActiveSiteKind.WEB
        tvSwitchMode.visibility = if (canSwitch) View.VISIBLE else View.GONE
        if (canSwitch) {
            tvSwitchMode.text = if (selectedSite == ActiveSiteKind.WEB) {
                "Ke ${detectedSite.label}"
            } else {
                "Ke Google"
            }
        }

        if (selectedSite.supportsAutoPlay) {
            tvModeBadge.text = "${selectedSite.label} · Putar di latar belakang"
            etQuery.hint = "Ketik judul lagu / artis..."
            btnPrimary.text = "Putar Teratas"
            btnSecondary.visibility = View.VISIBLE
        } else if (selectedSite != ActiveSiteKind.WEB) {
            tvModeBadge.text = "Cari di ${selectedSite.label}"
            etQuery.hint = "Ketik kata kunci di ${selectedSite.label}..."
            btnPrimary.text = "Cari di ${selectedSite.label}"
            btnSecondary.visibility = View.GONE
        } else {
            tvModeBadge.text = "Pencarian Browser · Google / URL"
            etQuery.hint = "Cari di Google atau ketik alamat situs..."
            btnPrimary.text = "Cari"
            btnSecondary.visibility = View.GONE
        }
    }

    private fun looksLikeDirectWebAddress(raw: String): Boolean {
        if (DownloadFormatUtils.extractFirstHttpUrl(raw) != null) return true
        if (raw.contains(' ') || !raw.contains('.') || raw.startsWith('.') || raw.endsWith('.')) return false
        val tld = raw.substringAfterLast('.').lowercase()
        return tld.length in 2..12 && tld.all { it in 'a'..'z' }
    }

    private fun submitSearch(autoPlayTop: Boolean) {
        val query = etQuery.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            Toast.makeText(this, "Ketik kata kunci dulu ya.", Toast.LENGTH_SHORT).show()
            return
        }

        // If user typed a direct URL or domain (e.g. tiktok.com), always open it directly in Browser
        val effectiveSite = if (looksLikeDirectWebAddress(query)) ActiveSiteKind.WEB else selectedSite
        val effectiveAutoPlay = autoPlayTop && effectiveSite.supportsAutoPlay

        // Background silent Search + Auto-Play Top Result WITHOUT bringing MainActivity over WA/Home!
        if (effectiveAutoPlay && BrowserMediaBridge.hasCommandHandler()) {
            BrowserMediaBridge.dispatchCommand(
                WebMediaCommand.SearchInSite(
                    query = query,
                    site = effectiveSite,
                    autoPlayTop = true
                )
            )
            Toast.makeText(
                this,
                "Memutar '${query.take(32)}' di ${effectiveSite.label}...",
                Toast.LENGTH_SHORT
            ).show()
            finish()
            return
        }

        // Otherwise open MainActivity Browser directly with the requested query & site context
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_BROWSER, true)
                putExtra(MainActivity.EXTRA_SEARCH_QUERY, query)
                putExtra(MainActivity.EXTRA_SEARCH_SITE, effectiveSite.name)
                putExtra(MainActivity.EXTRA_AUTO_PLAY_TOP, effectiveAutoPlay)
            }
        )
        finish()
    }
}
