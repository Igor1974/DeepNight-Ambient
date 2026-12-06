#ifndef DSP_CORE_H
#define DSP_CORE_H

#include <cstdint>
#include <cstddef>

namespace DspCore {

struct BiquadFilter {
    float b0 = 1.0f, b1 = 0.0f, b2 = 0.0f;
    float a1 = 0.0f, a2 = 0.0f;
    float x1 = 0.0f, x2 = 0.0f;
    float y1 = 0.0f, y2 = 0.0f;

    void setupPeakingEq(float sampleRate, float centerFreq, float gainDb, float Q = 1.414f);
    float process(float sample);
};

class [[maybe_unused]] Equalizer15Band {
public:
    [[maybe_unused]] Equalizer15Band(float sampleRate = 44100.0f);
    [[maybe_unused]] void updateGains(const float* gains15, float bassBoost = 0.0f, float loudness = 0.0f);
    [[maybe_unused]] void processStereo(int16_t* pcmStereo, size_t numFrames, float balance = 0.0f);

private:
    float m_sampleRate;
    BiquadFilter m_filtersLeft[15];
    BiquadFilter m_filtersRight[15];
    static const float s_centerFreqs[15];
};

void precomputeLogIndices(int* indices, int bands, int n);

void processFft(const int8_t* fft, int fftSize, float* lastSpectrum, float* output, int bands, const int* logIndices);

void calculateAutoEq(const float* spectrum, int bands, float* targetGains);

void calculateVisualizerBars(const float* spectrum, int bands, int barCount, float* outBars);

void calculateLoudnessGains(float boost, float* outGains, int bands);

void calculatePresetGains(int presetId, float* outGains, int bands);

void calculateBassBoostGains(int strength, float* outGains, int bands);

void calculateVirtualizerGains(int strength, float* outGains, int bands);

void calculateChannelBalanceGains(float balance, float* outLeftRight);

} // namespace DspCore

#endif // DSP_CORE_H
