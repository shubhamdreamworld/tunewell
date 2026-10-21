package app.tunewell

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class ThemeMode { System, Light, Dark, Black }

data class SettingsState(
    /** Files shorter than this are hidden (ringtones, notification sounds). */
    val minDurationSec: Int = 10,
    /** Show voice recordings, WhatsApp voice notes, podcasts and audiobooks too. */
    val includeVoice: Boolean = true,
    val blockedFolders: Set<String> = emptySet(),
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    /** ARGB seed used when dynamic colour is off. */
    val accent: Long = 0xFF6D4AFF,
    val replayGain: Boolean = true,
    val replayGainPreampDb: Float = 0f,
    val skipSilence: Boolean = false,
    val resumeOnHeadset: Boolean = true,
    val rememberLongPositions: Boolean = true,
    val gapless: Boolean = true,
    val eqEnabled: Boolean = false,
    val eqPreset: String = "Flat",
    /** Millibels per band, matched by index to the device equalizer's bands. */
    val eqBands: List<Int> = emptyList(),
    val bassBoost: Int = 0,     // 0..1000
    val virtualizer: Int = 0,   // 0..1000
    val onlineLyrics: Boolean = false,
    val keepScreenOnLyrics: Boolean = false,
    val showBatteryTip: Boolean = true,
    // ---- look & feel (Settings → Appearance) ----
    val uiPreset: String = "Expressive",
    /** Now Playing background: Gradient, Blur, Vinyl. */
    val playerStyle: String = "Gradient",
    /** Corner radius for artwork, 0 = square (Auxio-style) up to 32. */
    val artCorner: Int = 24,
    val albumGrid: Boolean = true,
    val gridColumns: Int = 2,
    /** Floating card or docked bar. */
    val miniStyle: String = "Floating",
    val startTab: String = "Home",
    val textScale: Float = 1f,
    val morphingPlayButton: Boolean = true,
    val showHomeCarousels: Boolean = true,
    /** Frosted translucent panels over a colourful backdrop (iOS 26-style "Liquid Glass"). */
    val liquidGlass: Boolean = false,
    val downloadWifiOnly: Boolean = false,
)

/** One-tap looks; each sets several Appearance options at once. */
object UiPresets {
    val names = listOf("Liquid Glass", "Expressive", "Classic", "Minimal", "Vinyl")

    fun apply(name: String, s: SettingsState): SettingsState = when (name) {
        "Liquid Glass" -> s.copy(uiPreset = name, liquidGlass = true, playerStyle = "Blur", artCorner = 28, albumGrid = true, gridColumns = 2, miniStyle = "Floating", morphingPlayButton = true, showHomeCarousels = true)
        "Classic" -> s.copy(uiPreset = name, liquidGlass = false, playerStyle = "Blur", artCorner = 12, albumGrid = true, gridColumns = 2, miniStyle = "Docked", morphingPlayButton = false, showHomeCarousels = true)
        "Minimal" -> s.copy(uiPreset = name, liquidGlass = false, playerStyle = "Gradient", artCorner = 0, albumGrid = false, miniStyle = "Docked", morphingPlayButton = false, showHomeCarousels = false, startTab = "Library")
        "Vinyl" -> s.copy(uiPreset = name, liquidGlass = false, playerStyle = "Vinyl", artCorner = 32, albumGrid = true, gridColumns = 3, miniStyle = "Floating", morphingPlayButton = true, showHomeCarousels = true)
        else -> s.copy(uiPreset = "Expressive", liquidGlass = false, playerStyle = "Gradient", artCorner = 24, albumGrid = true, gridColumns = 2, miniStyle = "Floating", morphingPlayButton = true, showHomeCarousels = true)
    }
}

/** One settings object for the whole process; the service and the UI share it. */
class Settings private constructor(private val prefs: SharedPreferences) {

    private val _state = MutableStateFlow(read())
    val state: StateFlow<SettingsState> = _state.asStateFlow()
    val value get() = _state.value

    fun update(block: (SettingsState) -> SettingsState) {
        val next = block(_state.value)
        _state.value = next
        write(next)
    }

