package id.web.bened.urainada.fx

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Native Android 9+ Studio Audio DSP Engine:
 * - Primary: DynamicsProcessing (5-band smooth EQ + Studio Limiter + Input Gain)
 * - Universal Hardware Fallbacks for OEM ROMs (Xiaomi/MediaTek/Oppo/Vivo) where DynamicsProcessing
 *   on session 0 fails: classic Equalizer + LoudnessEnhancer
 * - True INSERT effects that work reliably on Global Mix (session 0): BassBoost + Virtualizer (3D hall space)
 * - Dedicated-session fallback only when session 0 is blocked by OEM HAL (prevents stale player sessions
 *   from ever silencing Global DSP on YouTube / TikTok / UraiNada Browser).
 */
object AudioDspManager {
    private val BAND_CUTOFFS_HZ = floatArrayOf(80f, 180f, 1000f, 3800f, 10000f)

    private fun <T> createWithHighPriority(factory: (Int) -> T): T? {
        return runCatching { factory(Int.MAX_VALUE) }.getOrNull()
            ?: runCatching { factory(100) }.getOrNull()
            ?: runCatching { factory(0) }.getOrNull()
    }

    private class SessionPipeline(val sessionId: Int) {
        var dp: DynamicsProcessing? = null
        var fallbackEq: Equalizer? = null
        var loudness: LoudnessEnhancer? = null
        var bassBoost: BassBoost? = null
        var virtualizer: Virtualizer? = null
        var envReverb: EnvironmentalReverb? = null
        var presetReverb: PresetReverb? = null

        init {
            dp = createWithHighPriority { prio ->
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true,
                    5,
                    false,
                    0,
                    false,
                    0,
                    true
                ).build()
                DynamicsProcessing(prio, sessionId, cfg)
            }

            // Classic Android hardware Equalizer fallback whenever DynamicsProcessing is unsupported on session 0
            if (dp == null) {
                fallbackEq = createWithHighPriority { prio -> Equalizer(prio, sessionId) }
            }

            // LoudnessEnhancer works cleanly as a true INSERT gain booster on almost every Android 9-15 device
            loudness = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()

            // True INSERT BassBoost & 3D Virtualizer (spatial/hall effect works even when aux reverb is ignored on session 0)
            bassBoost = createWithHighPriority { prio -> BassBoost(prio, sessionId) }
            virtualizer = createWithHighPriority { prio -> Virtualizer(prio, sessionId) }

            // Auxiliary/Insert reverb (mainly audible on dedicated sessions or HALs supporting insert reverb)
            if (sessionId > 0) {
                envReverb = createWithHighPriority { prio -> EnvironmentalReverb(prio, sessionId) }
                if (envReverb == null) {
                    presetReverb = createWithHighPriority { prio -> PresetReverb(prio, sessionId) }
                }
            }
        }

