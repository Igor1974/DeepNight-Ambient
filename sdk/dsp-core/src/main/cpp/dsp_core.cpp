#include "dsp_core.h"
#include <cmath>
#include <algorithm>

namespace DspCore {

const float Equalizer15Band::s_centerFreqs[15] = {
    20.0f, 40.0f, 80.0f, 160.0f, 320.0f, 640.0f, 1200.0f, 2500.0f,
    5000.0f, 7000.0f, 10000.0f, 12000.0f, 14000.0f, 16000.0f, 18000.0f
};

void BiquadFilter::setupPeakingEq(float sampleRate, float centerFreq, float gainDb, float Q) {
    if (std::abs(gainDb) < 0.01f) {
        b0 = 1.0f; b1 = 0.0f; b2 = 0.0f;
        a1 = 0.0f; a2 = 0.0f;
        return;
    }

    const float A = std::pow(10.0f, gainDb / 40.0f);
    const float w0 = 2.0f * 3.1415926535f * centerFreq / sampleRate;
    const float alpha = std::sin(w0) / (2.0f * Q);
    const float cosw0 = std::cos(w0);

    const float b0_raw = 1.0f + alpha * A;
    const float b1_raw = -2.0f * cosw0;
    const float b2_raw = 1.0f - alpha * A;
    const float a0_raw = 1.0f + alpha / A;
    const float a1_raw = -2.0f * cosw0;
    const float a2_raw = 1.0f - alpha / A;

    b0 = b0_raw / a0_raw;
    b1 = b1_raw / a0_raw;
    b2 = b2_raw / a0_raw;
    a1 = a1_raw / a0_raw;
    a2 = a2_raw / a0_raw;
}

float BiquadFilter::process(float sample) {
    float y = b0 * sample + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
    x2 = x1;
    x1 = sample;
    y2 = y1;
    y1 = y;
    return y;
}

[[maybe_unused]] Equalizer15Band::Equalizer15Band(float sampleRate) : m_sampleRate(sampleRate) {
    float gains[15] = {0};
    updateGains(gains, 0, 0);
}

void Equalizer15Band::updateGains(const float* gains15, float bassBoost, float loudness) {
    for (int i = 0; i < 15; ++i) {
        float gain = gains15[i] + loudness * 3.0f;
        if (i < 4) {
            gain += (bassBoost / 1000.0f) * 6.0f;
        }
        m_filtersLeft[i].setupPeakingEq(m_sampleRate, s_centerFreqs[i], gain);
        m_filtersRight[i].setupPeakingEq(m_sampleRate, s_centerFreqs[i], gain);
    }
}

[[maybe_unused]] void Equalizer15Band::processStereo(int16_t* pcmStereo, size_t numFrames, float balance) {
    float leftGain = (1.0f - std::max(balance, 0.0f));
    float rightGain = (1.0f + std::min(balance, 0.0f));

    static float lastInL = 0.0f, lastOutL = 0.0f;
    static float lastInR = 0.0f, lastOutR = 0.0f;

    for (size_t i = 0; i < numFrames; ++i) {
        float l = static_cast<float>(pcmStereo[2 * i]) / 32768.0f;
        float r = static_cast<float>(pcmStereo[2 * i + 1]) / 32768.0f;

        float dcL = l - lastInL + 0.995f * lastOutL;
        lastInL = l; lastOutL = dcL;
        l = dcL;

        float dcR = r - lastInR + 0.995f * lastOutR;
        lastInR = r; lastOutR = dcR;
        r = dcR;

        for (int b = 0; b < 15; ++b) {
            l = m_filtersLeft[b].process(l);
            r = m_filtersRight[b].process(r);
        }

        l *= leftGain;
        r *= rightGain;

        if (l > 0.95f) l = 0.95f + (l - 0.95f) * 0.1f;
        else if (l < -0.95f) l = -0.95f + (l + 0.95f) * 0.1f;

        if (r > 0.95f) r = 0.95f + (r - 0.95f) * 0.1f;
        else if (r < -0.95f) r = -0.95f + (r + 0.95f) * 0.1f;

        l = std::clamp(l, -0.99f, 0.99f);
        r = std::clamp(r, -0.99f, 0.99f);

        pcmStereo[2 * i] = static_cast<int16_t>(l * 32767.0f);
        pcmStereo[2 * i + 1] = static_cast<int16_t>(r * 32767.0f);
    }
}

void precomputeLogIndices(int* indices, int bands, int n) {
    indices[0] = 1;
    for (int i = 1; i <= bands; i++) {
        const double ratio = static_cast<double>(i) / bands;
        const double bin = 1.0 + (n - 1.0) * (std::pow(ratio, 2.0));
        indices[i] = std::clamp(static_cast<int>(bin), indices[i - 1], n);
    }
}

void processFft(const int8_t* fft, int fftSize, float* lastSpectrum, float* output, int bands, const int* logIndices) {
    for (int i = 0; i < bands; i++) {
        const int start = logIndices[i];
        const int end = logIndices[i + 1];

        float magnitudeSum = 0.0f;
        int count = 0;

        if (start >= end) {
            const int bin = std::clamp(start, 1, fftSize / 2 - 1);
            if (2 * bin + 1 < fftSize) {
                const auto r = std::abs(static_cast<int>(fft[2 * bin]));
                const auto img = std::abs(static_cast<int>(fft[2 * bin + 1]));
                magnitudeSum = static_cast<float>(r + img);
                count = 1;
            }
        } else {
            for (int j = start; j < end; j++) {
                if (2 * j + 1 >= fftSize) break;
                const auto r = std::abs(static_cast<int>(fft[2 * j]));
                const auto img = std::abs(static_cast<int>(fft[2 * j + 1]));
                magnitudeSum += static_cast<float>(r + img);
                count++;
            }
        }

        const auto magnitude = (count > 0) ? magnitudeSum / static_cast<float>(count) : 0.0f;

        const float normIndex = static_cast<float>(i) / static_cast<float>(bands);
        const float bassRollOff = 0.60f + 0.40f * std::min(1.0f, normIndex * 6.0f);
        const float freqBoost = (1.0f + std::pow(normIndex, 1.4f) * 2.2f) * bassRollOff;

        float normalized = (magnitude * freqBoost) / 55.0f;
        if (normalized > 1.0f) normalized = 1.0f;

        if (normalized > lastSpectrum[i]) {
            output[i] = normalized;
        } else {
            output[i] = lastSpectrum[i] * 0.75f + normalized * 0.25f;
        }
        lastSpectrum[i] = output[i];
    }
}

void calculateAutoEq(const float* spectrum, int bands, float* targetGains) {
    if (bands < 15) return;

    float lowMean = 0, midMean = 0, highMean = 0;
    for (int i = 0; i < bands / 4; i++) lowMean += spectrum[i];
    for (int i = bands / 4; i < bands * 3 / 4; i++) midMean += spectrum[i];
    for (int i = bands * 3 / 4; i < bands; i++) highMean += spectrum[i];

    lowMean /= (static_cast<float>(bands) / 4.0f);
    midMean /= (static_cast<float>(bands) / 2.0f);
    highMean /= (static_cast<float>(bands) / 4.0f);

    const float highDiff = midMean - highMean;
    float highBoost = (highDiff > 0.1f) ? highDiff * 5.0f : 0.0f;
    if (highBoost > 10.0f) highBoost = 10.0f;

    float lowReduction = (lowMean > 1.2f) ? (lowMean - 1.2f) * -4.0f : 0.0f;
    if (lowReduction < -8.0f) lowReduction = -8.0f;

    for (int i = 0; i < 15; i++) {
        if (i < 4) targetGains[i] = lowReduction;
        else if (i > 10) targetGains[i] = highBoost;
        else targetGains[i] = 0.0f;
    }
}

void calculateVisualizerBars(const float* spectrum, int bands, int barCount, float* outBars) {
    if (bands <= 0 || barCount <= 0) return;

    for (int i = 0; i < barCount; ++i) {
        float ratio = static_cast<float>(i) / static_cast<float>(barCount - 1);
        auto spectrumIndex = static_cast<int>(ratio * static_cast<float>(bands - 1));
        spectrumIndex = std::clamp(spectrumIndex, 0, bands - 1);

        float magnitude = spectrum[spectrumIndex];
        float columnPower = std::clamp(magnitude * 1.15f, 0.0f, 1.0f);
        outBars[i] = std::pow(columnPower, 1.05f);
    }
}

void calculateLoudnessGains(float boost, float* outGains, int bands) {
    if (bands < 15) return;

    const float lowBoost = boost * 8.5f;
    const float highBoost = boost * 6.0f;

    for (int i = 0; i < bands; i++) outGains[i] = 0.0f;

    outGains[0] = lowBoost;
    outGains[1] = lowBoost * 0.90f;
    outGains[2] = lowBoost * 0.70f;
    outGains[3] = lowBoost * 0.35f;

    outGains[11] = highBoost * 0.35f;
    outGains[12] = highBoost * 0.60f;
    outGains[13] = highBoost * 0.85f;
    outGains[14] = highBoost;
}

void calculatePresetGains(int presetId, float* outGains, int bands) {
    if (bands < 15) return;

    static const float movie[15] = {9.0f, 8.0f, 7.0f, 5.0f, 2.0f, 0.0f, 0.0f, 1.0f, 3.0f, 5.0f, 7.0f, 8.0f, 8.0f, 9.0f, 9.0f};
    static const float music[15] = {7.0f, 6.0f, 4.0f, 2.0f, 1.0f, 0.0f, 0.0f, 1.0f, 2.0f, 4.0f, 6.0f, 7.0f, 8.0f, 8.0f, 8.0f};
    static const float voice[15] = {-9.0f, -8.0f, -6.0f, -3.0f, 1.0f, 4.0f, 7.0f, 7.0f, 5.0f, 3.0f, 1.0f, -2.0f, -5.0f, -7.0f, -9.0f};
    static const float night[15] = {5.0f, 4.0f, 3.0f, 1.0f, 0.0f, 0.0f, 0.0f, 1.0f, 2.0f, 3.0f, 4.0f, 5.0f, 5.0f, 5.0f, 5.0f};
    static const float wshape[15] = {9.0f, 7.0f, 4.0f, 0.0f, -3.0f, 2.0f, 5.0f, 6.0f, 4.0f, -2.0f, -3.0f, 2.0f, 5.0f, 8.0f, 9.0f};
    static const float mshape[15] = {-5.0f, -2.0f, 3.0f, 6.0f, 5.0f, 2.0f, 0.0f, 4.0f, 7.0f, 6.0f, 3.0f, 0.0f, -3.0f, -5.0f, -7.0f};
    static const float reset0db[15] = {0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f};

    const float* src = movie;
    if (presetId == 1) src = music;
    else if (presetId == 2) src = voice;
    else if (presetId == 3) src = night;
    else if (presetId == 4) src = wshape;
    else if (presetId == 5) src = mshape;
    else if (presetId == 6) src = reset0db;

    std::copy_n(src, 15, outGains);
}

void calculateBassBoostGains(int strength, float* outGains, int bands) {
    if (bands < 15) return;
    const float clamped = std::clamp(static_cast<float>(strength), 0.0f, 1000.0f);
    const float boostDb = (clamped / 1000.0f) * 10.0f;

    for (int i = 0; i < bands; i++) outGains[i] = 0.0f;

    outGains[0] = 9.0f + boostDb;
    outGains[1] = 8.0f + boostDb * 0.9f;
    outGains[2] = 7.0f + boostDb * 0.7f;
    outGains[3] = 5.0f + boostDb * 0.4f;
}

void calculateVirtualizerGains(int strength, float* outGains, int bands) {
    if (bands < 15) return;
    const float clamped = std::clamp(static_cast<float>(strength), 0.0f, 1000.0f);
    const float boostDb = (clamped / 1000.0f) * 8.0f;

    for (int i = 0; i < bands; i++) outGains[i] = 0.0f;

    outGains[10] = boostDb * 0.4f;
    outGains[11] = boostDb * 0.6f;
    outGains[12] = boostDb * 0.8f;
    outGains[13] = boostDb * 0.9f;
    outGains[14] = boostDb;
}

void calculateChannelBalanceGains(float balance, float* outLeftRight) {
    const float clamped = std::clamp(balance, -1.0f, 1.0f);
    outLeftRight[0] = (1.0f - std::max(clamped, 0.0f)) * 4.5f;
    outLeftRight[1] = (1.0f + std::min(clamped, 0.0f)) * 4.5f;
}

} // namespace DspCore
