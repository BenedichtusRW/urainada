package id.web.bened.urainada.fx

import android.content.Context
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class PaletteTheme(
    val id: String,
    val accentColor: Int,
    val accentTextColor: Int,
    val accentSoftColor: Int
) {
    GOLD(
        id = "gold",
        accentColor = Color.parseColor("#D97706"),
        accentTextColor = Color.parseColor("#FBBF24"),
        accentSoftColor = Color.parseColor("#28F59E0B")
    ),
    INDIGO(
        id = "indigo",
        accentColor = Color.parseColor("#4F46E5"),
        accentTextColor = Color.parseColor("#818CF8"),
        accentSoftColor = Color.parseColor("#28818CF8")
    ),
    TEAL(
        id = "teal",
        accentColor = Color.parseColor("#0D9488"),
        accentTextColor = Color.parseColor("#2DD4BF"),
        accentSoftColor = Color.parseColor("#262DD4BF")
    );

    companion object {
        fun fromId(raw: String?): PaletteTheme =
            entries.firstOrNull { it.id == raw } ?: GOLD
    }
}

enum class NetworkBypassMode(val id: String, val label: String) {
    OFF("off", "Mati"),
    ANTI_BLOCK("anti_block", "Anti-Blokir"),
    CUSTOM_PROXY("custom_proxy", "Proxy Kustom");

    companion object {
        fun fromId(raw: String?): NetworkBypassMode =
            entries.firstOrNull { it.id == raw } ?: OFF
    }
}

data class FxState(
    val enabled: Boolean = false,
    val bypassed: Boolean = false,
    val speed: Float = 1.0f,          // 0.50 .. 1.50 (WebView music browser)
    val pitch: Float = 0.0f,          // -6.0 .. +6.0 semitones
    val preservesPitch: Boolean = true,
    val bass: Int = 0,                // -12 .. +12 dB
    val mid: Int = 0,                 // -12 .. +12 dB
    val treble: Int = 0,              // -12 .. +12 dB
    val reverbWet: Int = 0,           // 0 .. 85 %
    val limiterEnabled: Boolean = true,
    val volumePct: Int = 100,         // 50 .. 150 %
    val palette: PaletteTheme = PaletteTheme.GOLD,
    val desktopMode: Boolean = false,
    val landscapeMode: Boolean = false,
    val backgroundPlay: Boolean = true,
    val quickSearchNotif: Boolean = true,
    val adBlockEnabled: Boolean = true,
    val searchInSiteMode: Boolean = false,
    val floatingHintShown: Boolean = false,
    val downloadLocation: String = "Download/UraiNada",
    val networkMode: NetworkBypassMode = NetworkBypassMode.OFF,
    val customProxyUrl: String = ""
) {
    fun effectiveRate(): Float {
        if (!enabled || bypassed) return 1.0f
        val raw = if (preservesPitch) {
            speed
        } else {
            speed * 2.0.pow(pitch / 12.0).toFloat()
        }
        return raw.coerceIn(0.45f, 1.90f)
    }

    fun effectivePitchSemitones(): Float {
        if (!enabled || bypassed || preservesPitch) return 0f
        val rate = effectiveRate().toDouble()
        return ((12.0 * (ln(rate) / ln(2.0))) * 10.0).roundToInt() / 10f
    }

    fun hasAnyFx(): Boolean {
        return abs(speed - 1.0f) > 0.005f ||
            abs(pitch) > 0.05f ||
            !preservesPitch ||
            bass != 0 ||
            mid != 0 ||
            treble != 0 ||
            reverbWet > 0 ||
            volumePct != 100
    }
}

data class FxPreset(
    val id: String,
    val label: String,
    val speed: Float,
    val pitch: Float,
    val preservesPitch: Boolean,
    val bass: Int,
    val mid: Int,
    val treble: Int,
    val reverbWet: Int,
    val limiterEnabled: Boolean
)

data class EqPreset(
    val name: String,
    val bass: Int,
    val mid: Int,
    val treble: Int
)

object FxCatalog {
    val FX_PRESETS = listOf(
        FxPreset("normal", "Normal", 1.0f, 0f, true, 0, 0, 0, 0, true),
        FxPreset("slowed_reverb", "Slowed Reverb", 0.86f, 0f, false, 4, 0, -1, 55, true),
        FxPreset("nightcore", "Nightcore", 1.20f, 0f, false, 1, 1, 3, 12, true),
        FxPreset("bass_boost", "Bass Boost", 1.0f, 0f, true, 11, -1, 2, 10, true),
        FxPreset("lofi", "Lo-Fi", 0.93f, 0f, false, 5, 2, -8, 38, true),
        FxPreset("concert", "Konser", 1.0f, 0f, true, 5, 1, 2, 72, true)
    )

    val EQ_PRESETS = listOf(
        EqPreset("Netral", 0, 0, 0),
        EqPreset("Bass Kuat", 7, -1, 2),
        EqPreset("Vokal Jernih", -2, 5, 4),
        EqPreset("Hangat", 5, 1, 4),
        EqPreset("Radio", -6, 4, -7)
    )

    fun matchesFxPreset(state: FxState, p: FxPreset): Boolean {
        return abs(state.speed - p.speed) < 0.005f &&
            abs(state.pitch - p.pitch) < 0.05f &&
            state.preservesPitch == p.preservesPitch &&
            state.bass == p.bass &&
            state.mid == p.mid &&
            state.treble == p.treble &&
            abs(state.reverbWet - p.reverbWet) <= 2
    }

