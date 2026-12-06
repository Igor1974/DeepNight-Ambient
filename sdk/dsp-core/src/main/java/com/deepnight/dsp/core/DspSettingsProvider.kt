package com.deepnight.dsp.core

import android.content.Context
import android.content.SharedPreferences

/**
 * Провайдер настроек DSP.
 * Позволяет подключать разные источники настроек (SharedPreferences лаунчера или автономного DSP-приложения).
 */
interface DspSettingsProvider {
    fun isPro(context: Context): Boolean
    fun isAudioEffectEnabled(context: Context): Boolean
    fun isAudioNightMode(context: Context): Boolean
    fun getAudioPreset(context: Context): String
    fun getAudioCustomGains(context: Context): FloatArray
    fun getAudioLoudness(context: Context): Float
    fun getAudioBassBoost(context: Context): Int = 0
    fun getAudioVirtualizer(context: Context): Int = 0
    fun getAudioReverb(context: Context): Short = 0
    fun getAudioChannelBalance(context: Context): Float = 0f

    companion object {
        private var customInstance: DspSettingsProvider? = null

        fun setProvider(provider: DspSettingsProvider) {
            customInstance = provider
        }

        fun get(context: Context): DspSettingsProvider {
            return customInstance ?: DefaultSharedPreferencesProvider(context.applicationContext)
        }
    }
}

class DefaultSharedPreferencesProvider(context: Context) : DspSettingsProvider {
    private val prefs: SharedPreferences = context.getSharedPreferences("dsp_prefs", Context.MODE_PRIVATE)

    override fun isPro(context: Context): Boolean = prefs.getBoolean("is_pro", true)
    override fun isAudioEffectEnabled(context: Context): Boolean = prefs.getBoolean("audio_effect_enabled", true)
    override fun isAudioNightMode(context: Context): Boolean = prefs.getBoolean("audio_night_mode", false)
    override fun getAudioPreset(context: Context): String = prefs.getString("audio_preset", "Default") ?: "Default"

    override fun getAudioCustomGains(context: Context): FloatArray {
        val str = prefs.getString("custom_gains", null) ?: return FloatArray(11) { 0f }
        return try {
            str.split(",").map { it.trim().toFloat() }.toFloatArray().takeIf { it.size == 11 } ?: FloatArray(11) { 0f }
        } catch (_: Exception) {
            FloatArray(11) { 0f }
        }
    }

    override fun getAudioLoudness(context: Context): Float = prefs.getFloat("audio_loudness", 0f)
    override fun getAudioBassBoost(context: Context): Int = prefs.getInt("audio_bass_boost", 0)
    override fun getAudioVirtualizer(context: Context): Int = prefs.getInt("audio_virtualizer", 0)
    override fun getAudioReverb(context: Context): Short = prefs.getInt("audio_reverb", 0).toShort()
    override fun getAudioChannelBalance(context: Context): Float = prefs.getFloat("audio_balance", 0f)
}