        fun apply(state: FxState, activeForOutput: Boolean) {
            val shouldRun = activeForOutput && state.enabled && !state.bypassed && state.hasAnyFx()
            val wet = state.reverbWet.coerceIn(0, 85)
            // Subtle warm room shelf when reverb is high so Konser / Slowed Reverb always feels spacious
            val roomWarmBass = if (wet >= 25) (wet / 35f) else 0f
            val roomAirTreble = if (wet >= 40) ((wet - 30) / 35f) else 0f

            // 1) Primary 5-band DynamicsProcessing (EQ + Limiter + Input Gain)
            var dpApplied = false
            runCatching {
                val proc = dp ?: return@runCatching
                if (!shouldRun) {
                    proc.enabled = false
                    dpApplied = true
                    return@runCatching
                }

                val eq = DynamicsProcessing.Eq(true, true, 5)
                val b = (state.bass.toFloat() + roomWarmBass).coerceIn(-12f, 12f)
                val m = state.mid.toFloat()
                val t = (state.treble.toFloat() + roomAirTreble).coerceIn(-12f, 12f)
                val gains = floatArrayOf(
                    b,
                    b * 0.72f + m * 0.20f,
                    m,
                    m * 0.25f + t * 0.65f,
                    t
                )
                for (i in 0 until 5) {
                    val band = eq.getBand(i)
                    band.isEnabled = true
                    band.cutoffFrequency = BAND_CUTOFFS_HZ[i]
                    band.gain = gains[i].coerceIn(-12f, 12f)
                }
                proc.setPreEqAllChannelsTo(eq)

                val gainDb = when {
                    state.volumePct < 100 -> -((100 - state.volumePct) / 50f) * 12f
                    state.volumePct > 100 -> ((state.volumePct - 100) / 50f) * 6f
                    else -> 0f
                }
                proc.setInputGainAllChannelsTo(gainDb)

                val limiter = if (state.limiterEnabled) {
                    DynamicsProcessing.Limiter(
                        true,
                        true,
                        0,
                        4.0f,
                        140.0f,
                        6.0f,
                        -4.5f,
                        0.0f
                    )
                } else {
                    DynamicsProcessing.Limiter(
                        true,
                        false,
                        0,
                        4.0f,
                        140.0f,
                        1.0f,
                        0.0f,
                        0.0f
                    )
                }
                proc.setLimiterAllChannelsTo(limiter)
                proc.enabled = true
                dpApplied = true
            }

            // 1b) Classic Hardware Equalizer Fallback (for OEM phones where DynamicsProcessing is unavailable)
            if (!dpApplied) {
                runCatching {
                    val eq = fallbackEq ?: return@runCatching
                    if (!shouldRun) {
                        eq.enabled = false
                        return@runCatching
                    }
                    val numBands = eq.numberOfBands.toInt().coerceAtLeast(0)
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    val b = (state.bass + roomWarmBass).coerceIn(-12f, 12f)
                    val m = state.mid.toFloat()
                    val t = (state.treble + roomAirTreble).coerceIn(-12f, 12f)

                    for (bandIdx in 0 until numBands) {
                        val centerHz = eq.getCenterFreq(bandIdx.toShort()) / 1000f
                        val db = when {
                            centerHz <= 250f -> b
                            centerHz <= 600f -> b * 0.55f + m * 0.45f
                            centerHz <= 2200f -> m
                            centerHz <= 5000f -> m * 0.35f + t * 0.65f
                            else -> t
                        }
                        val targetMb = (db * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
                        eq.setBandLevel(bandIdx.toShort(), targetMb)
                    }
                    eq.enabled = true
                }
            }

            // 2) LoudnessEnhancer (guaranteed volume boost when volume > 100%, especially if dp == null)
            runCatching {
                val le = loudness ?: return@runCatching
                if (!shouldRun || state.volumePct <= 100) {
                    le.setTargetGain(0)
                    le.enabled = false
                } else {
                    // Use full gain when DynamicsProcessing is absent, gentle boost supplement otherwise
                    val maxMb = if (dpApplied) 450f else 900f
                    val gainMb = (((state.volumePct - 100) / 50f) * maxMb).roundToInt().coerceIn(0, 1000)
                    le.setTargetGain(gainMb)
                    le.enabled = gainMb > 0
                }
            }

            // 3) True INSERT BassBoost punch when bass > 0
            runCatching {
                val bb = bassBoost ?: return@runCatching
                if (!shouldRun || state.bass <= 0) {
                    bb.enabled = false
                } else {
                    val strength = ((state.bass / 12f) * 850f).roundToInt().coerceIn(0, 950).toShort()
                    bb.setStrength(strength)
                    bb.enabled = true
                }
            }

            // 4) True INSERT 3D Spatial Virtualizer driven by Reverb / Konser / Slowed Reverb
            runCatching {
                val virt = virtualizer ?: return@runCatching
                if (!shouldRun || wet <= 1) {
                    virt.enabled = false
                } else {
                    val strength = ((wet / 85f) * 950f).roundToInt().coerceIn(120, 1000).toShort()
                    virt.setStrength(strength)
                    virt.enabled = true
                }
            }

            // 5) Bonus Reverb on dedicated player sessions where OEM HAL supports insert reverb
            if (sessionId > 0) {
                val reverbHandled = runCatching {
                    val rev = envReverb ?: return@runCatching false
                    if (!shouldRun || wet <= 1) {
                        rev.enabled = false
                        return@runCatching true
                    }
                    val ratio = wet / 85f
                    rev.roomLevel = (-2400 + (ratio * 2150f).roundToInt()).coerceIn(-3000, -150).toShort()
                    rev.roomHFLevel = (-1100 + (ratio * 500f).roundToInt()).coerceIn(-2000, -300).toShort()
                    rev.decayTime = (900 + (ratio * 2300f).roundToInt()).coerceIn(600, 3400)
                    rev.decayHFRatio = 650.toShort()
                    rev.reflectionsLevel = (-1800 + (ratio * 1500f).roundToInt()).coerceIn(-2500, 0).toShort()
                    rev.reverbLevel = (-1400 + (ratio * 1900f).roundToInt()).coerceIn(-2000, 600).toShort()
                    rev.diffusion = 900.toShort()
                    rev.density = 850.toShort()
                    rev.enabled = true
                    true
                }.getOrDefault(false)

                if (!reverbHandled) {
                    runCatching {
                        val pr = presetReverb ?: return@runCatching
                        if (!shouldRun || wet <= 1) {
                            pr.enabled = false
                        } else {
                            pr.preset = when {
                                wet >= 60 -> PresetReverb.PRESET_LARGEHALL
                                wet >= 35 -> PresetReverb.PRESET_MEDIUMHALL
                                wet >= 18 -> PresetReverb.PRESET_MEDIUMROOM
                                else -> PresetReverb.PRESET_SMALLROOM
                            }
                            pr.enabled = true
                        }
                    }
                }
            }
        }

        fun hasWorkingEffects(): Boolean =
            dp != null || fallbackEq != null || bassBoost != null || virtualizer != null || loudness != null

        fun activeModuleSummary(): String {
            val mods = ArrayList<String>()
            if (dp != null) mods.add("EQ5")
            else if (fallbackEq != null) mods.add("EQ")
            if (bassBoost != null) mods.add("Bass")
            if (virtualizer != null) mods.add("Ruang")
            if (loudness != null) mods.add("Boost")
            return if (mods.isEmpty()) "Browser Musik" else mods.joinToString("·")
        }

        fun release() {
            runCatching { dp?.release() }
            runCatching { fallbackEq?.release() }
            runCatching { loudness?.release() }
            runCatching { bassBoost?.release() }
            runCatching { virtualizer?.release() }
            runCatching { envReverb?.release() }
            runCatching { presetReverb?.release() }
            dp = null
            fallbackEq = null
            loudness = null
            bassBoost = null
            virtualizer = null
            envReverb = null
            presetReverb = null
        }
    }

