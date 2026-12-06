#include "ambient_soundscape_dsp.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace deepnight::ambient {

namespace {
constexpr float kTwoPi = 6.28318530718f;
}

SoundscapeDsp::SoundscapeDsp() {
    for (int i = 0; i < kSoundscapeChannels; ++i) {
        targetLevels_[i].store(0.0f, std::memory_order_relaxed);
        currentLevels_[i] = 0.0f;
    }
}

void SoundscapeDsp::setChannelLevel(int channel, float level) {
    if (channel < 0 || channel >= kSoundscapeChannels) return;
    targetLevels_[channel].store(std::clamp(level, 0.0f, 1.0f), std::memory_order_relaxed);
}

void SoundscapeDsp::setMasterGain(float gain) {
    masterGain_.store(std::clamp(gain, 0.0f, 1.0f), std::memory_order_relaxed);
}

void SoundscapeDsp::setPaused(bool paused) {
    paused_.store(paused, std::memory_order_relaxed);
}

void SoundscapeDsp::stopAll() {
    for (int i = 0; i < kSoundscapeChannels; ++i) {
        targetLevels_[i].store(0.0f, std::memory_order_relaxed);
    }
}

bool SoundscapeDsp::renderPcm16(int16_t* outInterleaved, int numFrames, int sampleRate) {
    if (!outInterleaved || numFrames <= 0) return false;
    const bool isPaused = paused_.load(std::memory_order_relaxed);

    float energy = 0.0f;
    for (int i = 0; i < kSoundscapeChannels; ++i) {
        const float goal = isPaused ? 0.0f : targetLevels_[i].load(std::memory_order_relaxed);
        currentLevels_[i] += (goal - currentLevels_[i]) * 0.14f;
        if (currentLevels_[i] < 0.0004f) currentLevels_[i] = 0.0f;
        energy += currentLevels_[i];
    }

    if (energy <= 0.0005f) {
        std::memset(outInterleaved, 0, static_cast<size_t>(numFrames) * 2 * sizeof(int16_t));
        thunderFlash_.store(0.0f, std::memory_order_relaxed);
        fireCracklePulse_.store(0.0f, std::memory_order_relaxed);
        return false;
    }

    const float gFire = currentLevels_[0];
    const float gRain = currentLevels_[1];
    const float gThunder = currentLevels_[2];
    const float gOcean = currentLevels_[3];
    const float gShip = currentLevels_[4];
    const float gWind = currentLevels_[5];
    const float master = masterGain_.load(std::memory_order_relaxed) * 0.78f;
    const float invSr = 1.0f / static_cast<float>(sampleRate);

    float maxCrackleBlock = 0.0f;
    float localThunderFlash = thunderFlash_.load(std::memory_order_relaxed);

    for (int f = 0; f < numFrames; ++f) {
        const float wL = nextWhite();
        const float wR = nextWhite();
        float outL = 0.0f;
        float outR = 0.0f;

        // 0. Fireplace: deep hearth rumble + realistic wood-crackle impulse resonators
        if (gFire > 0.0f) {
            fireBrownL_ = (fireBrownL_ + wL * 0.052f) * 0.964f;
            fireBrownR_ = (fireBrownR_ + wR * 0.052f) * 0.964f;

            const float chance = nextWhite();
            if (chance > 0.9974f) {
                fireCrackleL_ = 0.72f + (chance - 0.9974f) * 140.0f;
                maxCrackleBlock = std::max(maxCrackleBlock, fireCrackleL_);
            } else if (chance < -0.9974f) {
                fireCrackleR_ = 0.72f + (-chance - 0.9974f) * 140.0f;
                maxCrackleBlock = std::max(maxCrackleBlock, fireCrackleR_);
            }
            fireCrackleL_ *= 0.875f;
            fireCrackleR_ *= 0.875f;

            // Band-shape crackle for warm cedar wood snap
            firePopLpL_ += (wL * fireCrackleL_ - firePopLpL_) * 0.42f;
            firePopLpR_ += (wR * fireCrackleR_ - firePopLpR_) * 0.42f;

            outL += (fireBrownL_ * 1.55f + firePopLpL_ * 0.85f) * gFire;
            outR += (fireBrownR_ * 1.55f + firePopLpR_ * 0.85f) * gFire;
        }

        // 1. Night Rain: lush 3-pole stereo pink noise + delicate droplet shimmer
        if (gRain > 0.0f) {
            rainL0_ = 0.994f * rainL0_ + wL * 0.058f;
            rainL1_ = 0.962f * rainL1_ + wL * 0.142f;
            rainL2_ = 0.785f * rainL2_ + wL * 0.215f;

            rainR0_ = 0.994f * rainR0_ + wR * 0.058f;
            rainR1_ = 0.962f * rainR1_ + wR * 0.142f;
            rainR2_ = 0.785f * rainR2_ + wR * 0.215f;

            outL += (rainL0_ + rainL1_ + rainL2_ + wL * 0.055f) * 0.44f * gRain;
            outR += (rainR0_ + rainR1_ + rainR2_ + wR * 0.055f) * 0.44f * gRain;
        }

        // 2. Distant Thunder: deep rolling sub-bass + synced GPU lightning flash trigger
        if (gThunder > 0.0f) {
            --thunderCooldown_;
            if (thunderCooldown_ <= 0) {
                thunderEnv_ = 0.88f + std::fabs(nextWhite()) * 0.12f;
                localThunderFlash = 1.0f;
                thunderCooldown_ = sampleRate * (6 + static_cast<int>((rngState_ >> 16) & 7u));
            }
            thunderEnv_ *= 0.999935f;
            thunderLp1_ += (wL - thunderLp1_) * 0.020f;
            thunderLp2_ += (thunderLp1_ - thunderLp2_) * 0.025f;
            const float rumble = thunderLp2_ * thunderEnv_ * 4.2f * gThunder;
            outL += rumble;
            outR += rumble * 0.92f;
        }
        localThunderFlash *= 0.9994f;

        // 3. Ocean Waves: organic dual-harmonic surf swell
        if (gOcean > 0.0f) {
            oceanPhase_ += kTwoPi * 0.105f * invSr;
            if (oceanPhase_ > kTwoPi) oceanPhase_ -= kTwoPi;
            const float swell = 0.26f + 0.74f * ((std::sin(oceanPhase_) + 1.0f) * 0.5f);
            const float cutoff = 0.028f + swell * 0.19f;
            oceanLpL_ += (wL - oceanLpL_) * cutoff;
            oceanLpR_ += (wR - oceanLpR_) * cutoff;
            outL += oceanLpL_ * swell * 1.22f * gOcean;
            outR += oceanLpR_ * swell * 1.22f * gOcean;
        }

        // 4. Starship Engine Hum: warm 55 Hz + 110.3 Hz + 165 Hz sub-harmonic sci-fi drone
        if (gShip > 0.0f) {
            shipPhase1_ += kTwoPi * 55.0f * invSr;
            shipPhase2_ += kTwoPi * 110.3f * invSr;
            shipPhase3_ += kTwoPi * 164.8f * invSr;
            if (shipPhase1_ > kTwoPi) shipPhase1_ -= kTwoPi;
            if (shipPhase2_ > kTwoPi) shipPhase2_ -= kTwoPi;
            if (shipPhase3_ > kTwoPi) shipPhase3_ -= kTwoPi;

            shipAirLp_ += ((wL + wR) * 0.5f - shipAirLp_) * 0.036f;
            const float drone = (std::sin(shipPhase1_) * 0.22f +
                                 std::sin(shipPhase2_) * 0.09f +
                                 std::sin(shipPhase3_) * 0.035f +
                                 shipAirLp_ * 0.52f) * gShip;
            outL += drone;
            outR += drone;
        }

        // 5. Night Wind: sweeping resonant band-pass gusts with slow stereo drift
        if (gWind > 0.0f) {
            windLfoPhase_ += kTwoPi * 0.075f * invSr;
            if (windLfoPhase_ > kTwoPi) windLfoPhase_ -= kTwoPi;
            const float freqMod = 0.024f + ((std::sin(windLfoPhase_) + 1.0f) * 0.048f);
            const float mono = (wL + wR) * 0.5f;
            windBp1_ += (mono - windBp1_) * freqMod;
            windBp2_ += (windBp1_ - windBp2_) * freqMod;
            const float gust = (windBp1_ - windBp2_) * 3.4f * gWind;
            const float pan = 0.5f + 0.36f * std::sin(windLfoPhase_ * 0.7f);
            outL += gust * (1.0f - pan * 0.45f);
            outR += gust * (0.55f + pan * 0.45f);
        }

        // Warm analog soft-clipping limiter
        const float finalL = std::tanh(outL * master);
        const float finalR = std::tanh(outR * master);

        outInterleaved[f * 2] = static_cast<int16_t>(std::clamp(finalL * 32767.0f, -32768.0f, 32767.0f));
        outInterleaved[f * 2 + 1] = static_cast<int16_t>(std::clamp(finalR * 32767.0f, -32768.0f, 32767.0f));
    }

    thunderFlash_.store(std::clamp(localThunderFlash, 0.0f, 1.0f), std::memory_order_relaxed);
    const float prevCrack = fireCracklePulse_.load(std::memory_order_relaxed);
    fireCracklePulse_.store(std::max(maxCrackleBlock * gFire, prevCrack * 0.82f), std::memory_order_relaxed);
    return true;
}

SoundscapeDsp& globalSoundscapeDsp() {
    static SoundscapeDsp instance;
    return instance;
}

} // namespace deepnight::ambient
