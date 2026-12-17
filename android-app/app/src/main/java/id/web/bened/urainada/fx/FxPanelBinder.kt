package id.web.bened.urainada.fx

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.abs

/**
 * Binds all sliders, 6 FX presets, 5 EQ presets, live EqCurveView, Limiter,
 * and non-destructive A/B Original comparison to any view containing view_fx_controls.xml
 * (shared seamlessly by MainActivity and FloatingFxService overlay panel).
 */
class FxPanelBinder(
    private val context: Context,
    private val root: View
) {
    private val fxGridContainer: LinearLayout = root.findViewById(R.id.fxGridContainer)
    private val fxColLeft: LinearLayout = root.findViewById(R.id.fxColLeft)
    private val fxColRight: LinearLayout = root.findViewById(R.id.fxColRight)

    private val tvRateBadge: TextView = root.findViewById(R.id.tvRateBadge)
    private val btnCompare: TextView = root.findViewById(R.id.btnCompareOriginal)

    private val presetViews: Map<String, TextView> = mapOf(
        "normal" to root.findViewById(R.id.presetNormal),
        "slowed_reverb" to root.findViewById(R.id.presetSlowed),
        "nightcore" to root.findViewById(R.id.presetNightcore),
        "bass_boost" to root.findViewById(R.id.presetBassBoost),
        "lofi" to root.findViewById(R.id.presetLofi),
        "concert" to root.findViewById(R.id.presetConcert)
    )

    private val btnLimiter: TextView = root.findViewById(R.id.btnLimiterToggle)
    private val eqPresetContainer: LinearLayout = root.findViewById(R.id.eqPresetContainer)
    private val eqCurveView: EqCurveView = root.findViewById(R.id.eqCurveView)
    private val eqChipViews = ArrayList<Pair<EqPreset, TextView>>()

    private val tvBassVal: TextView = root.findViewById(R.id.tvBassVal)
    private val sbBass: SeekBar = root.findViewById(R.id.sbBass)
    private val tvMidVal: TextView = root.findViewById(R.id.tvMidVal)
    private val sbMid: SeekBar = root.findViewById(R.id.sbMid)
    private val tvTrebleVal: TextView = root.findViewById(R.id.tvTrebleVal)
    private val sbTreble: SeekBar = root.findViewById(R.id.sbTreble)

    private val tvReverbVal: TextView = root.findViewById(R.id.tvReverbVal)
    private val sbReverb: SeekBar = root.findViewById(R.id.sbReverb)
    private val tvVolumeVal: TextView = root.findViewById(R.id.tvVolumeVal)
    private val sbVolume: SeekBar = root.findViewById(R.id.sbVolume)

    private val btnPitchLock: LinearLayout = root.findViewById(R.id.btnPitchLock)
    private val tvPitchLockTitle: TextView = root.findViewById(R.id.tvPitchLockTitle)
    private val tvPitchLockDesc: TextView = root.findViewById(R.id.tvPitchLockDesc)
    private val tvPitchLockBadge: TextView = root.findViewById(R.id.tvPitchLockBadge)
    private val tvSpeedVal: TextView = root.findViewById(R.id.tvSpeedVal)
    private val sbSpeed: SeekBar = root.findViewById(R.id.sbSpeed)
    private val tvPitchVal: TextView = root.findViewById(R.id.tvPitchVal)
    private val sbPitch: SeekBar = root.findViewById(R.id.sbPitch)

    private var updatingUi = false
    private var tempoAvailable = true
    private val tempoPresetIds = setOf("slowed_reverb", "nightcore", "lofi")

    init {
        buildEqChips()
        bindInteractions()
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    /**
     * Switches cleanly between 1-column Portrait and side-by-side 2-column Landscape Studio console
     * (used identically by both MainActivity and the Floating Overlay Panel).
     */
    fun setLandscapeLayout(isLandscape: Boolean) {
        if (isLandscape) {
            fxGridContainer.orientation = LinearLayout.HORIZONTAL
            fxColLeft.layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginEnd = dp(9)
                topMargin = 0
            }
            fxColRight.layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1.08f
            ).apply {
                marginEnd = 0
                topMargin = 0
            }
        } else {
            fxGridContainer.orientation = LinearLayout.VERTICAL
            fxColLeft.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 0
                topMargin = 0
            }
            fxColRight.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = 0
                topMargin = dp(9)
            }
        }
    }

    private fun makePillBg(fillColor: Int, strokeColor: Int, radiusDp: Int = 10): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fillColor)
            setStroke(dp(1), strokeColor)
        }
    }

    private fun buildEqChips() {
        eqPresetContainer.removeAllViews()
        eqChipViews.clear()
        for (preset in FxCatalog.EQ_PRESETS) {
            val tv = TextView(context).apply {
                text = preset.name
                textSize = 10.5f
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    FxRepository.update(context) { cur ->
                        val updated = cur.copy(
                            bypassed = false,
                            bass = preset.bass,
                            mid = preset.mid,
                            treble = preset.treble
                        )
                        updated.copy(enabled = updated.hasAnyFx())
                    }
                }
            }
            eqPresetContainer.addView(tv)
            eqChipViews.add(preset to tv)
        }
    }

    private fun bindInteractions() {
        for (preset in FxCatalog.FX_PRESETS) {
            presetViews[preset.id]?.setOnClickListener {
                if (!tempoAvailable && preset.id in tempoPresetIds) {
                    Toast.makeText(
                        context,
                        "${preset.label} khusus Browser UraiNada — ketuk 'Buka Browser Musik' di bawah.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                FxRepository.update(context) { cur ->
                    if (preset.id == "normal") {
                        cur.copy(
                            enabled = false,
                            bypassed = false,
                            speed = 1.0f,
                            pitch = 0f,
                            preservesPitch = true,
                            bass = 0,
                            mid = 0,
                            treble = 0,
                            reverbWet = 0,
                            limiterEnabled = true,
                            volumePct = 100
                        )
                    } else {
                        cur.copy(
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
                    }
                }
            }
        }

        btnCompare.setOnClickListener {
            FxRepository.update(context) { cur ->
                if (!cur.enabled || !cur.hasAnyFx()) cur else cur.copy(bypassed = !cur.bypassed)
            }
        }

        btnLimiter.setOnClickListener {
            FxRepository.update(context) { cur ->
                cur.copy(
                    enabled = cur.enabled && cur.hasAnyFx(),
                    bypassed = false,
                    limiterEnabled = !cur.limiterEnabled
                )
            }
        }

        btnPitchLock.setOnClickListener {
            if (!tempoAvailable) {
                Toast.makeText(
                    context,
                    "Tempo & Pitch khusus Browser UraiNada (aplikasi luar dikunci Android).",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            FxRepository.update(context) { cur ->
                val nextPreserve = !cur.preservesPitch
                val next = cur.copy(
                    bypassed = false,
                    preservesPitch = nextPreserve,
                    pitch = if (nextPreserve) 0f else cur.pitch
                )
                next.copy(enabled = next.hasAnyFx())
            }
        }

        fun SeekBar.onUserChange(block: (Int) -> Unit) {
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!updatingUi && fromUser) block(progress)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        sbBass.onUserChange { p ->
            val db = p - 12
            FxRepository.update(context) { cur ->
                val next = cur.copy(bypassed = false, bass = db)
                next.copy(enabled = next.hasAnyFx())
            }
        }
        sbMid.onUserChange { p ->
            val db = p - 12
            FxRepository.update(context) { cur ->
                val next = cur.copy(bypassed = false, mid = db)
                next.copy(enabled = next.hasAnyFx())
            }
        }
        sbTreble.onUserChange { p ->
            val db = p - 12
            FxRepository.update(context) { cur ->
                val next = cur.copy(bypassed = false, treble = db)
                next.copy(enabled = next.hasAnyFx())
            }
        }
        sbReverb.onUserChange { p ->
            FxRepository.update(context) { cur ->
                val next = cur.copy(bypassed = false, reverbWet = p)
                next.copy(enabled = next.hasAnyFx())
            }
        }
        sbVolume.onUserChange { p ->
            val pct = 50 + p
            FxRepository.update(context) { cur ->
                val next = cur.copy(bypassed = false, volumePct = pct)
                next.copy(enabled = next.hasAnyFx())
            }
        }
        sbSpeed.onUserChange { p ->
            if (!tempoAvailable) return@onUserChange
            val sp = (50 + p) / 100f
            FxRepository.update(context) { cur ->
                val next = cur.copy(bypassed = false, speed = sp)
                next.copy(enabled = next.hasAnyFx())
            }
        }
        sbPitch.onUserChange { p ->
            if (!tempoAvailable) return@onUserChange
            val st = (p - 12) * 0.5f
            FxRepository.update(context) { cur ->
                val next = cur.copy(
                    bypassed = false,
                    pitch = st,
                    preservesPitch = if (abs(st) > 0.01f) false else cur.preservesPitch
                )
                next.copy(enabled = next.hasAnyFx())
            }
        }
    }

    fun render(state: FxState, isTempoAvailable: Boolean = true) {
        updatingUi = true
        tempoAvailable = isTempoAvailable
        try {
            val pal = state.palette
            val bgApp = Color.parseColor("#0E0F12")
            val bgSubtle = Color.parseColor("#1E2128")
            val border = Color.parseColor("#252932")
            val textMain = Color.parseColor("#F4F5F7")
            val textMuted = Color.parseColor("#9CA3AF")

            // Rate + Pitch summary pill
            val rate = state.effectiveRate()
            val effSt = state.effectivePitchSemitones()
            val stStr = if (effSt > 0f) "+$effSt" else "$effSt"
            tvRateBadge.text = if (isTempoAvailable) {
                String.format(Locale.US, "%.2fx · %s st", rate, stStr)
            } else {
                "Mode App Luar"
            }

            // Non-destructive Original/FX compare button
            val showCompare = state.enabled && state.hasAnyFx()
            btnCompare.visibility = if (showCompare) View.VISIBLE else View.GONE
            if (state.bypassed) {
                btnCompare.text = "Sedang Asli"
                btnCompare.background = makePillBg(pal.accentColor, pal.accentColor, 8)
                btnCompare.setTextColor(Color.WHITE)
            } else {
                btnCompare.text = "Asli"
                btnCompare.background = makePillBg(bgSubtle, border, 8)
                btnCompare.setTextColor(textMain)
            }

            // 6 FX Presets (Smart prediction allows Slowed Reverb + Vokal Jernih to light up together)
            val predictedFxId = FxCatalog.predictActiveFxPresetId(state)
            for (preset in FxCatalog.FX_PRESETS) {
                val tv = presetViews[preset.id] ?: continue
                val lockedByExternal = !isTempoAvailable && preset.id in tempoPresetIds
                val active = !lockedByExternal && (
                    (state.enabled && preset.id == predictedFxId) ||
                        (!state.enabled && preset.id == "normal")
                    )
                val exact = state.enabled && FxCatalog.matchesFxPreset(state, preset)
                if (lockedByExternal) {
                    tv.alpha = 0.36f
                    tv.background = makePillBg(bgApp, border, 10)
                    tv.setTextColor(textMuted)
                } else if (active) {
                    tv.alpha = 1.0f
                    if (exact || !state.enabled) {
                        tv.background = makePillBg(pal.accentColor, pal.accentColor, 10)
                        tv.setTextColor(Color.WHITE)
                    } else {
                        // Smart predicted/combined vibe (e.g. Slowed Reverb + custom EQ)
                        tv.background = makePillBg(pal.accentSoftColor, pal.accentColor, 10)
                        tv.setTextColor(pal.accentTextColor)
                    }
                } else {
                    tv.alpha = 1.0f
                    tv.background = makePillBg(bgApp, border, 10)
                    tv.setTextColor(textMain)
                }
            }

            // 5 EQ Presets (Smart nearest-profile highlight so EQ stays visible when nudged)
            val (predictedEqName, eqIsExact) = FxCatalog.predictActiveEqPreset(state)
            for ((eqp, tv) in eqChipViews) {
                val matched = eqp.name == predictedEqName
                if (matched && eqIsExact) {
                    tv.alpha = 1.0f
                    tv.background = makePillBg(pal.accentSoftColor, pal.accentColor, 8)
                    tv.setTextColor(pal.accentTextColor)
                } else if (matched) {
                    tv.alpha = 0.88f
                    tv.background = makePillBg(bgApp, pal.accentColor, 8)
                    tv.setTextColor(pal.accentTextColor)
                } else {
                    tv.alpha = 1.0f
                    tv.background = makePillBg(bgApp, border, 8)
                    tv.setTextColor(textMuted)
                }
            }

            // Limiter Pill
            if (state.limiterEnabled) {
                btnLimiter.text = "Limiter Aktif"
                btnLimiter.background = makePillBg(pal.accentSoftColor, pal.accentColor, 14)
                btnLimiter.setTextColor(pal.accentTextColor)
            } else {
                btnLimiter.text = "Limiter Mati"
                btnLimiter.background = makePillBg(bgSubtle, border, 14)
                btnLimiter.setTextColor(textMuted)
            }

            // Live EQ curve
            eqCurveView.setValues(state.bass, state.mid, state.treble, pal)

            // Sliders & value readouts
            val tint = ColorStateList.valueOf(pal.accentTextColor)
            listOf(sbBass, sbMid, sbTreble, sbReverb, sbVolume, sbSpeed, sbPitch).forEach { sb ->
                sb.progressTintList = tint
                sb.thumbTintList = ColorStateList.valueOf(textMain)
            }

            sbBass.progress = state.bass + 12
            tvBassVal.text = if (state.bass > 0) "+${state.bass} dB" else "${state.bass} dB"

            sbMid.progress = state.mid + 12
            tvMidVal.text = if (state.mid > 0) "+${state.mid} dB" else "${state.mid} dB"

            sbTreble.progress = state.treble + 12
            tvTrebleVal.text = if (state.treble > 0) "+${state.treble} dB" else "${state.treble} dB"

            sbReverb.progress = state.reverbWet
            tvReverbVal.text = "${state.reverbWet}%"
            tvReverbVal.setTextColor(pal.accentTextColor)

            sbVolume.progress = (state.volumePct - 50).coerceIn(0, 100)
            tvVolumeVal.text = "${state.volumePct}%"
            tvVolumeVal.setTextColor(pal.accentTextColor)

            val unlocked = !state.preservesPitch
            val tempoAlpha = if (isTempoAvailable) 1.0f else 0.36f
            sbSpeed.isEnabled = isTempoAvailable
            sbPitch.isEnabled = isTempoAvailable
            sbSpeed.alpha = tempoAlpha
            sbPitch.alpha = tempoAlpha
            tvSpeedVal.alpha = tempoAlpha
            tvPitchVal.alpha = tempoAlpha
            btnPitchLock.alpha = if (isTempoAvailable) 1.0f else 0.45f

            if (!isTempoAvailable) {
                btnPitchLock.background = makePillBg(bgApp, border, 10)
                tvPitchLockTitle.text = "Tempo & Pitch Terkunci"
                tvPitchLockDesc.text = "Khusus Browser UraiNada (aplikasi luar dikunci Android)"
                tvPitchLockBadge.text = "BROWSER"
                tvPitchLockBadge.background = makePillBg(bgSubtle, border, 6)
                tvPitchLockBadge.setTextColor(textMuted)
            } else {
                btnPitchLock.background = if (unlocked) {
                    makePillBg(pal.accentSoftColor, pal.accentColor, 10)
                } else {
                    makePillBg(bgApp, border, 10)
                }
                tvPitchLockTitle.text = if (unlocked) "Nada Ikut Tempo (Slowed / Vinyl)" else "Nada Terkunci"
                tvPitchLockDesc.text = if (unlocked) {
                    "Pelan jadi berat & cepat jadi cempreng (Browser Musik)"
                } else {
                    "Tempo berubah tanpa mengubah tinggi nada (Browser Musik)"
                }
                tvPitchLockBadge.text = if (unlocked) "BEBAS" else "KUNCI"
                tvPitchLockBadge.background = if (unlocked) {
                    makePillBg(pal.accentColor, pal.accentColor, 6)
                } else {
                    makePillBg(bgSubtle, border, 6)
                }
                tvPitchLockBadge.setTextColor(if (unlocked) Color.WHITE else textMuted)
            }

            sbSpeed.progress = ((state.speed * 100).toInt() - 50).coerceIn(0, 100)
            tvSpeedVal.text = String.format(Locale.US, "%.2fx", state.speed)
            tvSpeedVal.setTextColor(pal.accentTextColor)

            sbPitch.progress = ((state.pitch * 2f).toInt() + 12).coerceIn(0, 24)
            tvPitchVal.text = if (state.pitch > 0f) "+${state.pitch} st" else "${state.pitch} st"
            tvPitchVal.setTextColor(pal.accentTextColor)
        } finally {
            updatingUi = false
        }
    }
}
