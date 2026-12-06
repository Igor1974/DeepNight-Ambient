#pragma once

#include <atomic>
#include <cstdint>

namespace deepnight::ambient {

static constexpr int kSoundscapeChannels = 6;
// 0=Fireplace, 1=Rain, 2=Thunder, 3=Ocean, 4=Starship, 5=Wind

class SoundscapeDsp {
public:
    SoundscapeDsp();

    void setChannelLevel(int channel, float level);
    void setMasterGain(float gain);
    void setPaused(bool paused);
    void stopAll();

    // Renders interleaved stereo PCM16 frames. Returns true if active audio was rendered.
    bool renderPcm16(int16_t* outInterleaved, int numFrames, int sampleRate);

    // Exposes live lightning flash intensity synchronized with thunder rumble triggers (0..1)
    float getThunderFlash() const { return thunderFlash_.load(std::memory_order_relaxed); }

    // Exposes live crackle impulse intensity for fireplace spark bursts (0..1)
    float getFireCracklePulse() const { return fireCracklePulse_.load(std::memory_order_relaxed); }

private:
    inline float nextWhite() noexcept {
        rngState_ ^= rngState_ << 13;
        rngState_ ^= rngState_ >> 17;
        rngState_ ^= rngState_ << 5;
        return static_cast<float>(static_cast<int32_t>(rngState_) >> 8) * (1.0f / 8388608.0f);
    }

    std::atomic<float> targetLevels_[kSoundscapeChannels];
    std::atomic<float> masterGain_{1.0f};
    std::atomic<bool> paused_{false};
    std::atomic<float> thunderFlash_{0.0f};
    std::atomic<float> fireCracklePulse_{0.0f};

    float currentLevels_[kSoundscapeChannels]{};
    uint32_t rngState_ = 0x9E3779B9u;

    // Fireplace DSP state
    float fireBrownL_ = 0.0f;
    float fireBrownR_ = 0.0f;
    float fireCrackleL_ = 0.0f;
    float fireCrackleR_ = 0.0f;
    float firePopLpL_ = 0.0f;
    float firePopLpR_ = 0.0f;

    // Paul Kellet stereo pink noise for lush Rain
    float rainL0_ = 0.0f, rainL1_ = 0.0f, rainL2_ = 0.0f;
    float rainR0_ = 0.0f, rainR1_ = 0.0f, rainR2_ = 0.0f;

    // Rolling distant Thunder state
    float thunderEnv_ = 0.0f;
    float thunderLp1_ = 0.0f;
    float thunderLp2_ = 0.0f;
    int thunderCooldown_ = 96000;

    // Ocean surf swell state
    float oceanLpL_ = 0.0f;
    float oceanLpR_ = 0.0f;
    float oceanPhase_ = 0.0f;

    // Starship harmonic drone state
    float shipPhase1_ = 0.0f;
    float shipPhase2_ = 0.0f;
    float shipPhase3_ = 0.0f;
    float shipAirLp_ = 0.0f;

    // Night Wind resonant filter state
    float windBp1_ = 0.0f;
    float windBp2_ = 0.0f;
    float windLfoPhase_ = 0.0f;
};

SoundscapeDsp& globalSoundscapeDsp();

} // namespace deepnight::ambient
