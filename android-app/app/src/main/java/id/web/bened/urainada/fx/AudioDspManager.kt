package id.web.bened.urainada.fx

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.PresetReverb
import kotlin.math.roundToInt

/**
 * Native Android 9+ Studio Audio DSP Engine:
 * - Uses DynamicsProcessing (5-band smooth EQ + Studio Limiter + Input Gain)
 * - Pairs with BassBoost + EnvironmentalReverb (with safe PresetReverb fallback)
 * - Supports both Global Mix (session 0) and dedicated player sessions (Spotify, YouTube, YT Music)
 *   announced via ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION without ever double-processing.
 */
object AudioDspManager {
    private val BAND_CUTOFFS_HZ = floatArrayOf(80f, 180f, 1000f, 3800f, 10000f)

    private class SessionPipeline(val sessionId: Int) {
        var dp: DynamicsProcessing? = null
        var bassBoost: BassBoost? = null
        var envReverb: EnvironmentalReverb? = null
        var presetReverb: PresetReverb? = null

        init {
            dp = runCatching {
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
                DynamicsProcessing(0, sessionId, cfg)
            }.getOrNull()

            bassBoost = runCatching { BassBoost(0, sessionId) }.getOrNull()

            envReverb = runCatching { EnvironmentalReverb(0, sessionId) }.getOrNull()
            if (envReverb == null) {
                presetReverb = runCatching { PresetReverb(0, sessionId) }.getOrNull()
            }
        }

        fun apply(state: FxState, activeForOutput: Boolean) {
            val shouldRun = activeForOutput && state.enabled && !state.bypassed

            // 1) DynamicsProcessing: 5-band smooth EQ + Limiter + Input Gain
            runCatching {
                val proc = dp ?: return@runCatching
                if (!shouldRun) {
                    proc.enabled = false
                    return@runCatching
                }

                val eq = DynamicsProcessing.Eq(true, true, 5)
                val b = state.bass.toFloat()
                val m = state.mid.toFloat()
                val t = state.treble.toFloat()
                // Smooth perceptual interpolation across 5 bands from Bass (120Hz), Mid (1kHz), Treble (8kHz)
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

                // Map 50%..150% volume slider to -12 dB .. +6 dB pre-gain safely protected by Limiter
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
            }

            // 2) Complementary BassBoost sub-harmonic punch when bass > 0
            runCatching {
                val bb = bassBoost ?: return@runCatching
                if (!shouldRun || state.bass <= 0) {
                    bb.enabled = false
                } else {
                    val strength = ((state.bass / 12f) * 650f).roundToInt().coerceIn(0, 800).toShort()
                    bb.setStrength(strength)
                    bb.enabled = true
                }
            }

            // 3) Warm Concert / Hall Reverb (EnvironmentalReverb or PresetReverb fallback)
            val wet = state.reverbWet.coerceIn(0, 85)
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

        fun hasWorkingEffects(): Boolean = dp != null || bassBoost != null || envReverb != null || presetReverb != null

        fun release() {
            runCatching { dp?.release() }
            runCatching { bassBoost?.release() }
            runCatching { envReverb?.release() }
            runCatching { presetReverb?.release() }
            dp = null
            bassBoost = null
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
        return when {
            !active -> "Nonaktif"
            playerPipelines.isNotEmpty() -> "Sesi Musik (${playerPipelines.size}) + Global"
            globalPipeline?.hasWorkingEffects() == true -> "Audio Global HP"
            else -> "Browser Musik"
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
        // Attach to dedicated player sessions (Spotify/YT) when present; keep global session 0
        // active when none are open so we never double-process a player stream.
        val hasDedicated = playerPipelines.isNotEmpty()
        globalPipeline?.apply(lastState, activeForOutput = !hasDedicated)
        for (p in playerPipelines.values) {
            p.apply(lastState, activeForOutput = true)
        }
    }
}