    private var globalPipeline: SessionPipeline? = null
    private val playerPipelines = LinkedHashMap<Int, SessionPipeline>()
    private var lastState: FxState = FxState()
    private var active = false

    @Synchronized
    fun start(state: FxState) {
        active = true
        lastState = state
        if (globalPipeline == null) {
            globalPipeline = SessionPipeline(0)
        }
        applyAll()
    }

    @Synchronized
    fun applyState(state: FxState) {
        lastState = state
        if (!active) return
        if (globalPipeline == null) {
            globalPipeline = SessionPipeline(0)
        }
        applyAll()
    }

    @Synchronized
    fun onExternalSessionOpened(sessionId: Int) {
        if (sessionId <= 0 || !active) return
        // Only attach dedicated sessions if Global Mix session 0 is blocked by OEM ROM
        if (globalPipeline?.hasWorkingEffects() == true) return
        if (!playerPipelines.containsKey(sessionId)) {
            val p = SessionPipeline(sessionId)
            if (p.hasWorkingEffects()) {
                playerPipelines[sessionId] = p
            } else {
                p.release()
            }
        }
        applyAll()
    }

    @Synchronized
    fun onExternalSessionClosed(sessionId: Int) {
        if (sessionId <= 0) return
        playerPipelines.remove(sessionId)?.release()
        if (active) applyAll()
    }

    @Synchronized
    fun getActiveTargetLabel(): String {
        val g = globalPipeline
        val tempoChanged = lastState.enabled && !lastState.bypassed &&
            (abs(lastState.effectiveRate() - 1.0f) > 0.005f || !lastState.preservesPitch)
        val tempoNote = if (tempoChanged) " · Tempo/Slowed di Tab Browser" else ""
        return when {
            !active -> "Nonaktif"
            g?.hasWorkingEffects() == true -> "DSP Global (${g.activeModuleSummary()})$tempoNote"
            playerPipelines.isNotEmpty() -> "Sesi Musik (${playerPipelines.size})$tempoNote"
            else -> "Khusus Tab Browser Musik"
        }
    }

    @Synchronized
    fun stopAll() {
        active = false
        globalPipeline?.release()
        globalPipeline = null
        for (p in playerPipelines.values) {
            p.release()
        }
        playerPipelines.clear()
    }

    private fun applyAll() {
        val g = globalPipeline
        if (g != null && g.hasWorkingEffects()) {
            // Always process via Global Mix session 0 so Spotify, YouTube, TikTok & UraiNada Browser
            // all receive live EQ/Bass/Spatial/Volume without stale-session silence.
            g.apply(lastState, activeForOutput = true)
            for (p in playerPipelines.values) {
                p.apply(lastState, activeForOutput = false)
            }
        } else {
            g?.apply(lastState, activeForOutput = false)
            for (p in playerPipelines.values) {
                p.apply(lastState, activeForOutput = true)
            }
        }
    }
}
