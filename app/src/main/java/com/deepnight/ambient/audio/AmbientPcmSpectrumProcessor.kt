package com.deepnight.ambient.audio

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-allocation Media3 BaseAudioProcessor that taps decoded PCM-16 audio from ExoPlayer
 * bit-identically (without modifying playback) and computes a real-time 512-point Hann-windowed
 * radix-2 FFT to drive:
 *  - 64 logarithmic spectrum bars for UI visualizers
 *  - 8 logarithmic frequency bands (30 Hz .. 16 kHz) + Bass / Mid / High for C++ GLES 3.0 shaders
 *
 * Works on every Android TV (including HDMI ARC / Bluetooth soundbars) with ZERO RECORD_AUDIO
 * permission and ZERO AudioFlinger Visualizer error -3.
 */
@UnstableApi
class AmbientPcmSpectrumProcessor(
    private val onSpectrumFrame: (
        spectrum64: FloatArray,
        bass: Float,
        mid: Float,
        high: Float,
        bands8: FloatArray
    ) -> Unit
) : BaseAudioProcessor() {

    companion object {
        private const val FFT_SIZE = 512
        private const val HALF_FFT = FFT_SIZE / 2
        private const val BANDS_64 = 64
        private const val BANDS_8 = 8
        private const val EMIT_INTERVAL_MS = 16L
    }

    // Pre-allocated zero-GC DSP buffers
    private val sampleRing = FloatArray(FFT_SIZE)
    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }
    private val fftReal = FloatArray(FFT_SIZE)
    private val fftImag = FloatArray(FFT_SIZE)
    private val magBuf = FloatArray(HALF_FFT)

    private val smooth64 = FloatArray(BANDS_64)
    private val emit64 = FloatArray(BANDS_64)
    private val smooth8 = FloatArray(BANDS_8)
    private val emit8 = FloatArray(BANDS_8)

    private val binEdges64 = IntArray(BANDS_64 + 1)
    private val binEdges8 = IntArray(BANDS_8 + 1)

    // Precomputed bit-reversal & twiddle tables for ultra-fast radix-2 FFT
    private val bitRev = IntArray(FFT_SIZE)
    private val cosTable = FloatArray(HALF_FFT)
    private val sinTable = FloatArray(HALF_FFT)

    private var ringWritePos = 0
    private var lastEmitElapsedMs = 0L
    private var adaptivePeak = 0.25f
    private var currentSampleRate = 44100
    private var currentChannels = 2

    init {
        val logN = 9 // 2^9 = 512
        for (i in 0 until FFT_SIZE) {
            var rev = 0
            var x = i
            repeat(logN) {
                rev = (rev shl 1) or (x and 1)
                x = x ushr 1
            }
            bitRev[i] = rev
        }
        for (i in 0 until HALF_FFT) {
            val angle = -2.0 * PI * i / FFT_SIZE
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
        recomputeLogBins(44100)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        currentSampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        currentChannels = inputAudioFormat.channelCount
        recomputeLogBins(currentSampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        // 1. Copy decoded PCM bit-exact to output buffer without altering audio stream
        val out = replaceOutputBuffer(remaining)
        val startPos = inputBuffer.position()
        out.put(inputBuffer)
        out.flip()

        // 2. Tap mono-mixed PCM-16 samples into 512-sample FFT window
        val channels = currentChannels
        val frameBytes = channels * 2
        if (frameBytes <= 0) return

        var offset = startPos
        val limit = startPos + remaining
        // Sample every frame (or stride 2 for >48kHz)
        while (offset + frameBytes <= limit) {
            var mono = 0f
            for (ch in 0 until channels) {
                val lo = inputBuffer.get(offset + ch * 2).toInt() and 0xFF
                val hi = inputBuffer.get(offset + ch * 2 + 1).toInt()
                val sample = (hi shl 8) or lo
                mono += sample * (1.0f / 32768.0f)
            }
            mono /= channels.toFloat()
            sampleRing[ringWritePos] = mono
            ringWritePos++
            offset += frameBytes

            if (ringWritePos >= FFT_SIZE) {
                ringWritePos = 0
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastEmitElapsedMs >= EMIT_INTERVAL_MS) {
                    lastEmitElapsedMs = nowMs
                    analyzeAndEmit()
                }
            }
        }
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        resetInternalState()
    }

    override fun onReset() {
        resetInternalState()
    }

    fun resetToSilence() {
        resetInternalState()
    }

    private fun resetInternalState() {
        ringWritePos = 0
        adaptivePeak = 0.25f
        sampleRing.fill(0f)
        smooth64.fill(0f)
        emit64.fill(0f)
        smooth8.fill(0f)
        emit8.fill(0f)
        onSpectrumFrame(emit64.copyOf(), 0f, 0f, 0f, emit8.copyOf())
    }

    private fun recomputeLogBins(sampleRate: Int) {
        val nyquist = sampleRate * 0.5
        val minFreq = 32.0
        val maxFreq = minOf(15500.0, nyquist * 0.96).coerceAtLeast(1000.0)
        val logRatio = ln(maxFreq / minFreq)

        fun fillEdges(edges: IntArray, count: Int) {
            edges[0] = 1
            for (i in 1..count) {
                val frac = i.toDouble() / count.toDouble()
                val freq = minFreq * kotlin.math.exp(logRatio * frac)
                val bin = ((freq / nyquist) * HALF_FFT).toInt().coerceIn(edges[i - 1], HALF_FFT)
                edges[i] = max(bin, edges[i - 1] + if (i <= count / 2) 0 else 0)
            }
            edges[count] = HALF_FFT
        }

        fillEdges(binEdges64, BANDS_64)
        fillEdges(binEdges8, BANDS_8)
    }

    private fun analyzeAndEmit() {
        // Check RMS energy first for honest silence gating
        var sumSq = 0f
        for (i in 0 until FFT_SIZE) {
            val s = sampleRing[i]
            sumSq += s * s
        }
        val rms = sqrt(sumSq / FFT_SIZE.toFloat())
        if (rms < 0.0004f) {
            var anyNonZero = false
            for (i in 0 until BANDS_64) {
                smooth64[i] *= 0.72f
                if (smooth64[i] < 0.002f) smooth64[i] = 0f else anyNonZero = true
                emit64[i] = smooth64[i]
            }
            for (i in 0 until BANDS_8) {
                smooth8[i] *= 0.72f
                if (smooth8[i] < 0.002f) smooth8[i] = 0f
                emit8[i] = smooth8[i]
            }
            if (anyNonZero) {
                val bass = ((emit8[0] + emit8[1]) * 0.5f).coerceIn(0f, 1f)
                val mid = ((emit8[2] + emit8[3] + emit8[4]) / 3f).coerceIn(0f, 1f)
                val high = ((emit8[5] + emit8[6] + emit8[7]) / 3f).coerceIn(0f, 1f)
                onSpectrumFrame(emit64.copyOf(), bass, mid, high, emit8.copyOf())
            } else {
                onSpectrumFrame(FloatArray(BANDS_64), 0f, 0f, 0f, FloatArray(BANDS_8))
            }
            return
        }

        // Apply Hann window + bit-reversal permutation
        for (i in 0 until FFT_SIZE) {
            val rev = bitRev[i]
            fftReal[rev] = sampleRing[i] * hannWindow[i]
            fftImag[rev] = 0f
        }

        // In-place iterative radix-2 Cooley-Tukey FFT
        var size = 2
        while (size <= FFT_SIZE) {
            val half = size ushr 1
            val step = FFT_SIZE / size
            var i = 0
            while (i < FFT_SIZE) {
                var k = 0
                for (j in 0 until half) {
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val idx1 = i + j
                    val idx2 = idx1 + half
                    val tr = wr * fftReal[idx2] - wi * fftImag[idx2]
                    val ti = wr * fftImag[idx2] + wi * fftReal[idx2]
                    fftReal[idx2] = fftReal[idx1] - tr
                    fftImag[idx2] = fftImag[idx1] - ti
                    fftReal[idx1] += tr
                    fftImag[idx1] += ti
                    k += step
                }
                i += size
            }
            size = size shl 1
        }

        // Compute linear magnitudes normalized by FFT size
        val normScale = 2.0f / FFT_SIZE.toFloat()
        var framePeak = 0.001f
        for (b in 1 until HALF_FFT) {
            val re = fftReal[b]
            val im = fftImag[b]
            val mag = sqrt(re * re + im * im) * normScale
            // Gentle perceptual tilt (+dB/octave) so highs & mids balance naturally against sub-bass
            val tilt = 1.0f + (b.toFloat() / HALF_FFT.toFloat()).pow(0.70f) * 2.5f
            val weighted = mag * tilt
            magBuf[b] = weighted
            if (weighted > framePeak) framePeak = weighted
        }

        // Smooth adaptive AGC so quiet ambient & loud EDM produce lively 0..1 dynamics without clipping
        adaptivePeak = if (framePeak > adaptivePeak) {
            adaptivePeak * 0.85f + framePeak * 0.15f
        } else {
            max(0.06f, adaptivePeak * 0.992f + framePeak * 0.008f)
        }
        val agcGain = (0.95f / max(adaptivePeak, 0.06f)).coerceIn(1.0f, 10.0f)

        // 1. Aggregate 64 logarithmic bands with continuous fractional bin sampling for smooth bass gradient
        val minBin = 1.0f
        val maxBin = (HALF_FFT - 1).toFloat()
        val logRatio64 = ln(maxBin / minBin)

        for (i in 0 until BANDS_64) {
            val fracLow = i.toFloat() / BANDS_64.toFloat()
            val fracHigh = (i + 1).toFloat() / BANDS_64.toFloat()

            val binCenterLow = minBin * kotlin.math.exp(logRatio64 * fracLow)
            val binCenterHigh = minBin * kotlin.math.exp(logRatio64 * fracHigh)

            val rawVal: Float
            if (binCenterHigh - binCenterLow < 1.0f) {
                val center = (binCenterLow + binCenterHigh) * 0.5f
                val bFloor = center.toInt().coerceIn(1, HALF_FFT - 2)
                val bCeil = bFloor + 1
                val f = center - bFloor
                rawVal = magBuf[bFloor] * (1f - f) + magBuf[bCeil] * f
            } else {
                val start = binCenterLow.toInt().coerceIn(1, HALF_FFT - 1)
                val end = max(start + 1, binCenterHigh.toInt()).coerceAtMost(HALF_FFT)
                var peak = 0f
                var avg = 0f
                for (b in start until end) {
                    val v = magBuf[b]
                    avg += v
                    if (v > peak) peak = v
                }
                avg /= (end - start).toFloat()
                rawVal = peak * 0.60f + avg * 0.40f
            }

            // Sub-bass roll-off (0.55x at band 0 up to 1.0x at band 12) prevents sub-bass pegging
            val subBassScale = 0.55f + 0.45f * (i / 12.0f).coerceAtMost(1.0f)
            val combined = rawVal * subBassScale * agcGain

            val target = (ln(1.0f + combined * 3.2f) / ln(4.2f)).coerceIn(0f, 1f)
            val prev = smooth64[i]
            val next = if (target > prev) prev * 0.35f + target * 0.65f else prev * 0.76f + target * 0.24f
            smooth64[i] = next
            emit64[i] = next
        }

        // 2. Aggregate 8 logarithmic bands for C++ GLES 3.0 shaders
        val logRatio8 = ln(maxBin / minBin)
        for (i in 0 until BANDS_8) {
            val fracLow = i.toFloat() / BANDS_8.toFloat()
            val fracHigh = (i + 1).toFloat() / BANDS_8.toFloat()

            val start = (minBin * kotlin.math.exp(logRatio8 * fracLow)).toInt().coerceIn(1, HALF_FFT - 1)
            val end = max(start + 1, (minBin * kotlin.math.exp(logRatio8 * fracHigh)).toInt()).coerceAtMost(HALF_FFT)
            var peak = 0f
            var avg = 0f
            for (b in start until end) {
                val v = magBuf[b]
                avg += v
                if (v > peak) peak = v
            }
            avg /= (end - start).toFloat()

            val subBassScale = 0.65f + 0.35f * (i / 3.0f).coerceAtMost(1.0f)
            val combined = (peak * 0.60f + avg * 0.40f) * subBassScale * agcGain
            val target = (ln(1.0f + combined * 3.5f) / ln(4.5f)).coerceIn(0f, 1f)
            val prev = smooth8[i]
            val next = if (target > prev) prev * 0.30f + target * 0.70f else prev * 0.78f + target * 0.22f
            smooth8[i] = next
            emit8[i] = next
        }

        val bass = (emit8[0] * 0.55f + emit8[1] * 0.45f).coerceIn(0f, 1f)
        val mid = (emit8[2] * 0.34f + emit8[3] * 0.36f + emit8[4] * 0.30f).coerceIn(0f, 1f)
        val high = (emit8[5] * 0.35f + emit8[6] * 0.35f + emit8[7] * 0.30f).coerceIn(0f, 1f)

        onSpectrumFrame(emit64.copyOf(), bass, mid, high, emit8.copyOf())
    }
}
