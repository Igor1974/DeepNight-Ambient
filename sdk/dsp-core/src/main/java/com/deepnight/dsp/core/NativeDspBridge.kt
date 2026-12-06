package com.deepnight.dsp.core

import android.util.Log

object NativeDspBridge {
    private const val TAG = "NativeDspBridge"
    private var isLoaded = false

    init {
        try {
            System.loadLibrary("dspcore")
            isLoaded = true
            Log.i(TAG, "DSP Core Native Library loaded successfully")
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "Failed to load dspcore native library, will use Kotlin fallback", e)
        }
    }

    fun isNativeLoaded(): Boolean = isLoaded

    fun isProActivated(): Boolean {
        if (!isLoaded) return false
        return isProActivatedNative()
    }

    fun verifyActivationKey(key: String): Boolean {
        if (!isLoaded) return false
        return verifyActivationKeyNative(key)
    }

    fun processPcmAudio(
        pcmBuffer: ShortArray,
        numFrames: Int,
        gains15: FloatArray,
        bassBoost: Float,
        loudness: Float,
        balance: Float
    ) {
        if (!isLoaded) return
        processPcmAudioNative(pcmBuffer, numFrames, gains15, bassBoost, loudness, balance)
    }

    external fun processFftNative(
        fft: ByteArray,
        lastSpectrum: FloatArray,
        output: FloatArray,
        logIndices: IntArray
    )

    external fun calculateAutoEqNative(
        spectrum: FloatArray,
        targetGains: FloatArray
    )

    external fun precomputeLogIndicesNative(
        indices: IntArray,
        bands: Int,
        n: Int
    )

    external fun calculateVisualizerBarsNative(
        spectrum: FloatArray,
        outBars: FloatArray,
        barCount: Int
    )

    external fun calculateLoudnessGainsNative(
        boost: Float,
        outGains: FloatArray
    )

    external fun calculatePresetGainsNative(
        presetId: Int,
        outGains: FloatArray
    )

    external fun calculateBassBoostGainsNative(
        strength: Int,
        outGains: FloatArray
    )

    external fun calculateVirtualizerGainsNative(
        strength: Int,
        outGains: FloatArray
    )

    external fun calculateChannelBalanceGainsNative(
        balance: Float,
        outLeftRight: FloatArray
    )

    external fun isProActivatedNative(): Boolean

    external fun verifyActivationKeyNative(key: String): Boolean

    external fun processPcmAudioNative(
        pcmBuffer: ShortArray,
        numFrames: Int,
        gains15: FloatArray,
        bassBoost: Float,
        loudness: Float,
        balance: Float
    )
}