    private fun read(): SettingsState = with(prefs) {
        val d = SettingsState()
        SettingsState(
            minDurationSec = getInt("minDurationSec", d.minDurationSec),
            includeVoice = getBoolean("includeVoice", d.includeVoice),
            blockedFolders = getStringSet("blockedFolders", emptySet())!!.toSet(),
            theme = runCatching { ThemeMode.valueOf(getString("theme", d.theme.name)!!) }.getOrDefault(d.theme),
            dynamicColor = getBoolean("dynamicColor", d.dynamicColor),
            accent = getLong("accent", d.accent),
            replayGain = getBoolean("replayGain", d.replayGain),
            replayGainPreampDb = getFloat("replayGainPreampDb", d.replayGainPreampDb),
            skipSilence = getBoolean("skipSilence", d.skipSilence),
            resumeOnHeadset = getBoolean("resumeOnHeadset", d.resumeOnHeadset),
            rememberLongPositions = getBoolean("rememberLongPositions", d.rememberLongPositions),
            gapless = getBoolean("gapless", d.gapless),
            eqEnabled = getBoolean("eqEnabled", d.eqEnabled),
            eqPreset = getString("eqPreset", d.eqPreset)!!,
            eqBands = getString("eqBands", "")!!.split(',').mapNotNull { it.toIntOrNull() },
            bassBoost = getInt("bassBoost", d.bassBoost),
            virtualizer = getInt("virtualizer", d.virtualizer),
            onlineLyrics = getBoolean("onlineLyrics", d.onlineLyrics),
            keepScreenOnLyrics = getBoolean("keepScreenOnLyrics", d.keepScreenOnLyrics),
            showBatteryTip = getBoolean("showBatteryTip", d.showBatteryTip),
            uiPreset = getString("uiPreset", d.uiPreset)!!,
            playerStyle = getString("playerStyle", d.playerStyle)!!,
            artCorner = getInt("artCorner", d.artCorner),
            albumGrid = getBoolean("albumGrid", d.albumGrid),
            gridColumns = getInt("gridColumns", d.gridColumns),
            miniStyle = getString("miniStyle", d.miniStyle)!!,
            startTab = getString("startTab", d.startTab)!!,
            textScale = getFloat("textScale", d.textScale),
            morphingPlayButton = getBoolean("morphingPlayButton", d.morphingPlayButton),
            showHomeCarousels = getBoolean("showHomeCarousels", d.showHomeCarousels),
            liquidGlass = getBoolean("liquidGlass", d.liquidGlass),
            downloadWifiOnly = getBoolean("downloadWifiOnly", d.downloadWifiOnly),
        )
    }

    private fun write(s: SettingsState) = prefs.edit {
        putInt("minDurationSec", s.minDurationSec)
        putBoolean("includeVoice", s.includeVoice)
        putStringSet("blockedFolders", s.blockedFolders)
        putString("theme", s.theme.name)
        putBoolean("dynamicColor", s.dynamicColor)
        putLong("accent", s.accent)
        putBoolean("replayGain", s.replayGain)
        putFloat("replayGainPreampDb", s.replayGainPreampDb)
        putBoolean("skipSilence", s.skipSilence)
        putBoolean("resumeOnHeadset", s.resumeOnHeadset)
        putBoolean("rememberLongPositions", s.rememberLongPositions)
        putBoolean("gapless", s.gapless)
        putBoolean("eqEnabled", s.eqEnabled)
        putString("eqPreset", s.eqPreset)
        putString("eqBands", s.eqBands.joinToString(","))
        putInt("bassBoost", s.bassBoost)
        putInt("virtualizer", s.virtualizer)
        putBoolean("onlineLyrics", s.onlineLyrics)
        putBoolean("keepScreenOnLyrics", s.keepScreenOnLyrics)
        putBoolean("showBatteryTip", s.showBatteryTip)
        putString("uiPreset", s.uiPreset)
        putString("playerStyle", s.playerStyle)
        putInt("artCorner", s.artCorner)
        putBoolean("albumGrid", s.albumGrid)
        putInt("gridColumns", s.gridColumns)
        putString("miniStyle", s.miniStyle)
        putString("startTab", s.startTab)
        putFloat("textScale", s.textScale)
        putBoolean("morphingPlayButton", s.morphingPlayButton)
        putBoolean("showHomeCarousels", s.showHomeCarousels)
        putBoolean("liquidGlass", s.liquidGlass)
        putBoolean("downloadWifiOnly", s.downloadWifiOnly)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        prefs.all.forEach { (k, v) ->
            when (v) {
                is Set<*> -> put(k, org.json.JSONArray(v.toList()))
                else -> put(k, v)
            }
        }
    }

    fun fromJson(json: JSONObject) {
        prefs.edit {
            json.keys().forEach { k ->
                when (val v = json.get(k)) {
                    is org.json.JSONArray -> putStringSet(k, (0 until v.length()).map { v.getString(it) }.toSet())
                    is Boolean -> putBoolean(k, v)
                    is Int -> if (k == "accent") putLong(k, v.toLong()) else putInt(k, v)
                    is Long -> putLong(k, v)
                    is Double -> putFloat(k, v.toFloat())
                    is String -> putString(k, v)
                }
            }
        }
        _state.value = read()
    }

    companion object {
        @Volatile private var instance: Settings? = null
        fun get(context: Context): Settings = instance ?: synchronized(this) {
            instance ?: Settings(context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)).also { instance = it }
        }
    }
}
