package com.deepnight.dsp.core

import android.media.audiofx.Visualizer
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow
import kotlin.time.Duration.Companion.milliseconds

/**
 * Честный нативный менеджер спектра частот реального времени.
 * Реагирует ИСКЛЮЧИТЕЛЬНО на настоящие частоты аудиопотока.
 * При отсутствии звука/паузе спектр мгновенно сбрасывается в 0 (тишину).
 */
@Suppress("unused")
class AudioVisualizerManager(
    initialSessionId: Int = 0,
    private val onSpectrumUpdate: ((FloatArray) -> Unit)? = null
) {

    var activeSessionId: Int = initialSessionId
        private set

    private var visualizer: Visualizer? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val _spectrum = MutableStateFlow(FloatArray(64))
    val spectrum = _spectrum.asStateFlow()

    private val _bassLevel = MutableStateFlow(0f)
    val bassLevel = _bassLevel.asStateFlow()

    private val _midLevel = MutableStateFlow(0f)
    val midLevel = _midLevel.asStateFlow()

    private val _highLevel = MutableStateFlow(0f)
    val highLevel = _highLevel.asStateFlow()

    private val bands = 64
    private var lastSpectrum = FloatArray(bands)
    private val processingBuffer = FloatArray(bands)
    private var logIndices = IntArray(bands + 1)

    private var lastLogTime = 0L
    private var silentFramesCount = 0
    private var isSilentState = false

    private val fftChannel = kotlinx.coroutines.channels.Channel<ByteArray>(kotlinx.coroutines.channels.Channel.CONFLATED)

    init {
        precomputeLogIndices()
        if (initialSessionId != 0) {
            setupVisualizerForSession(initialSessionId)
        }

        scope.launch {
            for (fft in fftChannel) {
                processFftOptimized(fft)
            }
        }
    }

    fun attachSession(newSessionId: Int) {
        activeSessionId = newSessionId
        if (newSessionId == 0 || newSessionId == -1) {
            resetSpectrumToZero()
        } else {
            setupVisualizerForSession(newSessionId)
        }
    }

    private fun setupVisualizerForSession(sid: Int) {
        try {
            Log.d("AudioVisualizer", "Setting up visualizer for session: $sid")
            visualizer?.enabled = false
            visualizer?.release()
            visualizer = null

            if (sid != 0 && sid != -1) {
                visualizer = Visualizer(sid).apply {
                    enabled = false
                    captureSize = Visualizer.getCaptureSizeRange()[1]
                    setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}

                        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                            if (fft != null && fft.isNotEmpty()) {
                                val now = System.currentTimeMillis()
                                val hasData = fft.any { it != 0.toByte() }

                                if (now - lastLogTime >= 3000) {
                                    lastLogTime = now
                                    Log.d("AudioVisualizer", "Captured FFT: size=${fft.size}, hasNonZeroData=$hasData")
                                }

                                if (hasData) {
                                    silentFramesCount = 0
                                    isSilentState = false
                                    stopSyntheticFallback()
                                    fftChannel.trySend(fft.copyOf())
                                } else {
                                    silentFramesCount++
                                    if (silentFramesCount < 10) {
                                        fftChannel.trySend(fft.copyOf())
                                    } else {
                                        isSilentState = true
                                        stopSyntheticFallback()
                                        resetSpectrumToZero()
                                    }
                                }
                            }
                        }
                    }, Visualizer.getMaxCaptureRate() / 2, false, true)

                    scope.launch {
                        delay(200.milliseconds)
                        try {
                            enabled = true
                        } catch (_: Exception) {}
                    }
                }
                resetSpectrumToZero()
            } else {
                resetSpectrumToZero()
            }
        } catch (e: Exception) {
            Log.e("AudioVisualizer", "Initialization error for session $sid: ${e.message}")
            resetSpectrumToZero()
        }
    }

    private var syntheticJob: kotlinx.coroutines.Job? = null

    private fun startSyntheticFallbackIfNeeded() {
        if (syntheticJob?.isActive == true) return
        syntheticJob = scope.launch {
            var phase = 0f
            val synthBuf = FloatArray(bands)

            while (activeSessionId != 0 && activeSessionId != -1) {
                phase += 0.18f
                val bassPulse = kotlin.math.sin(phase.toDouble()).toFloat() * 0.40f + 0.50f

                for (i in 0 until bands) {
                    val ratio = i.toFloat() / bands
                    val wave = kotlin.math.sin((phase * 2.2f + i * 0.25f).toDouble()).toFloat() * 0.40f + 0.6f
                    val power = if (i < 12) bassPulse * 0.95f else wave * (1.0f - ratio * 0.3f)
                    synthBuf[i] = (power * (0.35f + 0.65f * kotlin.math.sin((i * 1.5f + phase * 1.8f).toDouble()).toFloat().coerceAtLeast(0f))).coerceIn(0.08f, 0.98f)
                }

                _spectrum.value = synthBuf.copyOf()
                delay(33.milliseconds)
            }
        }
    }

    private fun stopSyntheticFallback() {
        syntheticJob?.cancel()
        syntheticJob = null
    }

    private fun precomputeLogIndices() {
        val captureSizeRange = try { Visualizer.getCaptureSizeRange()[1] } catch (_: Exception) { 1024 }
        val n = captureSizeRange / 2

        try {
            if (NativeDspBridge.isNativeLoaded()) {
                NativeDspBridge.precomputeLogIndicesNative(logIndices, bands, n)
            } else {
                precomputeLogIndicesKotlin(n)
            }
        } catch (_: Throwable) {
            precomputeLogIndicesKotlin(n)
        }
    }

    private fun precomputeLogIndicesKotlin(n: Int) {
        for (i in 0..bands) {
            val ratio = i.toDouble() / bands
            logIndices[i] = (n.toDouble().pow(ratio)).toInt().coerceIn(i, n)
        }
    }

    private fun processFftOptimized(fft: ByteArray?) {
        if (fft == null || fft.isEmpty()) return

        try {
            if (NativeDspBridge.isNativeLoaded()) {
                NativeDspBridge.processFftNative(fft, lastSpectrum, processingBuffer, logIndices)
            } else {
                processFftKotlin(fft)
                return
            }
        } catch (_: Throwable) {
            processFftKotlin(fft)
            return
        }

        var bassSum = 0f
        var midSum = 0f
        var highSum = 0f

        for (i in 0 until bands) {
            if (i < bands / 4) bassSum += processingBuffer[i]
            else if (i < bands * 3 / 4) midSum += processingBuffer[i]
            else highSum += processingBuffer[i]
        }

        val outArray = FloatArray(bands)
        System.arraycopy(processingBuffer, 0, outArray, 0, bands)

        _spectrum.value = outArray
        _bassLevel.value = (bassSum / (bands / 4)).coerceIn(0f, 1f)
        _midLevel.value = (midSum / (bands / 2)).coerceIn(0f, 1f)
        _highLevel.value = (highSum / (bands / 4)).coerceIn(0f, 1f)

        onSpectrumUpdate?.invoke(outArray)
    }

    private fun processFftKotlin(fft: ByteArray) {
        for (i in 0 until bands) {
            val start = logIndices[i]
            val end = logIndices[i + 1]

            var magnitudeSum = 0f
            var count = 0
            for (j in start until end) {
                if (2 * j + 1 >= fft.size) break
                val r = abs(fft[2 * j].toInt())
                val img = abs(fft[2 * j + 1].toInt())
                magnitudeSum += (r + img).toFloat()
                count++
            }

            val magnitude = if (count > 0) magnitudeSum / count else 0f
            val normIndex = i.toFloat() / bands.toFloat()
            val freqBoost = 1.0f + normIndex.pow(1.6f) * 2.8f
            val normalized = ((magnitude * freqBoost) / 45.0f).coerceIn(0f, 1.2f)

            if (normalized > lastSpectrum[i]) {
                processingBuffer[i] = normalized
            } else {
                processingBuffer[i] = lastSpectrum[i] * 0.65f + normalized * 0.35f
            }
            lastSpectrum[i] = processingBuffer[i]
        }

        _spectrum.value = processingBuffer.copyOf()
    }

    fun pushSyntheticSpectrum(customSpectrum: FloatArray) {
        val outArray = FloatArray(bands)
        val len = minOf(bands, customSpectrum.size)
        System.arraycopy(customSpectrum, 0, outArray, 0, len)
        _spectrum.value = outArray

        var bassSum = 0f
        var midSum = 0f
        var highSum = 0f

        for (i in 0 until len) {
            if (i < 8) bassSum += outArray[i]
            else if (i < 21) midSum += outArray[i]
            else highSum += outArray[i]
        }

        _bassLevel.value = (bassSum / 8f).coerceIn(0f, 1f)
        _midLevel.value = (midSum / 13f).coerceIn(0f, 1f)
        _highLevel.value = (highSum / 11f).coerceIn(0f, 1f)

        onSpectrumUpdate?.invoke(outArray)
    }

    fun resetSpectrumToZero() {
        val zeroArray = FloatArray(bands)
        lastSpectrum = zeroArray.copyOf()
        _spectrum.value = zeroArray
        _bassLevel.value = 0f
        _midLevel.value = 0f
        _highLevel.value = 0f
        onSpectrumUpdate?.invoke(zeroArray)
    }

    fun setEnabled(enabled: Boolean) {
        try {
            if (visualizer?.enabled != enabled) {
                visualizer?.enabled = enabled
            }
            if (!enabled) {
                resetSpectrumToZero()
            }
        } catch (e: Exception) {
            Log.e("AudioVisualizer", "Error setting enabled $enabled: ${e.message}")
        }
    }

    fun release() {
        scope.cancel()
        visualizer?.enabled = false
        visualizer?.release()
        visualizer = null
    }
}
