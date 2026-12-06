package com.deepnight.ambient.nativecore

import android.util.Log

/**
 * JNI Bridge to DeepNight Ambient C++20 Native Core (`libdnambient.so`):
 *  - OpenGL ES 3.0 Multi-Pass HDR Renderer (Bloom, Dual-Kawase Live Glass Blur, ACES Tone Mapping)
 *  - 3D GPU Instanced Weather & Particle Engine (Snow, Rain, Storm+Lightning, Fog, Starfall, Sparks)
 *  - Zero-GC C++20 Real-Time Stereo Soundscape Synthesizer
 */
object NativeAmbientEngine {
    private const val TAG = "NativeAmbientEngine"

    var isLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("dnambient")
            isLoaded = true
            Log.i(TAG, "libdnambient.so (C++20 GLES 3.0 + DSP Core) loaded successfully")
        } catch (e: UnsatisfiedLinkError) {
            Log.e(TAG, "Failed to load libdnambient.so: ${e.message}")
        }
    }

    @JvmStatic external fun nativeOnSurfaceCreated()
    @JvmStatic external fun nativeOnSurfaceChanged(width: Int, height: Int)
    @JvmStatic external fun nativeOnDrawFrame()
    @JvmStatic external fun nativeSetScene(sceneId: Int)
    @JvmStatic external fun nativeSetWeatherFx(weatherFxId: Int)
    @JvmStatic external fun nativeSetDeckBlur(blurAmount: Float)
    @JvmStatic external fun nativeSetAudioSpectrum(
        bass: Float,
        mid: Float,
        high: Float,
        b0: Float,
        b1: Float,
        b2: Float,
        b3: Float,
        b4: Float,
        b5: Float,
        b6: Float,
        b7: Float
    )

    @JvmStatic external fun nativeSetSoundscapeLevel(channel: Int, level: Float)
    @JvmStatic external fun nativeSetSoundscapeMasterGain(gain: Float)
    @JvmStatic external fun nativeSetSoundscapePaused(paused: Boolean)
    @JvmStatic external fun nativeStopAllSoundscapes()
    @JvmStatic external fun nativeRenderSoundscapePcm(
        outBuffer: ShortArray,
        numFrames: Int,
        sampleRate: Int
    ): Boolean
}