    /**
     * Smart vibe prediction so Preset Cepat & Equalizer can highlight simultaneously
     * and nudging Tempo/Reverb/Bass/Mid/Treble keeps the closest matching preset highlighted.
     */
    fun predictActiveFxPresetId(state: FxState): String {
        if (!state.enabled || !state.hasAnyFx()) return "normal"
        // Exact match takes top priority
        for (p in FX_PRESETS) {
            if (p.id != "normal" && matchesFxPreset(state, p)) return p.id
        }
        val speed = state.speed
        val reverb = state.reverbWet
        val bass = state.bass
        val treble = state.treble
        return when {
            speed in 0.89f..0.96f && treble <= -4 -> "lofi"
            speed <= 0.94f -> "slowed_reverb"
            speed >= 1.08f -> "nightcore"
            reverb >= 36 -> "concert"
            bass >= 5 -> "bass_boost"
            treble <= -5 && bass >= 2 -> "lofi"
            reverb >= 18 -> "concert"
            else -> ""
        }
    }

    /**
     * Smart nearest-EQ classifier: returns (presetName, isExactMatch).
     * Allows Slowed Reverb + Vokal Jernih to light up together and preserves the nearest
     * EQ character highlight when sliders are nudged manually.
     */
    fun predictActiveEqPreset(state: FxState): Pair<String?, Boolean> {
        if (state.bass == 0 && state.mid == 0 && state.treble == 0) {
            return Pair("Netral", true)
        }
        var best: EqPreset? = null
        var bestDist = Double.MAX_VALUE
        for (p in EQ_PRESETS) {
            if (p.name == "Netral") continue
            val db = (state.bass - p.bass).toDouble()
            val dm = (state.mid - p.mid).toDouble()
            val dt = (state.treble - p.treble).toDouble()
            val dist = sqrt(db * db + dm * dm + dt * dt)
            if (dist < bestDist) {
                bestDist = dist
                best = p
            }
        }
        if (best == null) return Pair(null, false)
        if (bestDist < 0.01) return Pair(best.name, true)
        return if (bestDist <= 6.5) Pair(best.name, false) else Pair(null, false)
    }
}

object FxRepository {
    private const val PREFS_NAME = "urainada_fx_android_v1"

    @Volatile
    private var initialized = false

    @Volatile
    private var currentState = FxState()

    private val listeners = LinkedHashSet<(FxState) -> Unit>()

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val loaded = FxState(
            enabled = prefs.getBoolean("enabled", false),
            bypassed = false,
            speed = prefs.getFloat("speed", 1.0f).coerceIn(0.5f, 1.5f),
            pitch = prefs.getFloat("pitch", 0f).coerceIn(-6f, 6f),
            preservesPitch = prefs.getBoolean("preservesPitch", true),
            bass = prefs.getInt("bass", 0).coerceIn(-12, 12),
            mid = prefs.getInt("mid", 0).coerceIn(-12, 12),
            treble = prefs.getInt("treble", 0).coerceIn(-12, 12),
            reverbWet = prefs.getInt("reverbWet", 0).coerceIn(0, 85),
            limiterEnabled = prefs.getBoolean("limiterEnabled", true),
            volumePct = prefs.getInt("volumePct", 100).coerceIn(50, 150),
            palette = PaletteTheme.fromId(prefs.getString("palette", "gold")),
            desktopMode = prefs.getBoolean("desktopMode", false),
            landscapeMode = prefs.getBoolean("landscapeMode", false),
            backgroundPlay = prefs.getBoolean("backgroundPlay", true),
            quickSearchNotif = prefs.getBoolean("quickSearchNotif", true),
            adBlockEnabled = prefs.getBoolean("adBlockEnabled", true),
            searchInSiteMode = prefs.getBoolean("searchInSiteMode", false),
            floatingHintShown = prefs.getBoolean("floatingHintShown", false),
            downloadLocation = prefs.getString("downloadLocation", "Download/UraiNada") ?: "Download/UraiNada",
            networkMode = NetworkBypassMode.fromId(prefs.getString("networkMode", "off")),
            customProxyUrl = prefs.getString("customProxyUrl", "") ?: ""
        )
        currentState = if (loaded.enabled && !loaded.hasAnyFx()) {
            loaded.copy(enabled = false, bypassed = false)
        } else {
            loaded
        }
        initialized = true
    }

    fun getState(): FxState = currentState

    @Synchronized
    fun update(context: Context, transform: (FxState) -> FxState) {
        init(context)
        val next = transform(currentState)
        if (next == currentState) return
        currentState = next
        persist(context, next)
        val snapshot = listeners.toList()
        for (cb in snapshot) {
            cb(next)
        }
    }

    @Synchronized
    fun addListener(listener: (FxState) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (FxState) -> Unit) {
        listeners.remove(listener)
    }

    private fun persist(context: Context, s: FxState) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("enabled", s.enabled)
            .putFloat("speed", s.speed)
            .putFloat("pitch", s.pitch)
            .putBoolean("preservesPitch", s.preservesPitch)
            .putInt("bass", s.bass)
            .putInt("mid", s.mid)
            .putInt("treble", s.treble)
            .putInt("reverbWet", s.reverbWet)
            .putBoolean("limiterEnabled", s.limiterEnabled)
            .putInt("volumePct", s.volumePct)
            .putString("palette", s.palette.id)
            .putBoolean("desktopMode", s.desktopMode)
            .putBoolean("landscapeMode", s.landscapeMode)
            .putBoolean("backgroundPlay", s.backgroundPlay)
            .putBoolean("quickSearchNotif", s.quickSearchNotif)
            .putBoolean("adBlockEnabled", s.adBlockEnabled)
            .putBoolean("searchInSiteMode", s.searchInSiteMode)
            .putBoolean("floatingHintShown", s.floatingHintShown)
            .putString("downloadLocation", s.downloadLocation)
            .putString("networkMode", s.networkMode.id)
            .putString("customProxyUrl", s.customProxyUrl)
            .apply()
    }
}
