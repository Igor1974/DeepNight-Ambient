package com.deepnight.dsp.core

import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.util.Log

/**
 * Продвинутый 15-полосный звуковой процессор DeepNight.
 * Полностью задействует C++ нативную библиотеку (libdspcore.so) для всех расчетов.
 */
@Suppress("DEPRECATION")
class DeepNightDSP(private val sessionId: Int = 0) {

    private var engine: DynamicsProcessing? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var reverb: PresetReverb? = null

    private val channelCount = 2 // Stereo

    // 15-полосная сетка высокой точности (ISO 1/3-октавный диапазон)
    private val bandFrequencies = floatArrayOf(
        20f, 40f, 80f, 160f, 320f, 640f, 1200f, 2500f, 4000f, 6000f, 8000f, 10000f, 12000f, 14000f, 18000f
    )

    init {
        try {
            setupEngine()
        } catch (e: Exception) {
            Log.e("DeepNightDSP", "Ошибка инициализации DSP: ${e.message}")
        }
    }

    private fun setupEngine() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val builder = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    channelCount,
                    true, // Pre-EQ
                    bandFrequencies.size,
                    true, // MBC (Multi-band Compressor)
                    bandFrequencies.size,
                    true, // Post-EQ
                    bandFrequencies.size,
                    true  // Limiter
                )

                // Безопасное создание для сессии (если sessionId == 0, используем 0 приоритет)
                val effectSession = if (sessionId > 0) sessionId else 0
                engine = DynamicsProcessing(0, effectSession, builder.build())
                engine?.enabled = true
            } catch (e: Exception) {
                Log.e("DeepNightDSP", "Failed to create DynamicsProcessing engine: ${e.message}")
            }
        }

        applyDefaultSettings()
    }

    private fun applyDefaultSettings() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                for (i in 0 until channelCount) {
                    val limiter = DynamicsProcessing.Limiter(
                        true, true, i, 60f, 10f, 1.0f, -2.0f, 0f
                    )
                    engine?.setLimiterByChannelIndex(i, limiter)
                }
            } catch (e: Exception) {
                Log.e("DeepNightDSP", "Error applying default limiter: ${e.message}")
            }
        }
    }

    fun setNightMode(enabled: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                for (i in 0 until channelCount) {
                    val limiter = if (enabled) {
                        DynamicsProcessing.Limiter(true, true, i, 2f, 120f, 10f, -8f, 3f)
                    } else {
                        DynamicsProcessing.Limiter(true, true, i, 60f, 10f, 1.0f, -2.0f, 0f)
                    }
                    engine?.setLimiterByChannelIndex(i, limiter)
                }
            } catch (e: Exception) {
                Log.e("DeepNightDSP", "Hardware does not support DynamicsProcessing limiter adjustment: ${e.message}")
            }
        }
    }

    fun applyPreset(presetName: String) {
        if (presetName == "Custom") return

        val presetId = when (presetName) {
            "Movie" -> 0
            "Music" -> 1
            "Voice" -> 2
            "Night" -> 3
            "W-Shape" -> 4
            "M-Shape" -> 5
            else -> -1
        }

        val gains = FloatArray(bandFrequencies.size)
        if (presetId >= 0 && NativeDspBridge.isNativeLoaded()) {
            NativeDspBridge.calculatePresetGainsNative(presetId, gains)
        } else {
            val fallback = when (presetName) {
                "Movie" -> floatArrayOf(9f, 8f, 7f, 5f, 2f, 0f, 0f, 1f, 3f, 5f, 7f, 8f, 8f, 9f, 9f)
                "Music" -> floatArrayOf(7f, 6f, 4f, 2f, 1f, 0f, 0f, 1f, 2f, 4f, 6f, 7f, 8f, 8f, 8f)
                "Voice" -> floatArrayOf(-9f, -8f, -6f, -3f, 1f, 4f, 7f, 7f, 5f, 3f, 1f, -2f, -5f, -7f, -9f)
                "Night" -> floatArrayOf(5f, 4f, 3f, 1f, 0f, 0f, 0f, 1f, 2f, 3f, 4f, 5f, 5f, 5f, 5f)
                "W-Shape" -> floatArrayOf(9f, 7f, 4f, 0f, -3f, 2f, 5f, 6f, 4f, -2f, -3f, 2f, 5f, 8f, 9f)
                "M-Shape" -> floatArrayOf(-5f, -2f, 3f, 6f, 5f, 2f, 0f, 4f, 7f, 6f, 3f, 0f, -3f, -5f, -7f)
                else -> FloatArray(bandFrequencies.size)
            }
            System.arraycopy(fallback, 0, gains, 0, bandFrequencies.size)
        }

        setCustomGains(gains)
    }

    fun setCustomGains(gains: FloatArray) {
        if (gains.size == bandFrequencies.size) {
            gains.forEachIndexed { index, gain ->
                setPreEqBandGain(index, gain)
            }
        }
    }

    fun applyAutoEq(spectrum: FloatArray) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val targetGains = FloatArray(bandFrequencies.size)
                if (NativeDspBridge.isNativeLoaded()) {
                    NativeDspBridge.calculateAutoEqNative(spectrum, targetGains)
                } else {
                    calculateAutoEqKotlin(spectrum, targetGains)
                }

                targetGains.forEachIndexed { index, gain ->
                    setPostEqBandGain(index, gain)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun calculateAutoEqKotlin(spectrum: FloatArray, targetGains: FloatArray) {
        if (spectrum.size < 15) return
        val bands = spectrum.size
        var lowMean = 0f; var midMean = 0f; var highMean = 0f
        for (i in 0 until bands / 4) lowMean += spectrum[i]
        for (i in bands / 4 until bands * 3 / 4) midMean += spectrum[i]
        for (i in bands * 3 / 4 until bands) highMean += spectrum[i]

        lowMean /= (bands / 4f)
        midMean /= (bands / 2f)
        highMean /= (bands / 4f)

        val highDiff = midMean - highMean
        val highBoost = if (highDiff > 0.1f) (highDiff * 5.0f).coerceAtMost(10.0f) else 0.0f
        val lowReduction = if (lowMean > 1.2f) ((lowMean - 1.2f) * -4.0f).coerceAtLeast(-8.0f) else 0.0f

        for (i in 0 until 15) {
            targetGains[i] = when {
                i < 4 -> lowReduction
                i > 10 -> highBoost
                else -> 0f
            }
        }
    }

    fun setLoudness(boost: Float) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val masterGain = 4.5f + (boost * 3.5f)
                for (i in 0 until channelCount) {
                    engine?.setInputGainbyChannel(i, masterGain)
                }

                if (boost <= 0.01f) {
                    for (index in bandFrequencies.indices) {
                        setPostEqBandGain(index, 0f)
                    }
                    for (i in 0 until channelCount) {
                        for (bandIdx in bandFrequencies.indices) {
                            val mbcBand = DynamicsProcessing.MbcBand(false, bandFrequencies[bandIdx], 50f, 100f, 1.0f, -24f, 2f, -90f, 1.0f, 0f, 0f)
                            engine?.setMbcBandByChannelIndex(i, bandIdx, mbcBand)
                        }
                    }
                    return
                }

                val loudnessGains = FloatArray(bandFrequencies.size)
                if (NativeDspBridge.isNativeLoaded()) {
                    NativeDspBridge.calculateLoudnessGainsNative(boost, loudnessGains)
                } else {
                    loudnessGains[0] = boost * 8.5f
                    loudnessGains[1] = boost * 8.5f * 0.90f
                    loudnessGains[2] = boost * 8.5f * 0.70f
                    loudnessGains[3] = boost * 8.5f * 0.35f
                    loudnessGains[11] = boost * 6.0f * 0.35f
                    loudnessGains[12] = boost * 6.0f * 0.60f
                    loudnessGains[13] = boost * 6.0f * 0.85f
                    loudnessGains[14] = boost * 6.0f
                }

                loudnessGains.forEachIndexed { index, gain ->
                    setPostEqBandGain(index, gain)
                }

                for (i in 0 until channelCount) {
                    for (bandIdx in bandFrequencies.indices) {
                        val isBassBand = bandIdx < 4
                        val mbcBand = DynamicsProcessing.MbcBand(
                            isBassBand,
                            bandFrequencies[bandIdx],
                            if (isBassBand) 15f else 50f,
                            if (isBassBand) 120f else 100f,
                            if (isBassBand) 2.5f else 1.0f,
                            -24f,
                            2f,
                            -90f, 1.0f,
                            if (isBassBand) boost * 2.0f else 0f,
                            if (isBassBand) boost * 1.5f else 0f
                        )
                        engine?.setMbcBandByChannelIndex(i, bandIdx, mbcBand)
                    }
                }
            } catch (e: Exception) {
                Log.e("DeepNightDSP", "Ошибка применения Loudness: ${e.message}")
            }
        }
    }

    fun setBassBoostStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        try {
            if (bassBoost == null) {
                bassBoost = BassBoost(0, sessionId).apply { enabled = true }
            }
            bassBoost?.enabled = clamped > 0
            if (clamped > 0) {
                @Suppress("DEPRECATION")
                bassBoost?.setStrength(clamped.toShort())
            }
        } catch (e: Exception) {
            Log.e("DeepNightDSP", "BassBoost API error: ${e.message}")
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val gains = FloatArray(bandFrequencies.size)
                if (NativeDspBridge.isNativeLoaded()) {
                    NativeDspBridge.calculateBassBoostGainsNative(clamped, gains)
                } else {
                    val boostDb = (clamped / 1000f) * 10f
                    gains[0] = 9f + boostDb
                    gains[1] = 8f + boostDb * 0.9f
                    gains[2] = 7f + boostDb * 0.7f
                    gains[3] = 5f + boostDb * 0.4f
                }
                gains.forEachIndexed { index, gain ->
                    if (gain > 0f) setPreEqBandGain(index, gain)
                }
            } catch (_: Exception) {}
        }
    }

    fun setVirtualizerStrength(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        try {
            if (virtualizer == null) {
                virtualizer = Virtualizer(0, sessionId).apply { enabled = true }
            }
            virtualizer?.enabled = clamped > 0
            if (clamped > 0) {
                @Suppress("DEPRECATION")
                virtualizer?.setStrength(clamped.toShort())
            }
        } catch (e: Exception) {
            Log.e("DeepNightDSP", "Virtualizer API error: ${e.message}")
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val gains = FloatArray(bandFrequencies.size)
                if (NativeDspBridge.isNativeLoaded()) {
                    NativeDspBridge.calculateVirtualizerGainsNative(clamped, gains)
                } else {
                    val boostDb = (clamped / 1000f) * 8f
                    gains[10] = boostDb * 0.4f
                    gains[11] = boostDb * 0.6f
                    gains[12] = boostDb * 0.8f
                    gains[13] = boostDb * 0.9f
                    gains[14] = boostDb
                }
                gains.forEachIndexed { index, gain ->
                    if (gain > 0f) setPostEqBandGain(index, gain)
                }
            } catch (_: Exception) {}
        }
    }

    fun setReverbPreset(preset: Short) {
        try {
            if (reverb == null) {
                reverb = PresetReverb(0, sessionId).apply { enabled = true }
            }
            reverb?.preset = preset
        } catch (e: Exception) {
            Log.e("DeepNightDSP", "Reverb error: ${e.message}")
        }
    }

    fun setChannelBalance(balance: Float) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val leftRight = FloatArray(2)
                if (NativeDspBridge.isNativeLoaded()) {
                    NativeDspBridge.calculateChannelBalanceGainsNative(balance, leftRight)
                } else {
                    val clamped = balance.coerceIn(-1.0f, 1.0f)
                    leftRight[0] = (1.0f - clamped.coerceAtLeast(0f)) * 4.5f
                    leftRight[1] = (1.0f + clamped.coerceAtMost(0f)) * 4.5f
                }
                engine?.setInputGainbyChannel(0, leftRight[0])
                engine?.setInputGainbyChannel(1, leftRight[1])
            } catch (e: Exception) {
                Log.e("DeepNightDSP", "Channel balance error: ${e.message}")
            }
        }
    }

    private fun setPreEqBandGain(bandIndex: Int, gain: Float) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val band = DynamicsProcessing.EqBand(true, bandFrequencies[bandIndex], gain)
                for (i in 0 until channelCount) {
                    engine?.setPreEqBandByChannelIndex(i, bandIndex, band)
                }
            } catch (_: Exception) {}
        }
    }

    private fun setPostEqBandGain(bandIndex: Int, gain: Float) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                val band = DynamicsProcessing.EqBand(true, bandFrequencies[bandIndex], gain)
                for (i in 0 until channelCount) {
                    engine?.setPostEqBandByChannelIndex(i, bandIndex, band)
                }
            } catch (_: Exception) {}
        }
    }

    fun setEnabled(enabled: Boolean) {
        try {
            engine?.enabled = enabled
            bassBoost?.enabled = enabled
            virtualizer?.enabled = enabled
            reverb?.enabled = enabled
        } catch (_: Exception) {}
    }

    fun release() {
        try {
            bassBoost?.enabled = false
            bassBoost?.release()
        } catch (_: Exception) {}
        bassBoost = null

        try {
            virtualizer?.enabled = false
            virtualizer?.release()
        } catch (_: Exception) {}
        virtualizer = null

        try {
            reverb?.enabled = false
            reverb?.release()
        } catch (_: Exception) {}
        reverb = null

        try {
            engine?.enabled = false
            engine?.release()
        } catch (_: Exception) {}
        engine = null
    }
}