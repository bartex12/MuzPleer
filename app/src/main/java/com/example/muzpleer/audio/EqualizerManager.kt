package com.example.muzpleer.audio

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import androidx.core.content.edit
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Эквалайзер звука на системных эффектах Android (Equalizer, BassBoost, Virtualizer).
 * Один на всё приложение: эффекты привязаны к аудиосессии общего ExoPlayer, поэтому работают
 * и при закрытом экране. Настройки хранятся в SharedPreferences и применяются при каждом
 * создании сессии.
 */
class EqualizerManager(context: Context, private val player: ExoPlayer) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private var eq: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null

    /** Характеристики эквалайзера устройства; считываем один раз при создании эффекта. */
    var bandCount = 0; private set
    var minLevel = -1500; private set      // в милибелах (1/100 дБ)
    var maxLevel = 1500; private set
    var centerFreqsHz: List<Int> = emptyList(); private set
    var presetNames: List<String> = emptyList(); private set
    var bassSupported = false; private set
    var virtualizerSupported = false; private set

    val available: Boolean get() = eq != null

    var enabled: Boolean = prefs.getBoolean(KEY_ENABLED, false); private set
    /** Номер системного пресета или -1, если полосы настроены вручную. */
    var preset: Int = prefs.getInt(KEY_PRESET, -1); private set
    var bass: Int = prefs.getInt(KEY_BASS, 0); private set            // 0..1000
    var virtualizerStrength: Int = prefs.getInt(KEY_VIRT, 0); private set  // 0..1000
    private var levels: IntArray = parseLevels(prefs.getString(KEY_LEVELS, null))

    init {
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                attach(audioSessionId)
            }
        })
        attach(player.audioSessionId)
    }

    private fun parseLevels(s: String?): IntArray =
        s?.split(',')?.mapNotNull { it.toIntOrNull() }?.toIntArray() ?: IntArray(0)

    private fun attach(sessionId: Int) {
        release()
        if (sessionId == 0) return
        try {
            val e = Equalizer(0, sessionId)
            eq = e
            bandCount = e.numberOfBands.toInt()
            minLevel = e.bandLevelRange[0].toInt()
            maxLevel = e.bandLevelRange[1].toInt()
            centerFreqsHz = (0 until bandCount).map { e.getCenterFreq(it.toShort()) / 1000 }
            presetNames = (0 until e.numberOfPresets).map { e.getPresetName(it.toShort()) }
        } catch (t: Throwable) {
            eq = null
        }
        try {
            bassBoost = BassBoost(0, sessionId).also { bassSupported = it.strengthSupported }
        } catch (t: Throwable) {
            bassBoost = null; bassSupported = false
        }
        try {
            virtualizer = Virtualizer(0, sessionId).also { virtualizerSupported = it.strengthSupported }
        } catch (t: Throwable) {
            virtualizer = null; virtualizerSupported = false
        }
        applyAll()
    }

    private fun release() {
        try { eq?.release() } catch (_: Throwable) {}
        try { bassBoost?.release() } catch (_: Throwable) {}
        try { virtualizer?.release() } catch (_: Throwable) {}
        eq = null; bassBoost = null; virtualizer = null
    }

    //всё сохранённое - на эффекты
    private fun applyAll() {
        try {
            val e = eq
            if (e != null) {
                if (preset in 0 until presetNames.size) e.usePreset(preset.toShort())
                else if (levels.size == bandCount) {
                    for (i in 0 until bandCount) e.setBandLevel(i.toShort(), levels[i].coerceIn(minLevel, maxLevel).toShort())
                }
                e.enabled = enabled
                levels = currentLevels()
            }
            bassBoost?.let {
                if (bassSupported) it.setStrength(bass.toShort())
                it.enabled = enabled && bass > 0
            }
            virtualizer?.let {
                if (virtualizerSupported) it.setStrength(virtualizerStrength.toShort())
                it.enabled = enabled && virtualizerStrength > 0
            }
        } catch (_: Throwable) {
        }
    }

    /** Текущие уровни полос в милидецибелах. */
    fun currentLevels(): IntArray {
        val e = eq ?: return levels
        return try {
            IntArray(bandCount) { e.getBandLevel(it.toShort()).toInt() }
        } catch (_: Throwable) { levels }
    }

    private fun save() = prefs.edit {
        putBoolean(KEY_ENABLED, enabled)
        putInt(KEY_PRESET, preset)
        putInt(KEY_BASS, bass)
        putInt(KEY_VIRT, virtualizerStrength)
        putString(KEY_LEVELS, levels.joinToString(","))
    }

    fun setEnabled(on: Boolean) {
        enabled = on
        applyAll()
        save()
    }

    fun setPreset(index: Int) {
        preset = index
        applyAll()
        levels = currentLevels()
        save()
    }

    fun setBandLevel(band: Int, level: Int) {
        preset = -1
        if (levels.size != bandCount) levels = currentLevels()
        levels[band] = level.coerceIn(minLevel, maxLevel)
        try { eq?.setBandLevel(band.toShort(), levels[band].toShort()) } catch (_: Throwable) {}
        save()
    }

    fun setBass(strength: Int) {
        bass = strength.coerceIn(0, 1000)
        applyAll()
        save()
    }

    fun setVirtualizer(strength: Int) {
        virtualizerStrength = strength.coerceIn(0, 1000)
        applyAll()
        save()
    }

    /** Все полосы в ноль, бас и объём выключены. */
    fun reset() {
        preset = -1
        levels = IntArray(bandCount)
        bass = 0
        virtualizerStrength = 0
        applyAll()
        save()
    }

    private companion object {
        const val PREFS = "equalizer"
        const val KEY_ENABLED = "enabled"
        const val KEY_PRESET = "preset"
        const val KEY_BASS = "bass"
        const val KEY_VIRT = "virtualizer"
        const val KEY_LEVELS = "levels"
    }
}
