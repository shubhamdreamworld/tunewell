package app.tunewell

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import kotlin.math.roundToInt

/**
 * Platform audio effects on the player's session: equalizer, bass boost, virtualizer, and
 * a loudness enhancer used for positive ReplayGain. Every call is guarded because some
 * phones ship without (or with broken) effect implementations.
 */
class AudioEffects(private val context: Context, val sessionId: Int) {

    private val eq = runCatching { Equalizer(0, sessionId) }.getOrNull()
    private val bass = runCatching { BassBoost(0, sessionId) }.getOrNull()
    private val virt = runCatching { Virtualizer(0, sessionId) }.getOrNull()
    private val loud = runCatching { LoudnessEnhancer(sessionId) }.getOrNull()

    val info: EqInfo? = eq?.let { e ->
        runCatching {
            val bands = e.numberOfBands.toInt()
            val range = e.bandLevelRange
            val presets = buildList {
                add(EqPreset("Flat", List(bands) { 0 }))
                for (p in 0 until e.numberOfPresets) {
                    e.usePreset(p.toShort())
                    val name = e.getPresetName(p.toShort())
                    if (name.equals("Normal", true) || name.equals("Flat", true)) continue
                    add(EqPreset(name, List(bands) { b -> e.getBandLevel(b.toShort()).toInt() }))
                }
                // A couple of shapes people ask for that most devices lack.
                if (bands == 5) {
                    add(EqPreset("Bass boost", listOf(600, 400, 0, 0, 0)))
                    add(EqPreset("Vocal / podcast", listOf(-300, 0, 400, 300, -100)))
                    add(EqPreset("Treble", listOf(0, 0, 0, 300, 600)))
                }
            }
            EqInfo(
                bandFreqsHz = List(bands) { b -> e.getCenterFreq(b.toShort()) / 1000 },
                minLevel = range[0].toInt(),
                maxLevel = range[1].toInt(),
                presets = presets,
                hasBass = bass?.strengthSupported == true,
                hasVirtualizer = virt?.strengthSupported == true,
            )
        }.getOrNull()
    }

    fun apply(s: SettingsState) {
        runCatching {
            eq?.enabled = s.eqEnabled
            if (s.eqEnabled && eq != null) {
                val n = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                for (b in 0 until n) {
                    val level = s.eqBands.getOrElse(b) { 0 }.coerceIn(range[0].toInt(), range[1].toInt())
                    eq.setBandLevel(b.toShort(), level.toShort())
                }
            }
        }
        runCatching {
            bass?.enabled = s.eqEnabled && s.bassBoost > 0
            if (s.bassBoost > 0) bass?.setStrength(s.bassBoost.toShort())
        }
        runCatching {
            virt?.enabled = s.eqEnabled && s.virtualizer > 0
            if (s.virtualizer > 0) virt?.setStrength(s.virtualizer.toShort())
        }
    }

    /** Positive gain only; cuts are done with the player volume. */
    fun setBoostDb(db: Float) {
        runCatching {
            val mB = (db * 100).roundToInt().coerceIn(0, 1200)
            loud?.setTargetGain(mB)
            loud?.enabled = mB > 0
        }
    }

    /** Lets system / third-party equalizers (Wavelet, Dolby, etc.) attach to our session. */
    fun announce(open: Boolean) {
        val action = if (open) AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION else AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION
        context.sendBroadcast(
            Intent(action)
                .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC),
        )
    }

    fun release() {
        announce(false)
        listOf(eq, bass, virt, loud).forEach { runCatching { it?.release() } }
    }
}
