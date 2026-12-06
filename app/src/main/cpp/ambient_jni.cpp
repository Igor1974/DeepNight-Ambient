#include <jni.h>
#include "ambient_gl_engine.h"
#include "ambient_soundscape_dsp.h"

using namespace deepnight::ambient;

extern "C" {

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeOnSurfaceCreated(JNIEnv*, jclass) {
    globalGlEngine().onSurfaceCreated();
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeOnSurfaceChanged(
    JNIEnv*, jclass, jint width, jint height
) {
    globalGlEngine().onSurfaceChanged(width, height);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeOnDrawFrame(JNIEnv*, jclass) {
    globalGlEngine().onDrawFrame();
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeSetScene(JNIEnv*, jclass, jint sceneId) {
    globalGlEngine().setScene(sceneId);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeSetWeatherFx(JNIEnv*, jclass, jint weatherFxId) {
    globalGlEngine().setWeatherFx(weatherFxId);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeSetDeckBlur(JNIEnv*, jclass, jfloat blurAmount) {
    globalGlEngine().setDeckBlurTarget(blurAmount);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeSetAudioSpectrum(
    JNIEnv*, jclass,
    jfloat bass, jfloat mid, jfloat high,
    jfloat b0, jfloat b1, jfloat b2, jfloat b3,
    jfloat b4, jfloat b5, jfloat b6, jfloat b7
) {
    globalGlEngine().setAudioSpectrum(bass, mid, high, b0, b1, b2, b3, b4, b5, b6, b7);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeSetSoundscapeLevel(
    JNIEnv*, jclass, jint channel, jfloat level
) {
    globalSoundscapeDsp().setChannelLevel(channel, level);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeSetSoundscapeMasterGain(
    JNIEnv*, jclass, jfloat gain
) {
    globalSoundscapeDsp().setMasterGain(gain);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeSetSoundscapePaused(
    JNIEnv*, jclass, jboolean paused
) {
    globalSoundscapeDsp().setPaused(paused == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeStopAllSoundscapes(JNIEnv*, jclass) {
    globalSoundscapeDsp().stopAll();
}

JNIEXPORT jboolean JNICALL
Java_com_deepnight_ambient_nativecore_NativeAmbientEngine_nativeRenderSoundscapePcm(
    JNIEnv* env, jclass, jshortArray outBuffer, jint numFrames, jint sampleRate
) {
    if (!outBuffer || numFrames <= 0) return JNI_FALSE;
    auto* elems = static_cast<jshort*>(env->GetPrimitiveArrayCritical(outBuffer, nullptr));
    if (!elems) return JNI_FALSE;
    const bool active = globalSoundscapeDsp().renderPcm16(
        reinterpret_cast<int16_t*>(elems), numFrames, sampleRate
    );
    env->ReleasePrimitiveArrayCritical(outBuffer, elems, 0);
    return active ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
