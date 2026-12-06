package com.deepnight.ambient.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import com.deepnight.ambient.data.SoundscapeChannel
import com.deepnight.ambient.nativecore.NativeAmbientEngine
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native C++20 Stereo Soundscape Synthesizer driven via AudioTrack + libdnambient.so.
 * Zero GC allocations in audio thread; lightning & fire crackle impulses feed directly
 * into the C++ OpenGL ES 3.0 shader engine!
 */
class SoundscapeMixer {
    companion object {
        private const val TAG = "SoundscapeMixer"
        private const val SAMPLE_RATE = 24_000
        private const val FRAMES_PER_BUFFER = 1024
    }

    private val activeTargetLevels = FloatArray(SoundscapeChannel.entries.size)

    @Volatile
    private var isPaused: Boolean = false

    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    fun setChannelLevel(channel: SoundscapeChannel, level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        activeTargetLevels[channel.ordinal] = clamped
        if (NativeAmbientEngine.isLoaded) {
            NativeAmbientEngine.nativeSetSoundscapeLevel(channel.ordinal, clamped)
        }
        if (clamped > 0.005f && !isPaused) {
            ensureRunning()
        }
    }

    fun setLevels(levels: Map<SoundscapeChannel, Float>) {
        var anyActive = false
        for (ch in SoundscapeChannel.entries) {
            val v = (levels[ch] ?: 0f).coerceIn(0f, 1f)
            activeTargetLevels[ch.ordinal] = v
            if (NativeAmbientEngine.isLoaded) {
                NativeAmbientEngine.nativeSetSoundscapeLevel(ch.ordinal, v)
            }
            if (v > 0.005f) anyActive = true
        }
        if (anyActive && !isPaused) {
            ensureRunning()
        }
    }

    fun setMasterFadeGain(gain: Float) {
        if (NativeAmbientEngine.isLoaded) {
            NativeAmbientEngine.nativeSetSoundscapeMasterGain(gain.coerceIn(0f, 1f))
        }
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused
        if (NativeAmbientEngine.isLoaded) {
            NativeAmbientEngine.nativeSetSoundscapePaused(paused)
        }
        if (!paused && hasActiveChannel()) {
            ensureRunning()
        }
    }

    fun stopAll() {
        activeTargetLevels.fill(0f)
        if (NativeAmbientEngine.isLoaded) {
            NativeAmbientEngine.nativeStopAllSoundscapes()
        }
    }

    fun release() {
        running.set(false)
        workerThread?.interrupt()
        workerThread = null
    }

    private fun hasActiveChannel(): Boolean {
        for (v in activeTargetLevels) {
            if (v > 0.005f) return true
        }
        return false
    }

    @Synchronized
    private fun ensureRunning() {
        if (running.get() || !NativeAmbientEngine.isLoaded) return
        running.set(true)
        workerThread = Thread({ renderLoop() }, "DeepNight-CppSoundscape").apply {
            isDaemon = true
            start()
        }
    }

    private fun renderLoop() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Throwable) {}

        val minBufBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAMES_PER_BUFFER * 4)

        val audioTrack = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(minBufBytes * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack init error: ${e.message}")
            running.set(false)
            return
        }

        val pcmBuffer = ShortArray(FRAMES_PER_BUFFER * 2)
        var idleBlocks = 0

        try {
            audioTrack.play()
            while (running.get()) {
                val active = NativeAmbientEngine.nativeRenderSoundscapePcm(
                    pcmBuffer,
                    FRAMES_PER_BUFFER,
                    SAMPLE_RATE
                )
                if (!active) {
                    idleBlocks++
                    if (idleBlocks > 24) break
                } else {
                    idleBlocks = 0
                }
                audioTrack.write(pcmBuffer, 0, pcmBuffer.size)
            }
        } catch (_: InterruptedException) {
            // Expected on shutdown
        } catch (e: Exception) {
            Log.e(TAG, "C++ Soundscape loop error: ${e.message}")
        } finally {
            try {
                audioTrack.pause()
                audioTrack.flush()
                audioTrack.release()
            } catch (_: Exception) {}
            running.set(false)
        }
    }
}
