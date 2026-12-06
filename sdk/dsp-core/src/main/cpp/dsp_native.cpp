#include "dsp_core.h"
#include "dsp_license.h"
#include <string>
#include <jni.h>
#include <android/log.h>

#define LOG_TAG "DspCoreNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_processFftNative(
        JNIEnv* env, jobject, jbyteArray fft, jfloatArray lastSpectrum, jfloatArray output, jintArray logIndices) {
    jsize fftSize = env->GetArrayLength(fft);
    jsize bands = env->GetArrayLength(output);
    auto* fftPtr = static_cast<jbyte*>(env->GetPrimitiveArrayCritical(fft, nullptr));
    auto* lastPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(lastSpectrum, nullptr));
    auto* outPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(output, nullptr));
    auto* idxPtr = static_cast<jint*>(env->GetPrimitiveArrayCritical(logIndices, nullptr));

    DspCore::processFft(reinterpret_cast<const int8_t*>(fftPtr), static_cast<int>(fftSize), static_cast<float*>(lastPtr), static_cast<float*>(outPtr), static_cast<int>(bands), static_cast<const int*>(idxPtr));

    env->ReleasePrimitiveArrayCritical(fft, fftPtr, JNI_ABORT);
    env->ReleasePrimitiveArrayCritical(lastSpectrum, lastPtr, 0);
    env->ReleasePrimitiveArrayCritical(output, outPtr, 0);
    env->ReleasePrimitiveArrayCritical(logIndices, idxPtr, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_calculateAutoEqNative(
        JNIEnv* env, jobject, jfloatArray spectrum, jfloatArray targetGains) {
    jsize bands = env->GetArrayLength(spectrum);
    auto* specPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(spectrum, nullptr));
    auto* gainsPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(targetGains, nullptr));

    DspCore::calculateAutoEq(static_cast<const float*>(specPtr), static_cast<int>(bands), static_cast<float*>(gainsPtr));

    env->ReleasePrimitiveArrayCritical(spectrum, specPtr, JNI_ABORT);
    env->ReleasePrimitiveArrayCritical(targetGains, gainsPtr, 0);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_precomputeLogIndicesNative(
        JNIEnv* env, jobject, jintArray indices, jint bands, jint n) {
    auto* idxPtr = static_cast<jint*>(env->GetPrimitiveArrayCritical(indices, nullptr));
    DspCore::precomputeLogIndices(static_cast<int*>(idxPtr), static_cast<int>(bands), static_cast<int>(n));
    env->ReleasePrimitiveArrayCritical(indices, idxPtr, 0);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_calculateVisualizerBarsNative(
        JNIEnv* env, jobject, jfloatArray spectrum, jfloatArray outBars, jint barCount) {
    auto* specPtr = env->GetFloatArrayElements(spectrum, nullptr);
    auto* barsPtr = env->GetFloatArrayElements(outBars, nullptr);

    DspCore::calculateVisualizerBars(specPtr, env->GetArrayLength(spectrum), barCount, barsPtr);

    env->ReleaseFloatArrayElements(spectrum, specPtr, JNI_ABORT);
    env->ReleaseFloatArrayElements(outBars, barsPtr, 0);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_calculateLoudnessGainsNative(
        JNIEnv* env, jobject, jfloat boost, jfloatArray outGains) {
    jsize bands = env->GetArrayLength(outGains);
    auto* gainsPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(outGains, nullptr));

    DspCore::calculateLoudnessGains(boost, gainsPtr, static_cast<int>(bands));

    env->ReleasePrimitiveArrayCritical(outGains, gainsPtr, 0);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_calculatePresetGainsNative(
        JNIEnv* env, jobject, jint presetId, jfloatArray outGains) {
    jsize bands = env->GetArrayLength(outGains);
    auto* gainsPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(outGains, nullptr));

    DspCore::calculatePresetGains(static_cast<int>(presetId), gainsPtr, static_cast<int>(bands));

    env->ReleasePrimitiveArrayCritical(outGains, gainsPtr, 0);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_calculateBassBoostGainsNative(
        JNIEnv* env, jobject, jint strength, jfloatArray outGains) {
    jsize bands = env->GetArrayLength(outGains);
    auto* gainsPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(outGains, nullptr));

    DspCore::calculateBassBoostGains(static_cast<int>(strength), gainsPtr, static_cast<int>(bands));

    env->ReleasePrimitiveArrayCritical(outGains, gainsPtr, 0);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_calculateVirtualizerGainsNative(
        JNIEnv* env, jobject, jint strength, jfloatArray outGains) {
    jsize bands = env->GetArrayLength(outGains);
    auto* gainsPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(outGains, nullptr));

    DspCore::calculateVirtualizerGains(static_cast<int>(strength), gainsPtr, static_cast<int>(bands));

    env->ReleasePrimitiveArrayCritical(outGains, gainsPtr, 0);
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_calculateChannelBalanceGainsNative(
        JNIEnv* env, jobject, jfloat balance, jfloatArray outLeftRight) {
    auto* lrPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(outLeftRight, nullptr));

    DspCore::calculateChannelBalanceGains(balance, lrPtr);

    env->ReleasePrimitiveArrayCritical(outLeftRight, lrPtr, 0);
}

JNIEXPORT jboolean JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_isProActivatedNative(
        JNIEnv*, jobject) {
    return DspCore::DspLicenseManager::isProActivated() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_verifyActivationKeyNative(
        JNIEnv* env, jobject, jstring key) {
    if (!key) return JNI_FALSE;
    const char* keyChars = env->GetStringUTFChars(key, nullptr);
    bool result = DspCore::DspLicenseManager::verifyActivationKey(std::string(keyChars));
    env->ReleaseStringUTFChars(key, keyChars);
    return result ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_deepnight_dsp_core_NativeDspBridge_processPcmAudioNative(
        JNIEnv* env, jobject, jshortArray pcmBuffer, jint numFrames, jfloatArray gains15, jfloat bassBoost, jfloat loudness, jfloat balance) {
    if (!pcmBuffer || !gains15) return;

    jsize gainsLen = env->GetArrayLength(gains15);
    if (gainsLen < 15) return;

    auto* pcmPtr = static_cast<jshort*>(env->GetPrimitiveArrayCritical(pcmBuffer, nullptr));
    auto* gainsPtr = static_cast<jfloat*>(env->GetPrimitiveArrayCritical(gains15, nullptr));

    static DspCore::Equalizer15Band s_eqFilter(44100.0f);
    s_eqFilter.updateGains(gainsPtr, bassBoost, loudness);
    s_eqFilter.processStereo(pcmPtr, static_cast<size_t>(numFrames), balance);

    env->ReleasePrimitiveArrayCritical(pcmBuffer, pcmPtr, 0);
    env->ReleasePrimitiveArrayCritical(gains15, gainsPtr, JNI_ABORT);
}

} // extern "C"
