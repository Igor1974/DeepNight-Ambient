#include "ambient_gl_engine.h"
#include "ambient_soundscape_dsp.h"

#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstring>
#include <ctime>
#include <string>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "DeepNightGL3", __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "DeepNightGL3", __VA_ARGS__)

namespace deepnight::ambient {

namespace {

int64_t monotonicNanos() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
}

const char* kFullscreenVert = R"GLSL(#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
)GLSL";

// Full 32-bit IEEE highp float across all procedural shaders (Google Filament precision rule):
// Desktop emulators ignore mediump, whereas ARM Mali TV GPUs enforce strict 16-bit FP16 which
// destroys noise hashes, atan/exp, and coordinates. Using highp guarantees identical crisp output
// on both Smart TV hardware and desktop emulators.
const char* kSceneCommon = R"GLSL(#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;

uniform vec2 uResolution;
uniform float uTime;
uniform float uBass;
uniform float uMid;
uniform float uHigh;
uniform vec4 uSpecA;
uniform vec4 uSpecB;
uniform float uBeat;
uniform float uLightning;
uniform float uCrackle;
uniform sampler2D uNoiseTex;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

// Hardware bilinear-filtered C1-smooth value noise via 256x256 seamless LUT (4x-6x faster on Mali-G31!)
float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return texture(uNoiseTex, (i + f + 0.5) * (1.0 / 256.0)).r;
}

float fbm2(vec2 p) {
    float v = 0.56 * noise(p);
    mat2 rot = mat2(0.80, 0.60, -0.60, 0.80);
    p = rot * p * 2.02 + vec2(1.7, 9.2);
    v += 0.32 * noise(p);
    return v * 1.14;
}

float fbm3(vec2 p) {
    float v = 0.0;
    float a = 0.52;
    mat2 rot = mat2(0.80, 0.60, -0.60, 0.80);
    for (int i = 0; i < 3; i++) {
        v += a * noise(p);
        p = rot * p * 2.02 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return v;
}

float fbm(vec2 p) {
    return fbm3(p);
}

// Fast 8-band frequency sampler (avoids dynamic array indexing on Mali-G31 GLSL ES 3.0)
float sampleSpec(int idx) {
    if (idx <= 0) return uSpecA.x;
    if (idx == 1) return uSpecA.y;
    if (idx == 2) return uSpecA.z;
    if (idx == 3) return uSpecA.w;
    if (idx == 4) return uSpecB.x;
    if (idx == 5) return uSpecB.y;
    if (idx == 6) return uSpecB.z;
    return uSpecB.w;
}
)GLSL";

// Scene 0: Volumetric Hearth 3D (Crisp Analytical HDR Fireplace + Glowing Oak Embers + Crackle Pulse)
const char* kSceneFireplace = R"GLSL(
void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);

    float t = uTime * 1.18;
    int hBand = int(clamp((uv.x) * 8.0, 0.0, 7.0));
    float bandE = sampleSpec(hBand);
    float energy = 1.0 + uBass * 0.28 + bandE * 0.26 + uBeat * 0.34 + uCrackle * 0.28;

    // Deep warm stone hearth background with flickering firelight bounce
    float hearthDist = length(vec2(p.x * 0.68, (p.y - 0.12) * 1.25));
    vec3 col = vec3(0.024, 0.012, 0.010);
    col += vec3(0.55, 0.14, 0.025) * exp(-hearthDist * 2.15) * energy;

    // Multi-layered volumetric FBM flames (always rising smoothly with monotonic t)
    vec2 q = vec2(p.x * 2.1, p.y * 1.95 - t * 1.05);
    float n1 = fbm(q);
    float n2 = fbm(q * 1.9 - vec2(n1 * 1.35, t * 1.15));
    float n3 = fbm3(q * 3.2 + vec2(n2 * 0.8, -t * 1.6));

    float envelope = 1.0 - smoothstep(0.04, 0.86 * (1.0 + uBass * 0.18 + uBeat * 0.16), p.y + abs(p.x) * 0.64);
    float flame = smoothstep(0.22, 0.90, (n1 * 0.45 + n2 * 0.45 + n3 * 0.25) * envelope * 2.0);
    float coreEnv = 1.0 - smoothstep(0.0, 0.50, p.y + abs(p.x) * 0.92);
    float core = smoothstep(0.30, 0.86, (n2 * 0.65 + n3 * 0.45) * coreEnv * 2.1);

    // HDR flame intensities shimmer warmer/hotter in sync with frequency bands & beat
    float shimmer = 1.0 + bandE * 0.35 + uBeat * 0.38;
    vec3 deepRed = vec3(1.05, 0.16, 0.015) * shimmer;
    vec3 amber = mix(vec3(1.45, 0.62, 0.06), vec3(1.78, 0.92, 0.18), clamp(uMid * 0.65 + bandE * 0.45, 0.0, 1.0)) * shimmer;
    vec3 whiteGold = vec3(1.85, 1.45, 0.72) * (1.0 + uHigh * 0.35 + uBeat * 0.42);

    col = mix(col, deepRed, clamp(flame * 1.1, 0.0, 1.0));
    col = mix(col, amber, clamp(flame * flame * 1.25, 0.0, 1.0));
    col = mix(col, whiteGold, clamp(core * 1.05, 0.0, 1.0));

    // Glowing charred logs & hot ember cracks at base pulse with frequencies
    float logMask = smoothstep(0.18, 0.035, p.y + 0.028 * sin(p.x * 6.5));
    float crack = fbm(vec2(p.x * 9.0, p.y * 11.0 + sin(t * 0.6) * 0.25));
    vec3 embers = mix(vec3(0.08, 0.018, 0.01), vec3(1.65, 0.48, 0.04) * energy * shimmer, smoothstep(0.38, 0.78, crack));
    col = mix(col, embers, logMask * 0.92);

    float vig = 1.0 - dot((uv - 0.5) * 1.12, (uv - 0.5) * 1.12);
    col *= clamp(vig, 0.35, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 1: DeepNight Singularity 3D (Analytical Relativistic Black Hole + Cyan/Gold Accretion Disk + Cosmos)
const char* kSceneSingularity = R"GLSL(
void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = (uv - 0.5) * vec2(aspect, 1.0);
    float t = uTime * 0.24;

    // Deep cosmic backdrop (#0A0D14)
    vec3 col = vec3(0.022, 0.032, 0.058);

    // Gravitational lensing distortion around event horizon
    float r = length(p);
    float angle = atan(p.y, p.x);
    float horizon = 0.165 + uBass * 0.012;

    // Background nebula subtly warped by gravity
    vec2 lensedP = p * (1.0 + 0.06 / max(r * r, 0.04));
    float neb = fbm(lensedP * 2.3 + vec2(t * 0.18, -t * 0.12));
    float neb2 = fbm(lensedP * 3.4 - vec2(t * 0.14, t * 0.22));
    col += vec3(0.0, 0.42, 0.65) * pow(max(smoothstep(0.32, 0.88, neb), 1e-4), 2.0) * 0.45;
    col += vec3(0.34, 0.12, 0.68) * pow(max(smoothstep(0.35, 0.88, neb2), 1e-4), 2.0) * 0.42;

    // Relativistic tilted accretion disk (horizontal band + upper/lower gravitational Einstein ring)
    vec2 diskUv = vec2(p.x, p.y * 4.2);
    float diskR = length(diskUv);
    float swirl = fbm(vec2(diskR * 6.5 - t * 0.8, angle * 3.0 + t * 2.4 + 2.5 / max(diskR, 0.15)));
    float diskMask = exp(-abs(p.y) * (13.0 - 4.0 * smoothstep(0.2, 0.8, abs(p.x))))
                   * smoothstep(horizon * 0.92, horizon * 1.45, diskR)
                   * smoothstep(0.95, 0.22, diskR);

    // Upper & lower lensed halo arch (Gargantua signature look — zero step-shell banding!)
    float ringDist = abs(r - (horizon * 1.24));
    float einsteinRing = exp(-ringDist * 26.0) * (0.65 + 0.35 * fbm3(vec2(angle * 4.0 - t * 2.2, r * 12.0)));

    // Doppler beaming + frequency-band spectral shimmer around the accretion disk
    int diskBand = int(mod(floor((angle + 3.14159) * 1.2732 + diskR * 4.0), 8.0));
    float diskSpec = sampleSpec(diskBand);
    float doppler = clamp(0.65 - p.x * 0.65, 0.25, 1.35);
    vec3 diskCyan = mix(vec3(0.15, 1.15, 1.55), vec3(0.55, 0.92, 1.95), clamp(uHigh * 0.7 + diskSpec * 0.4, 0.0, 1.0));
    vec3 diskGold = mix(vec3(1.65, 1.05, 0.28), vec3(1.92, 0.55, 1.15), clamp(uMid * 0.45 * diskSpec, 0.0, 0.65));
    vec3 diskColor = mix(diskGold, diskCyan, smoothstep(-0.35, 0.45, p.x + 0.15 * swirl));

    float audioPulse = 1.0 + uBass * 0.42 + uMid * 0.24 + diskSpec * 0.55 + uBeat * 0.52;
    col += diskColor * (diskMask * (0.55 + swirl * 0.95) * 1.35 + einsteinRing * 1.15) * doppler * audioPulse;

    // Photon ring right at the Schwarzschild edge flashes cleanly on highs & beats
    float photonRing = exp(-abs(r - horizon * 1.03) * 85.0);
    col += vec3(1.8, 1.6, 1.3) * photonRing * (0.85 + uHigh * 0.55 + uBeat * 0.75);

    // Pitch-black Event Horizon core (completely occludes background light & stars!)
    float shadow = smoothstep(horizon * 0.96, horizon * 1.03, r);
    col *= shadow;

    // Crisp background stars strictly outside horizon
    if (r > horizon * 1.1) {
        vec2 suv = lensedP * 34.0;
        vec2 sid = floor(suv);
        float srnd = hash21(sid);
        if (srnd > 0.945) {
            vec2 gv = fract(suv) - 0.5;
            float star = smoothstep(0.08, 0.008, length(gv)) * (0.55 + 0.45 * sin(uTime * 2.8 + srnd * 40.0));
            col += vec3(0.85, 0.95, 1.25) * star * shadow;
        }
    }

    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 2: Deep Sapphire 3D Star Warp Tunnel (Bose Panaray x Relativistic 3D Starfield Tunnel)
// Mali-G31 optimized: Spacious thin 3D energy rings + streaming star field + S-curve tunnel
const char* kSceneSonicTunnel = R"GLSL(
void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);

    float t = uTime;
    float bass = uBass;
    float mid = uMid;
    float high = uHigh;

    // Strict audio reactivity
    float audioEnergy = clamp(bass * 1.2 + mid * 0.8 + high * 0.6 + uBeat * 0.8, 0.0, 2.0);
    bool isPlaying = audioEnergy > 0.02;

    // Smooth calm speed (0.05x when silent, 0.12x .. 0.32x on audio)
    float speed = isPlaying ? (0.12 + bass * 0.18 + uBeat * 0.25) : 0.05;
    float tunnelTime = t * speed;

    // Deep OLED obsidian void
    vec3 col = vec3(0.002, 0.004, 0.012);

    // 3D S-curve tunnel bending driven by mids and time
    vec2 vanish = vec2(
        sin(t * 0.22 + p.y * 0.8) * (0.025 + mid * 0.06),
        cos(t * 0.18 + p.x * 0.8) * (0.020 + mid * 0.04)
    );
    vec2 q = p - vanish;
    float r = length(q);
    float angle = atan(q.y, q.x);

    // 1. Spacious 3D Perspective Streaming Blue Warp Stars
    if (r > 0.015) {
        for (int layer = 0; layer < 2; layer++) {
            float fl = float(layer);
            float layerSpeed = (0.28 + fl * 0.18) * speed;

            float z = fract(1.0 / (r * 0.85 + 0.04) - t * layerSpeed);
            float depth = max(z, 0.02);

            float sectors = 16.0 + fl * 8.0;
            vec2 starUv = vec2(angle * (sectors / 6.2831853), 1.0 / depth);
            vec2 sid = floor(starUv);
            vec2 sf = fract(starUv) - 0.5;

            float rnd = hash21(sid + vec2(fl * 13.7, 7.1));
            if (rnd > 0.72) {
                float streakLen = isPlaying ? (0.6 + bass * 0.9 + uBeat * 1.1) : 0.4;
                vec2 sp = sf - (vec2(hash21(sid + 2.1), hash21(sid + 5.9)) - 0.5) * 0.55;

                vec2 starPos = vec2(sp.x * 1.6, sp.y * (1.2 / max(streakLen, 0.3)));
                float sd = length(starPos) * 7.5;
                float starGlow = 1.0 / (1.0 + sd * sd * 1.5);

                float fade = smoothstep(0.02, 0.15, depth) * (1.0 - smoothstep(0.72, 1.0, depth));
                float twinkle = 0.68 + 0.32 * sin(t * 5.0 + rnd * 42.0);

                vec3 starCol = mix(vec3(0.18, 0.65, 1.95), vec3(0.55, 0.95, 2.15), fract(rnd * 5.3));
                float intensity = isPlaying ? (0.55 + bass * 0.55 + uBeat * 0.65) : 0.18;
                col += starCol * starGlow * fade * twinkle * intensity;
            }
        }
    }

    // 2. Wide-Spaced Razor-Thin 3D Neon Rings (5 spacious, elegant rings receding in perspective)
    if (r > 0.035) {
        float tunnelZ = 1.0 / (r + 0.06);
        // Wide spacing between rings (0.09 factor instead of 0.28)
        float ringPhase = tunnelZ * 0.09 - tunnelTime * 1.2;
        float ringIdx = floor(ringPhase);
        float ringFrac = abs(fract(ringPhase) - 0.5) * 2.0;

        int ringBand = int(mod(abs(ringIdx), 8.0));
        float bandE = isPlaying ? sampleSpec(ringBand) : 0.0;

        // Thin, elegant neon line profile
        float ringW = 0.028 + bandE * 0.022;
        float rx = ringFrac / ringW;
        float ringCore = exp(-rx * rx * 3.5);
        float ringHalo = exp(-rx * rx * 0.45);

        float depthMask = smoothstep(0.038, 0.12, r) * (1.0 - smoothstep(0.82, 1.25, r));
        float ringAudio = isPlaying ? (0.35 + bandE * 0.85 + bass * 0.45 + uBeat * 0.55) : 0.08;

        vec3 ringCyan = mix(vec3(0.12, 0.65, 1.85), vec3(0.35, 1.35, 2.15), smoothstep(0.0, 1.0, bandE));
        vec3 ringPurple = vec3(0.68, 0.35, 1.85);
        vec3 ringCol = mix(ringCyan, ringPurple, step(0.5, fract(ringIdx * 0.33)));

        col += (ringCol * ringHalo * 0.38 + vec3(1.45, 1.75, 2.15) * ringCore * 0.95) * depthMask * ringAudio;
    }

    // 3. Central Vanishing Point Energy Portal Core
    float coreDist = r;
    float coreGlow = exp(-coreDist * 48.0);
    float portalPulse = isPlaying ? (0.45 + bass * 0.75 + uBeat * 0.85) : 0.15;

    col += vec3(0.25, 0.75, 1.95) * coreGlow * portalPulse;
    col += vec3(1.45, 1.75, 2.15) * exp(-coreDist * 130.0) * portalPulse;

    float portalMask = smoothstep(0.022, 0.012, r);
    col = mix(col, vec3(0.001, 0.002, 0.005), portalMask);

    // Subtle lightning wash if Storm weather overlay is enabled
    col += vec3(0.35, 0.55, 0.95) * uLightning * 0.22;

    float vig = 1.0 - dot((uv - 0.5) * 1.02, (uv - 0.5) * 1.02);
    col *= clamp(vig, 0.46, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 8: Audio Liquid Crown Splash 3D (Photorealistic Fluid Drop Impact & Amber Refraction)
// Mali-G31 optimized: Ray-marched dark fluid floor + parabolic liquid crown + internal golden glow + ripples
const char* kSceneBassFountains = R"GLSL(
float lqNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.28);

    float t = uTime;
    float bass = uBass;
    float mid = uMid;
    float high = uHigh;

    // Audio energy & playback status
    float audioEnergy = clamp(bass * 1.35 + mid * 0.75 + uBeat * 0.95, 0.0, 2.0);
    bool isPlaying = audioEnergy > 0.02;

    // Deep midnight obsidian fluid void
    vec3 col = vec3(0.003, 0.005, 0.009);
    vec3 liquidBase = vec3(0.008, 0.012, 0.020);
    vec3 amberGlow = vec3(1.95, 1.25, 0.38);
    vec3 iceHighlight = vec3(1.65, 1.85, 2.15);

    // Elliptical perspective mapping for 3D floor view
    vec2 q = vec2(p.x, p.y * 2.2);
    float r = length(q);
    float angle = atan(q.y, q.x);

    // 1. Concentric Fluid Wave Ripples on floor
    float ripplePhase = r * 18.0 - t * 3.8;
    float rippleWave = sin(ripplePhase) * exp(-r * 2.2);
    float rippleMask = smoothstep(0.85, 0.12, r);
    float rippleBump = isPlaying ? (rippleWave * rippleMask * (0.12 + bass * 0.35 + uBeat * 0.25)) : (rippleWave * 0.02);

    // 2. Parabolic 3D Liquid Splash Crown (Wall + 12 Spire Tendrils)
    float crownPower = isPlaying ? (0.42 + bass * 0.95 + uBeat * 0.85) : 0.08;
    float crownR = 0.28 + (isPlaying ? (bass * 0.06) : 0.0);
    float dr = abs(r - crownR);

    // 12 Spire droplets along crown rim
    float spires = pow(max(0.5 + 0.5 * sin(angle * 12.0 + sin(angle * 4.0 + t) * 1.2), 0.0), 2.5);
    float crownWall = exp(-dr * dr * 320.0) * (0.85 + spires * 1.45) * crownPower;

    // Heightfield normals for glossy liquid lighting
    float hC = crownWall + rippleBump;
    float hR = exp(-pow(abs(length(vec2(q.x + 0.005, q.y)) - crownR), 2.0) * 320.0) * (0.85 + spires * 1.45) * crownPower;
    float hU = exp(-pow(abs(length(vec2(q.x, q.y + 0.005)) - crownR), 2.0) * 320.0) * (0.85 + spires * 1.45) * crownPower;

    vec3 n = normalize(vec3((hC - hR) * 22.0, (hC - hU) * 22.0, 1.0));
    vec3 viewDir = normalize(vec3(-p.x, -p.y, 1.2));
    vec3 lightDir = normalize(vec3(0.20, 0.82, 0.55));

    // Glass/Water Fresnel & Specular
    float fresnel = pow(1.0 - max(dot(viewDir, n), 0.0), 3.5);
    vec3 halfDir = normalize(lightDir + viewDir);
    float spec = pow(max(dot(n, halfDir), 0.0), 48.0);

    // 3. Internal Refractive Golden Amber Light Core
    float innerDist = length(vec2(p.x * 1.2, (p.y + 0.02) * 2.2));
    float innerGlow = exp(-innerDist * innerDist * 14.0) * crownPower;
    vec3 refraction = amberGlow * innerGlow * 1.65;

    // Composite fluid
    col = mix(liquidBase, col, smoothstep(0.0, 0.75, r));
    col += refraction;

    // Glossy liquid highlights along crown rim
    float rimGlow = exp(-dr * 85.0) * (0.45 + spires * 0.85) * crownPower;
    col += iceHighlight * (spec * 0.85 + rimGlow * 0.65 + fresnel * 0.35);

    // 4. Airborne Water Droplet Splash Particles
    if (isPlaying && p.y > -0.05) {
        for (int layer = 0; layer < 2; layer++) {
            float fl = float(layer);
            vec2 dUv = vec2(p.x * (18.0 + fl * 6.0) + fl * 5.3, (p.y + 0.05) * (24.0 + fl * 8.0) - t * (3.5 + fl * 1.5));
            vec2 dId = floor(dUv);
            vec2 dF = fract(dUv) - 0.5;
            float dRnd = hash21(dId + vec2(fl * 17.3, 9.1));
            if (dRnd > 0.75) {
                vec2 dPos = dF - (vec2(hash21(dId + 2.1), hash21(dId + 8.4)) - 0.5) * 0.55;
                float dDist = length(dPos) * 14.0;
                float droplet = exp(-dDist * dDist * 1.8);
                float mask = smoothstep(-0.05, 0.45, p.y) * exp(-abs(p.x) * 2.2);
                col += mix(amberGlow, iceHighlight, fract(dRnd * 4.3)) * droplet * mask * crownPower * 0.85;
            }
        }
    }

    // Vignette
    float vig = 1.0 - dot((uv - 0.5) * 1.02, (uv - 0.5) * 1.02);
    col *= clamp(vig, 0.42, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 9: Photorealistic Golden Sky Lanterns 3D (Bose Clarity / Spaciousness + Floating Paper Lanterns)
// Mali-G31 optimized: Rounded dome paper lanterns + internal candle flame + 3D stardust & ocean reflections
const char* kSceneClarityLanterns = R"GLSL(
void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    float horizonY = 0.32;
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - horizonY);

    float t = uTime;
    float bass = uBass;
    float mid = uMid;
    float high = uHigh;

    // Audio reactivity
    float audioEnergy = clamp(bass * 1.2 + mid * 0.8 + high * 0.6 + uBeat * 0.8, 0.0, 2.0);
    bool isPlaying = audioEnergy > 0.02;

    // Deep midnight velvet cosmos
    vec3 col = mix(vec3(0.012, 0.008, 0.018), vec3(0.003, 0.004, 0.011), smoothstep(0.0, 0.8, p.y));

    // Warm horizon amber glow
    float horizonGlow = exp(-abs(p.y) * 8.5) * (0.35 + bass * 0.25 + uBeat * 0.25);
    col += vec3(0.18, 0.09, 0.028) * horizonGlow;

    // 1. Starry Night Sky (above horizon)
    if (p.y > 0.0) {
        vec2 suv = p * 28.0;
        vec2 sid = floor(suv);
        float sr = hash21(sid);
        if (sr > 0.94) {
            float tw = 0.55 + 0.45 * sin(t * 2.8 + sr * 40.0);
            float star = exp(-length(fract(suv) - 0.5) * 12.0) * tw * smoothstep(0.02, 0.25, p.y);
            col += vec3(0.85, 0.92, 1.25) * star * (0.55 + high * 0.65 + uBeat * 0.35);
        }
    }

    // 2. 3D Floating Paper Sky Lanterns (3 Parallax Layers with Rounded Domes & Candle Flames)
    const int kLayers = 3;
    for (int l = 0; l < kLayers; l++) {
        float fl = float(l);
        float depthFrac = fl / 2.0;
        float scaleX = mix(14.0, 4.2, depthFrac);
        float scaleY = mix(9.0, 2.8, depthFrac);
        // Constant monotonic rise speed per layer ensures 100% silky smooth vertical ascent without jumping
        float riseSpeed = mix(0.09, 0.24, depthFrac);

        float sway = sin(t * (0.24 + fl * 0.08) + p.y * 1.5 + fl * 2.1) * (0.02 + depthFrac * 0.04);
        vec2 gUv = vec2((p.x + sway) * scaleX + fl * 9.3, p.y * scaleY - t * riseSpeed + fl * 4.7);
        vec2 gid = floor(gUv);
        vec2 gf = fract(gUv) - 0.5;

        float rnd = hash21(gid + vec2(fl * 23.5, 5.1));
        if (rnd > 0.62) {
            float rnd2 = hash21(gid + vec2(17.3, fl * 11.1));
            vec2 center = vec2((rnd2 - 0.5) * 0.28, (hash21(gid + 3.9) - 0.5) * 0.24);
            vec2 q = gf - center;

            // Lantern dimensions
            float lanternW = mix(0.065, 0.115, rnd2);
            float lanternH = mix(0.095, 0.155, rnd2);

            // Rounded dome paper lantern shape (Soft rounded cap + tapered body)
            vec2 domeP = vec2(q.x * (1.0 + q.y * 0.45) / lanternW, (q.y - lanternH * 0.15) / lanternH);
            float domeDist = length(domeP);
            float paperBody = smoothstep(0.48, 0.12, domeDist);

            // Hot glowing candle flame at bottom center of lantern
            vec2 flameP = vec2(q.x / (lanternW * 0.45), (q.y + lanternH * 0.38) / (lanternH * 0.55));
            float flameCore = exp(-dot(flameP, flameP) * 4.5);

            // Soft radial ambient bloom halo
            float outerHalo = exp(-length(q / lanternW) * 1.8);

            // Cell border fade to avoid edge clipping
            float cellMask = smoothstep(0.48, 0.32, max(abs(gf.x), abs(gf.y)));

            // Audio-reactive flicker on candle light brightness (without changing position!)
            int lBand = int(mod(abs(gid.x + fl * 3.0), 8.0));
            float lSpec = isPlaying ? sampleSpec(lBand) : 0.0;
            float flicker = 0.85 + 0.15 * sin(t * (5.0 + rnd * 6.0) + rnd2 * 30.0) + lSpec * 0.45 + uBeat * 0.35;

            vec3 warmAmber = mix(vec3(1.65, 0.65, 0.12), vec3(1.95, 1.25, 0.32), clamp(rnd2 + lSpec * 0.4, 0.0, 1.0));
            vec3 hotFlame = vec3(2.30, 1.85, 0.95) * (1.0 + uBeat * 0.30);

            vec3 lanternCol = warmAmber * (paperBody * 1.15 + outerHalo * 0.45)
                            + hotFlame * flameCore * 1.85;

            float layerGain = mix(0.55, 1.15, depthFrac);
            col += lanternCol * cellMask * flicker * layerGain;
        }
    }

    // 3. Mirror Water Reflection (below horizon)
    if (p.y < 0.0) {
        float seaY = -p.y;
        float refDist = exp(-seaY * 6.5);
        vec3 seaBase = vec3(0.005, 0.008, 0.018);
        vec3 refGlow = vec3(0.45, 0.22, 0.08) * refDist * (0.55 + bass * 0.45 + uBeat * 0.35);

        col = mix(col, seaBase + refGlow, smoothstep(0.0, 0.05, seaY));
    }

    // Subtle lightning wash if Storm weather overlay is enabled
    col += vec3(0.35, 0.52, 0.88) * uLightning * 0.22;

    float vig = 1.0 - dot((uv - 0.5) * 1.02, (uv - 0.5) * 1.02);
    col *= clamp(vig, 0.45, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 10: Neon Prism Highway 3D (Bose Panaray x Cadillac CT-6 Midnight Road, Cobalt Runway Lights & Triangular LED Portals)
const char* kScenePrismHighway = R"GLSL(
float phSdSegment(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-5), 0.0, 1.0);
    return length(pa - ba * h);
}

void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    float horizonY = 0.41;
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - horizonY);

    float t = uTime;
    float bass = uBass;
    float mid = uMid;
    float high = uHigh;

    // Always move smoothly forward down the highway (monotonic camZ — never reverses on bass drop!)
    float camZ = t * 11.2;
    float curveAmp = sin(t * 0.22) * 0.032;

    vec3 col = vec3(0.002, 0.004, 0.012);

    // 1. Deep Starry Sapphire Night Cosmos Sky (above horizon)
    if (p.y >= 0.0) {
        float skyT = clamp(p.y / (1.0 - horizonY), 0.0, 1.0);
        vec3 horizonGlow = vec3(0.018, 0.026, 0.068) * (1.0 + bass * 0.30 + uBeat * 0.35);
        vec3 midCosmos = vec3(0.008, 0.016, 0.056);
        vec3 zenith = vec3(0.002, 0.004, 0.018);
        col = mix(horizonGlow, midCosmos, smoothstep(0.0, 0.45, skyT));
        col = mix(col, zenith, smoothstep(0.42, 1.0, skyT));

        // Sapphire Milky Way nebula clouds
        float neb1 = fbm2(vec2(p.x * 2.4 + t * 0.012, skyT * 3.4 - t * 0.006));
        float neb2 = fbm2(vec2(p.x * 4.6 - t * 0.008, skyT * 5.2));
        col += vec3(0.05, 0.14, 0.44) * smoothstep(0.36, 0.82, neb1) * (0.45 + 0.55 * skyT) * (1.0 + mid * 0.35);
        col += vec3(0.08, 0.22, 0.55) * smoothstep(0.50, 0.88, neb2) * skyT * 0.45 * (1.0 + high * 0.40);

        // Crisp multi-scale twinkling starfield
        for (int sl = 0; sl < 2; sl++) {
            float sc = (sl == 0) ? 75.0 : 145.0;
            vec2 stUv = vec2(p.x * sc, p.y * sc + float(sl) * 19.3);
            vec2 sid = floor(stUv);
            vec2 sf = fract(stUv) - 0.5;
            float sr = hash21(sid + float(sl) * 37.1);
            if (sr > 0.945) {
                float sd = length(sf - (vec2(hash21(sid + 1.7), hash21(sid + 5.3)) - 0.5) * 0.5);
                float tw = 0.55 + 0.45 * sin(t * (2.5 + sr * 6.0) + sr * 50.0);
                float star = exp(-sd * (18.0 + float(sl) * 8.0)) * tw * smoothstep(0.02, 0.20, skyT);
                vec3 sCol = mix(vec3(0.65, 0.85, 1.55), vec3(1.35, 1.45, 1.75), fract(sr * 17.3));
                col += sCol * star * (0.75 + high * 0.65 + uBeat * 0.35);
            }
        }

        // Distant dark mountain ridge silhouette with subtle red observatory beacons
        float ridgeH = 0.022 + 0.045 * noise(vec2(p.x * 3.2 + 1.4, 2.7)) * smoothstep(0.08, 0.65, abs(p.x));
        if (p.y < ridgeH) {
            col = vec3(0.005, 0.007, 0.015);
        }
        // Twin red radar beacons pulse on kicks
        vec2 beaconL = vec2(-0.56, 0.072);
        vec2 beaconR = vec2(0.52, 0.068);
        float bBlink = 0.55 + 0.45 * sin(t * 2.4) + uBeat * 0.85;
        col += vec3(1.45, 0.16, 0.14) * (exp(-length(p - beaconL) * 110.0) + exp(-length(p - beaconR) * 110.0)) * bBlink * 0.55;
    } else {
        // 2. Endless Midnight Asphalt Highway with Cobalt Runway Lights & Reflections
        float depthY = max(-p.y, 0.003);
        float z = 1.65 / depthY;
        float fog = exp(-z * 0.026);

        float roadCenter = curveAmp * z * 0.18;
        float rx = (p.x - roadCenter) * (z * 0.34);
        float wz = camZ + z;

        // Subtle asphalt grain + wet center sheen
        float grain = noise(vec2(rx * 5.5, wz * 0.45)) * 0.35 + noise(vec2(rx * 16.0, wz * 1.4)) * 0.15;
        float inRoad = smoothstep(2.45, 2.25, abs(rx));
        vec3 asphalt = vec3(0.014, 0.017, 0.026) * (0.75 + grain * 0.55);
        vec3 shoulder = vec3(0.005, 0.007, 0.014);
        col = mix(shoulder, asphalt, inRoad);

        // Crisp glowing white dashed center lane divider pulses on beat
        float dash = step(0.44, fract(wz * 0.095));
        float centerLine = smoothstep(0.085, 0.022, abs(rx)) * dash;
        col += vec3(1.15, 1.28, 1.55) * centerLine * (0.78 + bass * 0.35 + uBeat * 0.45) * fog;

        // Faint white outer road lane edge lines
        float outerLine = smoothstep(0.07, 0.02, abs(abs(rx) - 2.08));
        col += vec3(0.28, 0.40, 0.72) * outerLine * (0.42 + mid * 0.30) * fog;

        // Rhythmic Runway Ground Lights: each lamp flashes & shimmers to its own frequency band!
        float lampPeriod = 7.5;
        float lampIdx = floor(wz / lampPeriod);
        int lampBand = int(mod(abs(lampIdx), 8.0));
        float lampE = sampleSpec(lampBand);
        float localZ = fract(wz / lampPeriod) - 0.5;
        float sideDistX = abs(abs(rx) - 2.38);
        float lampCore = exp(-(sideDistX * sideDistX * 14.0 + localZ * localZ * 62.0));
        float lampPool = exp(-(sideDistX * sideDistX * 2.2 + localZ * localZ * 10.0));
        float beamPulse = 0.72 + 0.22 * sin(lampIdx * 0.9 - t * 3.0) + lampE * 1.15 + uBeat * 0.60;
        vec3 cobalt = mix(vec3(0.20, 0.55, 1.85), vec3(0.25, 1.25, 1.95), clamp(lampE, 0.0, 1.0));
        cobalt = mix(cobalt, vec3(0.95, 0.35, 1.95), clamp(high * 0.55 * fract(abs(lampIdx) * 0.37), 0.0, 0.60));
        vec3 cobaltHot = vec3(0.95, 1.35, 2.15);
        col += (cobalt * lampPool * 0.58 + cobaltHot * lampCore * 1.50) * beamPulse * fog;

        // Wet horizon sheen
        col = mix(vec3(0.008, 0.014, 0.036), col, fog);
    }

    // 3. Giant Rotating Triangular Neon LED Prism Portals (always gliding forward; prisms flash & shimmer to frequencies!)
    const int kPortals = 6;
    float portalSpacing = 14.5;
    float basePortalIdx = floor(camZ / portalSpacing);
    for (int i = 0; i < kPortals; i++) {
        float pIdx = basePortalIdx + float(i) + 1.0;
        float pz = pIdx * portalSpacing - camZ;
        if (pz < 1.8 || pz > 96.0) continue;

        float invZ = 1.65 / pz;
        float centerOffsetX = curveAmp * pz * 0.18;
        vec2 anchor = vec2(centerOffsetX, 0.065 * invZ);
        float radius = 1.48 * invZ;
        float roadFloorY = -0.50 * invZ;
        float bound = radius * 1.24 + 0.04;

        bool isAbove = (p.y >= roadFloorY - 0.02);
        vec2 evalP = isAbove ? p : vec2(p.x, roadFloorY + (roadFloorY - p.y) * 0.92);
        // Only reflect the 3 nearest portals, and cull pixels outside each portal's bounding box!
        if (!isAbove && i >= 3) continue;
        if (abs(evalP.x - anchor.x) > bound || abs(evalP.y - anchor.y) > bound) continue;

        float pFog = exp(-pz * 0.026) * smoothstep(1.8, 4.2, pz);
        float angle = pIdx * 0.48 + sin(t * 0.35 + pIdx * 0.25) * 0.24;

        // 3 equilateral triangle vertices in screen space
        vec2 v0 = anchor + vec2(cos(angle + 1.5708), sin(angle + 1.5708)) * radius;
        vec2 v1 = anchor + vec2(cos(angle + 3.6652), sin(angle + 3.6652)) * radius;
        vec2 v2 = anchor + vec2(cos(angle + 5.7596), sin(angle + 5.7596)) * radius;

        float dTri = min(
            phSdSegment(evalP, v0, v1),
            min(phSdSegment(evalP, v1, v2), phSdSegment(evalP, v2, v0))
        );

        // Map each prism portal to its own frequency band so portals blink & shimmer across the spectrum!
        int pBand = int(mod(abs(pIdx), 8.0));
        float pBandE = sampleSpec(pBand);
        float prismShift = fract(abs(pIdx) * 0.21 + pBandE * 0.45 + mid * 0.25);
        vec3 prismColA = vec3(0.20, 0.62, 1.92); // Electric Cobalt
        vec3 prismColB = vec3(0.18, 1.48, 1.88); // Neon Cyan
        vec3 prismColC = vec3(1.12, 0.38, 1.95); // Ultraviolet Magenta
        vec3 prismTint = mix(prismColA, prismColB, smoothstep(0.0, 0.55, prismShift));
        prismTint = mix(prismTint, prismColC, smoothstep(0.50, 1.0, prismShift) * (0.30 + pBandE * 0.70));
        vec3 neonWhite = mix(vec3(1.42, 1.66, 2.02), vec3(1.75, 1.92, 2.20), clamp(pBandE * 0.6 + uBeat * 0.5, 0.0, 1.0));
        float waveHighlight = 0.68 + 0.18 * sin(pIdx * 0.85 - t * 3.8) + pBandE * 1.25 + uBeat * 0.75;

        if (isAbove) {
            float barW = max(0.030 * invZ, 0.0018);
            float xc = dTri / barW;
            float core = 1.0 / (1.0 + xc * xc * 1.35);
            float xh = dTri / (barW * 4.8);
            float halo = 1.0 / (1.0 + xh * xh * 1.5);
            float aboveRoad = smoothstep(roadFloorY - 0.015, roadFloorY + 0.02, p.y);

            col += (neonWhite * core * 1.15 + prismTint * halo * 0.58) * aboveRoad * pFog * waveHighlight;
        } else {
            float refW = max(0.055 * invZ, 0.004);
            float xr = dTri / (refW * 3.2);
            float refGlow = 1.0 / (1.0 + xr * xr * 1.6);
            float roadMask = smoothstep(2.45, 1.4, abs((p.x - centerOffsetX) * (1.65 / max(-p.y, 0.003)) * 0.34));
            col += mix(vec3(0.45, 0.72, 1.55), prismTint, 0.65) * refGlow * roadMask * 0.34 * pFog * waveHighlight;
        }
    }

    col += vec3(0.35, 0.55, 0.95) * uLightning * 0.28;
    float vig = 1.0 - dot((uv - 0.5) * 1.04, (uv - 0.5) * 1.04);
    col *= clamp(vig, 0.44, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 3: Abyssal Garden 3D (Crystal-Clear Tropical Reef, Golden Caustics, Sunbeams, Coral Seagrass & Fish School)
const char* kSceneAbyssalGarden = R"GLSL(
float agCaustic(vec2 uv, float t) {
    float n1 = noise(uv * 3.2 + vec2(t * 0.45, -t * 0.36));
    float n2 = noise(uv * 4.8 - vec2(t * 0.40, t * 0.52) + vec2(n1 * 1.35));
    float ridge = 1.0 - abs(n1 - n2) * 2.55;
    return pow(clamp(ridge, 1e-4, 1.0), 4.5);
}

// Smooth undulating seabed heightfield with shallow left/right coral reef banks & sandy center channel
float agFloorHeight(vec2 xz) {
    float channel = smoothstep(2.6, 11.5, abs(xz.x - sin(xz.y * 0.065) * 2.4));
    float dunes = (noise(xz * 0.14) - 0.5) * 1.45 + (noise(xz * 0.42 + vec2(3.1, 7.4)) - 0.5) * 0.38;
    float reefMounds = channel * (2.6 + (noise(xz * 0.30 + vec2(9.2, 1.7)) - 0.35) * 2.2);
    return -5.2 + dunes + reefMounds;
}

vec3 agFloorNormal(vec2 xz) {
    const float e = 0.14;
    float hL = agFloorHeight(xz - vec2(e, 0.0));
    float hR = agFloorHeight(xz + vec2(e, 0.0));
    float hD = agFloorHeight(xz - vec2(0.0, e));
    float hU = agFloorHeight(xz + vec2(0.0, e));
    return normalize(vec3(hL - hR, 2.0 * e, hD - hU));
}

// Delicate low-profile swaying seagrass cluster hugging ONLY the bottom reef edge (zero cell overflow!)
void agApplySeagrass(inout vec3 col, vec2 p, vec2 uv, float layer, float t) {
    // Strictly keep plants low (bottom 12%..28% of screen) so the ocean view stays crystal-clear and open!
    if (uv.y > 0.34) return;
    float cols = mix(18.0, 12.0, layer);
    float scroll = t * mix(0.035, 0.065, layer) + layer * 4.7;
    float xCoord = p.x * cols + scroll;
    float id = floor(xCoord);
    float fx = fract(xCoord) - 0.5;
    float rnd = hash21(vec2(id, layer * 23.1 + 3.7));

    // Cluster seagrass mainly on left/right reef margins, leaving center sandy path clear
    float edgeMask = smoothstep(0.18, 0.68, abs(p.x));
    if (rnd < mix(0.76, 0.34, edgeMask)) return;

    float bladeH = mix(0.10, 0.25, fract(rnd * 7.3)) * (0.65 + 0.35 * edgeMask);
    if (uv.y > bladeH) return;

    float yFrac = clamp(uv.y / max(bladeH, 0.01), 0.0, 1.0);
    // Clamped gentle sway so blade NEVER crosses its horizontal cell boundary (eliminates vertical seam lines!)
    float sway = sin(t * 1.15 + id * 1.9 + yFrac * 3.2) * (0.14 * yFrac * yFrac);
    float dx = fx - sway;
    float bladeW = mix(0.075, 0.010, yFrac) * mix(0.75, 1.0, layer);

    // Dual curved ribbon leaves per tuft (kept tightly within |fx| < 0.42)
    float dx2 = fx - (sway * 0.85 + 0.14 * yFrac * (rnd > 0.5 ? 1.0 : -1.0));
    float blade1 = smoothstep(bladeW, bladeW * 0.25, abs(dx));
    float blade2 = smoothstep(bladeW * 0.82, bladeW * 0.20, abs(dx2)) * step(yFrac, 0.82);
    float mask = clamp(max(blade1, blade2), 0.0, 1.0) * smoothstep(1.0, 0.82, yFrac);
    if (mask < 0.01) return;

    // Rich sunlit emerald-olive kelp & coral-tip palette
    vec3 baseGreen = mix(vec3(0.018, 0.095, 0.070), vec3(0.035, 0.165, 0.095), layer);
    vec3 tipLit = mix(vec3(0.12, 0.48, 0.34), vec3(0.42, 0.52, 0.16), fract(rnd * 13.7));
    vec3 grassCol = mix(baseGreen, tipLit, yFrac * 0.82);
    // Subtle bioluminescent aqua rim on sunlit tips
    grassCol += vec3(0.08, 0.42, 0.48) * pow(max(yFrac, 1e-4), 2.5) * 0.35;

    float depthFade = mix(0.58, 0.90, layer);
    col = mix(col, grassCol, mask * depthFade);
}

// Crisp tropical fish silhouette (streamlined body + V-fork tail fin + sunlit dorsal rim)
float agFishMask(vec2 p, vec2 center, float scale, float dir, float t, float phase, out float dorsalLit) {
    vec2 q = (p - center) / scale;
    q.x *= dir;
    // Gentle tail-wag swim oscillation
    q.y += sin(t * 7.5 + phase - q.x * 5.0) * 0.06 * smoothstep(0.0, -0.9, q.x);

    // Tapered teardrop fish body
    float bodyH = 0.26 * sqrt(max(1.0 - clamp((q.x - 0.05) * 1.12, -1.0, 1.0) * clamp((q.x - 0.05) * 1.12, -1.0, 1.0), 1e-4));
    float body = smoothstep(bodyH + 0.03, bodyH - 0.03, abs(q.y)) * step(-0.78, q.x) * step(q.x, 0.92);

    // Forked V-tail fin
    float tailX = clamp((-q.x - 0.65) / 0.55, 0.0, 1.0);
    float tailHalfH = mix(0.05, 0.30, tailX);
    float tailNotch = smoothstep(0.04, 0.14, abs(q.y)) + (1.0 - smoothstep(0.55, 0.95, tailX));
    float tail = smoothstep(tailHalfH + 0.03, tailHalfH - 0.02, abs(q.y))
               * step(q.x, -0.64) * step(-1.22, q.x) * clamp(tailNotch, 0.0, 1.0);

    dorsalLit = smoothstep(-0.04, 0.22, q.y);
    return clamp(max(body, tail), 0.0, 1.0);
}

void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);
    float t = uTime;

    // Gentle forward scuba glide through a crystal-clear tropical reef channel
    float swimZ = t * 1.35;
    vec3 ro = vec3(sin(swimZ * 0.065) * 1.85, -2.65 + sin(t * 0.32) * 0.22, swimZ);
    vec3 lookTarget = vec3(sin((swimZ + 14.0) * 0.065) * 1.85, -2.35 + cos(t * 0.24) * 0.14, swimZ + 14.0);
    vec3 fwd = normalize(lookTarget - ro);
    vec3 right = normalize(cross(fwd, vec3(0.0, 1.0, 0.0)));
    vec3 up = cross(right, fwd);
    vec3 rd = normalize(fwd * 1.28 + right * p.x + up * p.y);

    vec3 sunDir = normalize(vec3(0.18, 0.91, 0.36));

    // Crystal-clear deep ocean water background gradient (rich sapphire-cobalt depth -> glowing turquoise canopy)
    vec3 abyssCol = vec3(0.008, 0.048, 0.108);
    vec3 midWaterCol = vec3(0.016, 0.145, 0.265);
    vec3 shallowCol = vec3(0.045, 0.38, 0.54);
    float upGrad = clamp(rd.y * 1.45 + 0.45, 0.0, 1.0);
    vec3 bgWater = mix(abyssCol, midWaterCol, smoothstep(0.0, 0.55, upGrad));
    bgWater = mix(bgWater, shallowCol, smoothstep(0.50, 1.0, upGrad));
    // Warm sunlit aqua scatter around sun direction
    float sunAlign = max(dot(rd, sunDir), 0.0);
    bgWater += vec3(0.09, 0.38, 0.48) * pow(max(sunAlign, 1e-4), 5.0) * 0.65;

    vec3 col = bgWater;

    // 1. Sparkling Rippled Ocean Surface Above (Snell's Window + Crisp Wave Glints)
    if (rd.y > 0.03) {
        float surfDist = -ro.y / rd.y;
        if (surfDist > 0.0 && surfDist < 85.0) {
            vec3 sp = ro + rd * surfDist;
            float w1 = noise(sp.xz * 0.48 + vec2(t * 0.42, -t * 0.28));
            float w2 = noise(sp.xz * 1.15 - vec2(t * 0.55, t * 0.38));
            float wave = (w1 * 0.62 + w2 * 0.38) - 0.5;
            vec3 surfN = normalize(vec3(wave * 0.36, -1.0, (w2 - 0.5) * 0.36));
            float ci = clamp(dot(rd, -surfN), 0.0, 1.0);
            float snell = smoothstep(0.28, 0.68, ci);

            vec3 skyThrough = vec3(0.16, 0.68, 0.88) * (0.78 + wave * 1.25)
                            + vec3(1.25, 1.18, 0.92) * pow(max(dot(refract(rd, surfN, 1.33), sunDir), 1e-4), 32.0) * 1.65;
            vec3 surfReflect = mix(midWaterCol * 1.25, vec3(0.08, 0.46, 0.62), smoothstep(-0.2, 0.3, wave));
            vec3 surfCol = mix(surfReflect, skyThrough, snell);
            float surfFade = exp(-surfDist * 0.042);
            col = mix(bgWater, surfCol, surfFade);
        }
    }

    // 2. Smooth 3D Sunlit Sand & Coral Reef Seabed (24-step heightfield intersection — zero hard cliff cutoffs!)
    float hitDist = 90.0;
    bool hitFloor = false;
    if (rd.y < 0.14) {
        float tMarch = 1.6;
        float prevH = 1.0;
        for (int i = 0; i < 24; i++) {
            vec3 pos = ro + rd * tMarch;
            float hDiff = pos.y - agFloorHeight(pos.xz);
            if (hDiff < 0.06) {
                // Linear refinement step for razor-smooth terrain silhouettes
                float frac = clamp(prevH / max(prevH - hDiff, 0.001), 0.0, 1.0);
                hitDist = tMarch - (1.0 - frac) * max(tMarch * 0.075, 0.35);
                hitFloor = true;
                break;
            }
            prevH = hDiff;
            tMarch += clamp(hDiff * 0.68, 0.42, 3.2);
            if (tMarch > 52.0) break;
        }
    }

    if (hitFloor) {
        vec3 hp = ro + rd * hitDist;
        vec3 n = agFloorNormal(hp.xz);
        float slope = 1.0 - clamp(n.y, 0.0, 1.0);

        // Warm ivory-gold rippled sand floor in channel + rocky coral banks on sides
        float sandRipple = sin(hp.z * 3.8 + noise(hp.xz * 0.65) * 4.0) * 0.5 + 0.5;
        vec3 sandAlb = mix(vec3(0.32, 0.36, 0.34), vec3(0.62, 0.56, 0.42), 0.55 + 0.45 * sandRipple);
        vec3 rockAlb = mix(vec3(0.06, 0.11, 0.14), vec3(0.16, 0.22, 0.20), noise(hp.xz * 0.55));

        float reefZone = smoothstep(2.4, 7.2, abs(hp.x - sin(hp.z * 0.065) * 2.4));
        vec3 alb = mix(sandAlb, rockAlb, clamp(reefZone * 0.72 + slope * 0.85, 0.0, 1.0));

        // Vibrant natural coral & sea-anemone colonies clustered on the reef banks
        float cNoise = noise(hp.xz * 0.52 + vec2(4.1, 8.7));
        float coralPatch = smoothstep(0.58, 0.78, cNoise) * reefZone * smoothstep(0.25, 0.85, n.y);
        float cPick = noise(hp.xz * 0.24 + vec2(1.9, 3.3));
        vec3 coralCol = mix(vec3(0.92, 0.36, 0.18), vec3(0.84, 0.22, 0.54), smoothstep(0.35, 0.68, cPick));
        coralCol = mix(coralCol, vec3(0.18, 0.72, 0.48), smoothstep(0.70, 0.88, cPick));
        alb = mix(alb, coralCol, coralPatch * 0.78);

        // Crisp shimmering underwater sun caustics projected onto sand & coral
        vec2 cUv = hp.xz * 0.115 - sunDir.xz * (hp.y * 0.12);
        float cR = agCaustic(cUv + vec2(0.009, 0.005), t * 0.55);
        float cB = agCaustic(cUv - vec2(0.009, 0.005), t * 0.55);
        vec3 caust = vec3(cR * 1.05, (cR + cB) * 0.62, cB * 0.95);

        float ndl = max(dot(n, sunDir), 0.0);
        float caustBoost = 2.25 + uBass * 1.45 + uBeat * 1.20;
        vec3 sunLight = vec3(0.85, 1.25, 1.32) * ndl * (0.34 + caust * caustBoost);
        vec3 ambLight = vec3(0.05, 0.22, 0.34) * (0.45 + 0.55 * n.y);
        vec3 lit = alb * (sunLight + ambLight) + coralCol * coralPatch * (0.14 + uHigh * 0.35 + uBeat * 0.25);

        // Smooth crystal-clear Beer-Lambert blue-teal depth attenuation (never washed-out grey!)
        vec3 atten = exp(-vec3(0.088, 0.042, 0.032) * hitDist);
        vec3 fogTarget = mix(abyssCol, midWaterCol, smoothstep(0.0, 0.6, upGrad));
        col = mix(fogTarget, lit, atten);
    }

    // 3. Shimmering School of Tropical Reef Fish Gliding Across Mid-Depth
    for (int fi = 0; fi < 9; fi++) {
        float fIdx = float(fi);
        float dir = (mod(fIdx, 2.0) < 0.5) ? 1.0 : -1.0;
        float speed = mix(0.085, 0.135, fract(fIdx * 0.37)) * (1.0 + uMid * 0.45 + uBeat * 0.55);
        float fx = mod(t * speed + fIdx * 0.31, 2.8) - 1.4;
        if (dir < 0.0) fx = -fx;
        float fy = -0.04 + sin(t * 0.55 + fIdx * 1.7) * 0.13 + (fract(fIdx * 0.61) - 0.5) * 0.24;
        float scale = mix(0.022, 0.042, fract(fIdx * 0.73));
        float dorsal = 0.0;
        float fm = agFishMask(p, vec2(fx, fy), scale, dir, t, fIdx * 2.3, dorsal);
        if (fm > 0.01) {
            vec3 fishDark = vec3(0.02, 0.14, 0.24);
            vec3 fishLit = mix(vec3(0.18, 0.78, 0.92), vec3(1.12, 0.78, 0.24), step(0.62, fract(fIdx * 0.43)));
            vec3 fishCol = mix(fishDark, fishLit, dorsal * 0.85);
            col = mix(col, fishCol, fm * 0.82);
        }
    }

    // 4. Crisp Volumetric Diagonal Sunbeams Streaming Down Through Crystal Water
    float rayProj = p.x * 2.4 - p.y * 0.85;
    float r1 = fbm2(vec2(rayProj + t * 0.11, p.y * 0.45 - t * 0.06));
    float r2 = noise(vec2(rayProj * 2.1 - t * 0.15, p.y * 0.38 + 2.7));
    float beam = pow(max(smoothstep(0.38, 0.84, r1 * 0.62 + r2 * 0.48), 1e-4), 2.4);
    float beamVert = smoothstep(-0.48, 0.48, p.y);
    col += vec3(0.16, 0.72, 0.88) * beam * beamVert * (0.34 + 0.36 * sunAlign * sunAlign + uBass * 0.45 + uBeat * 0.55);

    // 5. Delicate Low-Profile Swaying Seagrass Along Bottom Reef Margins (2 clean depth layers)
    agApplySeagrass(col, p, uv, 0.0, t);
    agApplySeagrass(col, p, uv, 1.0, t);

    // Subtle cinema underwater vignette
    float vig = 1.0 - dot((uv - 0.5) * 1.06, (uv - 0.5) * 1.06);
    col *= clamp(vig, 0.48, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 4: Aurora Lake 3D (Volumetric Northern Lights + Alpine Ridge + Mirror Water Ripples)
const char* kSceneAuroraLake = R"GLSL(
vec3 renderAuroraSky(vec2 p, float yNorm, float t) {
    vec3 sky = mix(vec3(0.018, 0.032, 0.072), vec3(0.009, 0.015, 0.036), yNorm);

    // Stars
    vec2 suv = p * 36.0;
    float sr = hash21(floor(suv));
    if (sr > 0.948) {
        float star = smoothstep(0.08, 0.01, length(fract(suv) - 0.5)) * (0.55 + 0.45 * sin(uTime * 2.5 + sr * 25.0));
        sky += vec3(0.88, 0.96, 1.25) * star * 0.78;
    }

    // 3 undulating volumetric aurora curtains (smooth drift, colors & glow shimmer per frequency range!)
    int xBand = int(clamp((p.x / 1.8 + 0.5) * 8.0, 0.0, 7.0));
    float xSpec = sampleSpec(xBand);
    for (float i = 0.0; i < 3.0; i++) {
        float fi = i * 1.42;
        float wave = sin(p.x * (1.7 + i * 0.45) + t * (1.05 + i * 0.28) + fi) * 0.13
                   + sin(p.x * 3.5 - t * 0.75 + fi) * 0.045;
        float center = 0.44 + i * 0.11 + wave;
        float band = exp(-abs(yNorm - center) * (5.2 - i * 0.7));
        float curtain = fbm3(vec2(p.x * (2.5 + i) + t * 0.42, yNorm * 1.6 - t * 0.32));
        float layerAudio = (i < 0.5) ? (uBass * 0.55 + uSpecA.x * 0.45)
                         : (i < 1.5) ? (uMid * 0.55 + uSpecA.w * 0.45)
                         : (uHigh * 0.55 + uSpecB.z * 0.45);
        float power = band * smoothstep(0.26, 0.84, curtain) * (1.0 + layerAudio * 0.70 + xSpec * 0.35 + uBeat * 0.45);

        vec3 cLow = mix(vec3(0.0, 1.35, 0.68), vec3(0.0, 1.18, 1.55), clamp(i * 0.42 + xSpec * 0.35, 0.0, 1.0));
        vec3 cHigh = mix(vec3(0.68, 0.22, 1.25), vec3(1.15, 0.28, 1.65), clamp(uBeat * 0.65 + uHigh * 0.45, 0.0, 1.0));
        vec3 ribbon = mix(cLow, cHigh, clamp((yNorm - center + 0.10) * 3.4, 0.0, 1.0));
        sky += ribbon * power * 0.65;
    }
    return sky;
}

void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);
    float t = uTime * 0.22;
    float shoreY = 0.29;

    vec3 col;
    if (uv.y >= shoreY) {
        float skyY = (uv.y - shoreY) / (1.0 - shoreY);
        col = renderAuroraSky(p, skyY, t);

        // Dark alpine mountain silhouette right above the lake
        float ridge = shoreY + 0.085 * abs(sin(p.x * 1.9 + 0.8))
                    + 0.032 * sin(p.x * 5.2) + 0.018 * noise(vec2(p.x * 9.0, 1.0));
        if (uv.y < ridge) {
            col = mix(col * 0.25, vec3(0.012, 0.02, 0.036), 0.85);
        }
    } else {
        // Real-time rippling lake reflection of the aurora sky!
        float waterDepth = (shoreY - uv.y) / shoreY;
        float ripple = sin(uv.y * 120.0 - uTime * 2.8 + noise(vec2(p.x * 14.0, uv.y * 22.0)) * 4.0) * 0.014 * waterDepth;
        vec2 reflP = vec2(p.x + ripple * 2.2, uv.y);
        float reflSkyY = clamp(waterDepth * 0.92 + ripple, 0.0, 1.0);
        col = renderAuroraSky(reflP, reflSkyY, t) * (0.64 - waterDepth * 0.22);
        col += vec3(0.0, 0.05, 0.08) * waterDepth;
    }

    // Subtle shoreline mist glow
    col += vec3(0.08, 0.28, 0.36) * exp(-abs(uv.y - shoreY) * 45.0) * 0.35;

    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 5: Abyssal Bioluminescent Ocean (Underwater God-Rays + Caustics + Deep Glow)
const char* kSceneAbyssalOcean = R"GLSL(
void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);
    float t = uTime * 0.35;

    // Deep midnight ocean depth gradient
    vec3 deepAbyss = vec3(0.012, 0.032, 0.068);
    vec3 twilightSea = vec3(0.018, 0.14, 0.24);
    vec3 col = mix(deepAbyss, twilightSea, smoothstep(0.0, 1.05, uv.y));

    // Volumetric underwater sunlight/moonlight god-rays shimmer across frequency bands
    int seaBand = int(clamp(uv.x * 8.0, 0.0, 7.0));
    float seaSpec = sampleSpec(seaBand);
    float rayX = p.x * 2.8 + (1.0 - uv.y) * 0.65;
    float rays1 = fbm(vec2(rayX + t * 0.18, uv.y * 0.55 - t * 0.12));
    float rays2 = fbm3(vec2(rayX * 1.9 - t * 0.22, uv.y * 0.45 + 3.1));
    float shaft = pow(max(smoothstep(0.32, 0.86, rays1 * 0.6 + rays2 * 0.55), 1e-4), 2.1) * smoothstep(0.05, 0.95, uv.y);
    vec3 rayCol = mix(vec3(0.08, 0.78, 1.15), vec3(0.24, 1.18, 1.55), clamp(seaSpec * 0.65 + uBeat * 0.35, 0.0, 1.0));
    col += rayCol * shaft * (0.72 + uMid * 0.35 + seaSpec * 0.55 + uBeat * 0.35);

    // Shimmering water surface caustics near top
    float surfaceWave = fbm3(vec2(p.x * 5.0 + t * 0.5, t * 0.4));
    float causticBand = exp(-abs(1.0 - uv.y) * 5.2) * smoothstep(0.35, 0.85, surfaceWave);
    col += vec3(0.35, 1.25, 1.45) * causticBand * (0.85 + uHigh * 0.45 + uBeat * 0.40);

    // Soft bioluminescent deep-sea jellyfish-like ambient pulse
    vec2 bioPos = vec2(sin(t * 0.45) * 0.38, 0.42 + cos(t * 0.32) * 0.12);
    float dBio = length(p - bioPos);
    col += vec3(0.0, 1.05, 0.95) * exp(-dBio * 3.8) * (0.28 + uBass * 0.50 + uBeat * 0.55);
    vec2 bioPos2 = vec2(cos(t * 0.38 + 2.0) * 0.45, 0.32 + sin(t * 0.28) * 0.10);
    col += vec3(0.55, 0.25, 1.25) * exp(-length(p - bioPos2) * 4.2) * (0.22 + uHigh * 0.45 + uMid * 0.35);

    float vig = 1.0 - dot((uv - 0.5) * 1.15, (uv - 0.5) * 1.15);
    col *= clamp(vig, 0.40, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 6: Orbital Planet 3D (Analytical 60 FPS Flying Ringed Exoplanet + Oceans, Clouds, Night City Lights, Rings & Moon)
const char* kSceneOrbitalPlanet = R"GLSL(
vec2 opRaySphere(vec3 ro, vec3 rd, vec3 center, float rad) {
    vec3 oc = ro - center;
    float b = dot(oc, rd);
    float c = dot(oc, oc) - rad * rad;
    float h = b * b - c;
    if (h < 0.0) return vec2(-1.0);
    h = sqrt(h);
    return vec2(-b - h, -b + h);
}

vec3 opSpaceBg(vec3 dir, float t) {
    vec3 col = vec3(0.010, 0.016, 0.036);
    vec2 sph = vec2(atan(dir.z, dir.x), asin(clamp(dir.y, -1.0, 1.0)));
    float gal = exp(-abs(dir.y * 0.78 - dir.x * 0.36 + 0.12) * 3.6);
    float n1 = fbm2(sph * vec2(2.4, 3.8) + vec2(t * 0.015, 0.0));
    float n2 = fbm2(sph * vec2(4.2, 5.6) - vec2(t * 0.01, 2.3));
    col += vec3(0.04, 0.28, 0.58) * pow(max(smoothstep(0.26, 0.85, n1), 1e-4), 1.8) * (0.28 + gal * 0.78);
    col += vec3(0.32, 0.12, 0.58) * pow(max(smoothstep(0.32, 0.88, n2), 1e-4), 2.0) * (0.22 + gal * 0.65);

    vec2 sg1 = sph * vec2(30.0, 30.0);
    float r1 = hash21(floor(sg1));
    if (r1 > 0.928) {
        float tw = 0.65 + 0.35 * sin(t * 2.4 + r1 * 60.0);
        float st = smoothstep(0.11, 0.01, length(fract(sg1) - 0.5)) * tw;
        vec3 sCol = mix(vec3(0.76, 0.90, 1.32), vec3(1.32, 1.08, 0.78), fract(r1 * 13.7));
        col += sCol * st * 0.95;
    }
    vec2 sg2 = sph * vec2(62.0, 62.0) + vec2(7.3, 19.1);
    float r2 = hash21(floor(sg2));
    if (r2 > 0.952) {
        float st = smoothstep(0.12, 0.015, length(fract(sg2) - 0.5));
        col += vec3(0.78, 0.88, 1.15) * st * 0.52;
    }
    return col;
}

vec4 opRingSample(vec3 hitP, vec3 ringN, vec3 sunDir, float planetRad, float t) {
    float r = length(hitP - ringN * dot(hitP, ringN));
    if (r < planetRad * 1.36 || r > planetRad * 2.45) return vec4(0.0);

    float rn = (r - planetRad * 1.36) / (planetRad * 1.09);
    float edgeFade = smoothstep(0.0, 0.08, rn) * smoothstep(1.0, 0.88, rn);
    float cassini = 1.0 - 0.82 * exp(-pow((rn - 0.58) * 18.0, 2.0));
    float bands = 0.58 + 0.42 * sin(rn * 54.0 + sin(rn * 17.0) * 1.6);
    float fineDust = 0.72 + 0.28 * sin(rn * 135.0 - t * 0.4);
    float density = edgeFade * cassini * (0.42 + 0.58 * bands * fineDust);

    float projSun = dot(hitP, sunDir);
    float shadow = 1.0;
    if (projSun < 0.0) {
        float perpDist = length(hitP - sunDir * projSun);
        shadow = smoothstep(planetRad * 0.96, planetRad * 1.08, perpDist);
    }

    int ringBand = int(clamp(rn * 8.0, 0.0, 7.0));
    float ringSpec = sampleSpec(ringBand);
    vec3 innerCol = vec3(1.18, 0.96, 0.72);
    vec3 outerCol = mix(vec3(0.55, 0.86, 1.18), vec3(0.45, 1.15, 1.65), clamp(ringSpec * 0.75 + uHigh * 0.35, 0.0, 1.0));
    vec3 rCol = mix(innerCol, outerCol, smoothstep(0.15, 0.85, rn));
    rCol *= (0.14 + 0.98 * shadow) * (0.92 + uMid * 0.22 + ringSpec * 0.52 + uBeat * 0.30);
    return vec4(rCol, clamp(density * 0.78, 0.0, 0.86));
}

void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = (uv - 0.5) * vec2(aspect, 1.0);
    float t = uTime;

    float camAngle = t * 0.13;
    float camElev = 0.24 + sin(t * 0.085) * 0.19;
    float camDist = 5.4 + cos(t * 0.07) * 0.55;
    vec3 ro = vec3(
        cos(camAngle) * cos(camElev) * camDist,
        sin(camElev) * camDist,
        sin(camAngle) * cos(camElev) * camDist
    );
    vec3 planetCenter = vec3(sin(t * 0.18) * 0.16, cos(t * 0.15) * 0.12, 0.0);
    vec3 fwd = normalize(planetCenter - ro);
    vec3 worldUp = normalize(vec3(sin(t * 0.06) * 0.14, 1.0, cos(t * 0.06) * 0.08));
    vec3 right = normalize(cross(fwd, worldUp));
    vec3 up = cross(right, fwd);
    vec3 rd = normalize(fwd * 1.48 + right * p.x + up * p.y);

    vec3 sunDir = normalize(vec3(0.76, 0.34, 0.55));
    vec3 col = opSpaceBg(rd, t);
    float sunDot = max(dot(rd, sunDir), 0.0);
    col += vec3(1.65, 1.32, 0.88) * (pow(max(sunDot, 1e-4), 180.0) * 1.8 + pow(max(sunDot, 1e-4), 14.0) * 0.16);

    vec3 axisN = normalize(vec3(0.24, 0.92, -0.30));
    vec3 axisX = normalize(cross(vec3(0.0, 0.0, 1.0), axisN));
    vec3 axisZ = cross(axisN, axisX);

    const float planetRad = 1.42;
    vec2 hitPlanet = opRaySphere(ro, rd, planetCenter, planetRad);

    float moonAng = t * 0.26 + 1.1;
    vec3 moonPos = planetCenter + (axisX * cos(moonAng) + axisZ * sin(moonAng)) * 3.15 + axisN * (sin(moonAng * 2.0) * 0.22);
    const float moonRad = 0.28;
    vec2 hitMoon = opRaySphere(ro, rd, moonPos, moonRad);

    float ringT = -1.0;
    vec4 ringCol = vec4(0.0);
    float denom = dot(rd, axisN);
    if (abs(denom) > 1e-4) {
        float tPlane = dot(planetCenter - ro, axisN) / denom;
        if (tPlane > 0.0) {
            vec3 rHit = (ro + rd * tPlane) - planetCenter;
            vec4 rs = opRingSample(rHit, axisN, sunDir, planetRad, t);
            if (rs.a > 0.005) {
                ringT = tPlane;
                ringCol = rs;
            }
        }
    }

    if (ringT > 0.0 && hitPlanet.x < 0.0) {
        col = mix(col, ringCol.rgb, ringCol.a);
    }

    vec3 ocP = planetCenter - ro;
    float projP = dot(ocP, rd);
    if (projP > 0.0) {
        float closest = length(ocP - rd * projP);
        if (closest > planetRad * 0.96 && closest < planetRad * 1.45) {
            float haloD = (closest - planetRad) / (planetRad * 0.45);
            vec3 limbDir = normalize((ro + rd * projP) - planetCenter);
            float sunSide = smoothstep(-0.35, 0.75, dot(limbDir, sunDir));
            float halo = exp(-max(haloD, 0.0) * 5.2) * (0.28 + 0.85 * sunSide) * (1.0 + uBass * 0.24);
            vec3 haloCol = mix(vec3(0.08, 0.58, 1.38), vec3(0.32, 0.88, 1.55), sunSide);
            col += haloCol * halo * 0.72;
        }
    }

    if (hitPlanet.x > 0.0) {
        vec3 hp = ro + rd * hitPlanet.x;
        vec3 n = normalize(hp - planetCenter);

        float px = dot(n, axisX);
        float py = dot(n, axisN);
        float pz = dot(n, axisZ);
        float lon = atan(pz, px) - t * 0.095;
        float lat = asin(clamp(py, -1.0, 1.0));
        vec2 surfUv = vec2(lon * 1.55, lat * 2.25);

        float cont = fbm3(surfUv + vec2(1.4, 0.8));
        float detail = fbm2(surfUv * 2.8 - vec2(3.1, 1.7));
        float landMask = smoothstep(0.49, 0.545, cont);
        float polarIce = smoothstep(0.72, 0.88, abs(py) + (detail - 0.5) * 0.14);

        vec3 oceanCol = mix(vec3(0.015, 0.085, 0.24), vec3(0.035, 0.24, 0.44), smoothstep(0.28, 0.50, cont));
        vec3 landCol = mix(vec3(0.07, 0.22, 0.12), vec3(0.42, 0.34, 0.20), smoothstep(0.55, 0.78, detail));
        landCol = mix(landCol, vec3(0.58, 0.56, 0.54), smoothstep(0.76, 0.90, cont));
        vec3 alb = mix(oceanCol, landCol, landMask);
        alb = mix(alb, vec3(0.82, 0.88, 0.96), polarIce);

        float clWarp = fbm2(surfUv * 1.6 + vec2(t * 0.025, -t * 0.01));
        float clouds = smoothstep(0.48, 0.78, fbm2(surfUv * 2.1 + vec2(clWarp * 0.85 - t * 0.02, 0.4)));

        float ringShadow = 1.0;
        float sDenom = dot(sunDir, axisN);
        if (abs(sDenom) > 1e-4) {
            float tS = -dot(hp - planetCenter, axisN) / sDenom;
            if (tS > 0.0) {
                vec3 rShadowP = (hp - planetCenter) + sunDir * tS;
                float rDist = length(rShadowP);
                if (rDist > planetRad * 1.36 && rDist < planetRad * 2.45) {
                    float rn = (rDist - planetRad * 1.36) / (planetRad * 1.09);
                    float cassini = 1.0 - 0.82 * exp(-pow((rn - 0.58) * 18.0, 2.0));
                    ringShadow = 1.0 - 0.55 * cassini * smoothstep(0.0, 0.08, rn) * smoothstep(1.0, 0.88, rn);
                }
            }
        }

        float ndl = dot(n, sunDir);
        float dayLit = smoothstep(-0.10, 0.24, ndl) * ringShadow;
        float diff = max(ndl, 0.0) * ringShadow;
        vec3 halfV = normalize(sunDir - rd);
        float oceanSpec = pow(max(dot(n, halfV), 1e-4), 38.0) * (1.0 - landMask) * (1.0 - clouds) * (1.0 - polarIce) * ringShadow;

        vec3 dayCol = alb * (vec3(1.38, 1.30, 1.18) * diff + vec3(0.025, 0.045, 0.085));
        dayCol += vec3(1.25, 1.15, 0.98) * oceanSpec * 0.72;
        vec3 cloudCol = vec3(1.18, 1.20, 1.24) * (diff * 0.96 + 0.04);
        vec3 pCol = mix(dayCol, cloudCol, clouds * 0.78);

        float nightMask = smoothstep(0.06, -0.22, ndl) * landMask * (1.0 - polarIce) * (1.0 - clouds * 0.75);
        float cityClusters = smoothstep(0.62, 0.84, noise(surfUv * 6.5 + vec2(2.3, 5.1)))
                           * smoothstep(0.56, 0.82, noise(surfUv * 18.0));
        pCol += vec3(1.65, 0.98, 0.34) * cityClusters * nightMask * (1.15 + uHigh * 0.45 + uBeat * 0.55);

        float fresnel = pow(max(1.0 - max(dot(n, -rd), 0.0), 1e-4), 3.4);
        float terminator = exp(-pow(ndl * 4.5, 2.0)) * ringShadow;
        pCol += vec3(1.35, 0.45, 0.14) * terminator * (0.28 + 0.32 * clouds);
        pCol += vec3(0.18, 0.72, 1.48) * fresnel * (0.25 + 0.95 * dayLit) * (1.0 + uBass * 0.26 + uBeat * 0.42);

        col = pCol;
    }

    if (ringT > 0.0 && hitPlanet.x > 0.0 && ringT < hitPlanet.x) {
        col = mix(col, ringCol.rgb, ringCol.a);
    }

    if (hitMoon.x > 0.0 && (hitPlanet.x < 0.0 || hitMoon.x < hitPlanet.x)) {
        vec3 mh = ro + rd * hitMoon.x;
        vec3 mn = normalize(mh - moonPos);
        vec2 mUv = vec2(atan(mn.z, mn.x) * 2.5, asin(clamp(mn.y, -1.0, 1.0)) * 2.5);
        float craters = fbm2(mUv * 3.5) * 0.65 + noise(mUv * 9.0) * 0.35;
        vec3 mAlb = mix(vec3(0.28, 0.28, 0.30), vec3(0.62, 0.60, 0.58), craters);
        float mDiff = max(dot(mn, sunDir), 0.0);
        float planetShine = max(dot(mn, normalize(planetCenter - mh)), 0.0) * 0.10;
        vec3 mCol = mAlb * (vec3(1.28, 1.24, 1.18) * mDiff + vec3(0.16, 0.38, 0.68) * planetShine + 0.02);
        if (ringT > 0.0 && ringT < hitMoon.x) {
            mCol = mix(mCol, ringCol.rgb, ringCol.a);
        }
        col = mCol;
    }

    float vig = 1.0 - dot((uv - 0.5) * 1.06, (uv - 0.5) * 1.06);
    col *= clamp(vig, 0.44, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// Scene 7: Midnight Fireworks 3D (Night Bay Skyline + Animated Water + GPU-Instanced Pyrotechnics)
const char* kSceneFireworks = R"GLSL(
void main() {
    vec2 uv = vUv;
    float aspect = uResolution.x / max(uResolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);

    const float horizonY = 0.27;
    float t = uTime;
    vec3 col = vec3(0.0);

    // Subtle distant city ambient dome + moon glow
    vec2 moonPos = vec2(0.56 * aspect * 0.5, 0.80);
    float moonDist = length(p - moonPos);

    if (uv.y >= horizonY) {
        float skyT = clamp((uv.y - horizonY) / (1.0 - horizonY), 0.0, 1.0);
        // Deep midnight sapphire sky with warm metropolitan horizon haze
        vec3 zenith = vec3(0.006, 0.011, 0.032);
        vec3 midSky = vec3(0.014, 0.024, 0.062);
        vec3 horGlow = vec3(0.055, 0.058, 0.115) + vec3(0.045, 0.028, 0.015) * (1.0 - abs(uv.x - 0.5) * 1.3);
        col = mix(horGlow, midSky, smoothstep(0.0, 0.36, skyT));
        col = mix(col, zenith, smoothstep(0.32, 0.96, skyT));

        // Subtle high-altitude night clouds (hardware-filtered uNoiseTex LUT)
        float cld = fbm2(vec2(p.x * 1.55 + t * 0.016, skyT * 3.4 - t * 0.008));
        col += vec3(0.022, 0.032, 0.068) * smoothstep(0.46, 0.82, cld) * smoothstep(0.05, 0.45, skyT) * (1.0 - skyT * 0.45);

        // Crisp twinkling stars above the city glow
        vec2 starGrid = floor(p * 118.0);
        vec2 starF = fract(p * 118.0) - 0.5;
        float starH = hash21(starGrid);
        if (starH > 0.968) {
            float twinkle = 0.55 + 0.45 * sin(t * (2.2 + fract(starH * 31.7) * 3.5) + starH * 90.0);
            float starDot = exp(-dot(starF, starF) * 44.0) * twinkle * smoothstep(0.08, 0.42, skyT);
            vec3 starTint = mix(vec3(0.75, 0.86, 1.0), vec3(1.0, 0.92, 0.78), fract(starH * 17.3));
            col += starTint * starDot * 0.95;
        }

        // Soft glowing moon & atmospheric corona
        float moonDisc = smoothstep(0.026, 0.021, moonDist);
        float moonHalo = exp(-moonDist * 7.5) * 0.22 + exp(-moonDist * 2.4) * 0.05;
        col += vec3(0.95, 0.97, 1.0) * moonDisc * 1.15 + vec3(0.38, 0.52, 0.82) * moonHalo;

        // Distant city skyline silhouette layer
        float farCol = floor(uv.x * 58.0);
        float dxFar = (uv.x - 0.5) * 2.1;
        float farH = horizonY + (0.018 + 0.072 * pow(max(hash21(vec2(farCol, 3.1)), 1e-4), 1.85))
                     * (0.55 + 0.45 * exp(-(dxFar * dxFar)));
        if (uv.y < farH) {
            col = vec3(0.014, 0.020, 0.044);
        }

        // Foreground waterfront skyscrapers + spires + warm/cyan lit windows
        float bCol = floor(uv.x * 34.0);
        float bLocalX = fract(uv.x * 34.0);
        float bSeed = hash21(vec2(bCol, 7.7));
        float dxCenter = (uv.x - 0.5) * 2.35;
        float centerBoost = 0.52 + 0.48 * exp(-(dxCenter * dxCenter));
        float bTop = horizonY + (0.020 + 0.115 * pow(max(bSeed, 1e-4), 1.6)) * centerBoost;
        float hasSpire = step(0.74, bSeed);
        float spireMask = hasSpire * smoothstep(0.055, 0.01, abs(bLocalX - 0.5))
                        * step(uv.y, bTop + 0.036) * step(bTop, uv.y);

        if (uv.y < bTop && bLocalX > 0.07 && bLocalX < 0.93) {
            vec3 bldg = vec3(0.008, 0.011, 0.022);
            // Subtle roof rim highlight from night sky
            float roofRim = smoothstep(bTop - 0.004, bTop, uv.y);
            bldg += vec3(0.03, 0.045, 0.085) * roofRim;

            // Lit apartment & office windows
            vec2 winUv = vec2((bLocalX - 0.07) * 5.0, (uv.y - horizonY) * 145.0);
            vec2 winId = floor(winUv);
            vec2 winF = fract(winUv);
            float winRand = hash21(winId + vec2(bCol * 13.1, 2.7));
            float winBox = step(0.22, winF.x) * step(winF.x, 0.78) * step(0.28, winF.y) * step(winF.y, 0.76);
            float winOn = step(0.68, winRand) * step(uv.y, bTop - 0.005);
            int fwBand = int(mod(abs(bCol), 8.0));
            float fwSpec = sampleSpec(fwBand);
            vec3 winCol = mix(vec3(1.15, 0.78, 0.34), vec3(0.45, 0.95, 1.45), step(0.87, winRand));
            bldg += winCol * winBox * winOn * (0.48 + fwSpec * 0.55 + uBeat * 0.35);
            col = bldg;
        } else if (spireMask > 0.05) {
            col = mix(col, vec3(0.014, 0.018, 0.034), spireMask);
            // Blinking red aviation beacon at spire tip pulses on beats
            float tipDist = length(vec2((bLocalX - 0.5) * 0.06, uv.y - (bTop + 0.036)));
            float blink = 0.55 + 0.45 * sin(t * 2.8 + bCol * 1.9) + uBeat * 0.65;
            col += vec3(1.35, 0.14, 0.08) * exp(-tipDist * 190.0) * blink;
        }

        // Waterfront embankment promenade lamps along horizon shimmer per frequency band
        int pLampBand = int(clamp(uv.x * 8.0, 0.0, 7.0));
        float pLampSpec = sampleSpec(pLampBand);
        float lampX = fract(uv.x * 46.0) - 0.5;
        float lampY = (uv.y - (horizonY + 0.004)) * 22.0;
        float lampGlow = exp(-(lampX * lampX * 36.0 + lampY * lampY * 42.0));
        col += vec3(1.18, 0.80, 0.38) * lampGlow * (0.40 + pLampSpec * 0.45 + uBeat * 0.35);
    } else {
        // Dark reflective harbor bay water
        float depth = clamp((horizonY - uv.y) / horizonY, 0.0, 1.0);
        float persp = 1.0 / (depth + 0.055);
        float waveA = noise(vec2(p.x * 16.0 + t * 0.28, persp * 1.55 - t * 1.25));
        float waveB = noise(vec2(p.x * 32.0 - t * 0.42, persp * 2.90 - t * 1.85));
        float ripple = (waveA * 0.62 + waveB * 0.38) - 0.5;

        vec3 nearWater = vec3(0.006, 0.012, 0.028);
        vec3 farWater = vec3(0.022, 0.034, 0.068);
        col = mix(farWater, nearWater, pow(max(depth, 1e-4), 0.62));

        // Shimmering waterfront promenade & skyline light columns reflected in bay water
        float refX = uv.x + ripple * (0.012 + depth * 0.024);
        float lampDx = (fract(refX * 46.0) - 0.5) * 4.4;
        float lampCol = exp(-(lampDx * lampDx));
        float lampDecay = exp(-depth * 4.8);
        float sparkle = 0.55 + 0.45 * sin(persp * 6.5 - t * 4.2 + refX * 42.0);
        col += vec3(0.85, 0.56, 0.25) * lampCol * lampDecay * sparkle * 0.24;

        // Subtle urban glow band & moon reflection path on water
        float cityDx = (refX - 0.5) * 2.2;
        float cityRef = exp(-(cityDx * cityDx)) * exp(-depth * 3.1);
        col += vec3(0.06, 0.075, 0.13) * cityRef * (0.75 + ripple * 0.6);

        float moonColX = abs((p.x + ripple * (0.04 + depth * 0.09)) - moonPos.x);
        float moonTrail = exp(-moonColX * (16.0 - depth * 6.0)) * (0.45 + 0.55 * waveB);
        col += vec3(0.38, 0.54, 0.88) * moonTrail * (0.28 * (1.0 - depth * 0.45));

        // Subtle shoreline highlight right at horizonY
        col += vec3(0.10, 0.12, 0.18) * exp(-depth * 42.0) * 0.45;
    }

    // Subtle lightning wash if Storm weather overlay is enabled
    col += vec3(0.45, 0.58, 0.90) * uLightning * 0.28;

    float vig = 1.0 - dot((uv - 0.5) * 1.04, (uv - 0.5) * 1.04);
    col *= clamp(vig, 0.52, 1.0);
    fragColor = vec4(col, 1.0);
}
)GLSL";

// GPU-Instanced HDR Pyrotechnic Firework Shaders (Comet Streaks, Starbursts, Sky Flash, Water Reflections)
const char* kFireworkVert = R"GLSL(#version 300 es
precision highp float;
precision highp int;

layout(location = 0) in vec2 aQuad;
layout(location = 1) in vec4 aInstPos;  // x, y (NDC), size, mode (0=spark, -1=water spark, 1=sky halo, 2=water halo)
layout(location = 2) in vec4 aInstCol;  // r, g, b, alpha
layout(location = 3) in vec2 aInstVel;  // vx, vy (NDC/sec)

uniform vec2 uResolution;

out vec2 vQuad;
out vec4 vColor;
out float vMode;

void main() {
    vQuad = aQuad;
    vColor = aInstCol;
    vMode = aInstPos.w;

    float aspect = uResolution.x / max(uResolution.y, 1.0);
    float size = aInstPos.z;
    vec2 offset;

    if (vMode > 1.5) {
        // Horizontally stretched shimmering water reflection glow
        offset = vec2(aQuad.x * size * 2.35 / aspect, aQuad.y * size * 0.58);
    } else if (vMode > 0.5) {
        // Large soft atmospheric sky flash halo
        offset = vec2(aQuad.x * size / aspect, aQuad.y * size);
    } else if (vMode < -0.5) {
        // Mirrored water reflection spark shimmer
        offset = vec2(aQuad.x * size * 2.6 / aspect, aQuad.y * size * 0.72);
    } else {
        // Velocity-aligned incandescent comet / firework spark streak
        vec2 velScreen = vec2(aInstVel.x * aspect, aInstVel.y);
        float speed = length(velScreen);
        if (speed > 0.025) {
            vec2 dir = velScreen / speed;
            vec2 perp = vec2(-dir.y, dir.x);
            float streakLen = size * (1.0 + clamp(speed * 6.2, 0.0, 9.5));
            // Shift slightly backward along velocity so the bright head leads the tail
            vec2 local = dir * (aQuad.y * streakLen - streakLen * 0.32) + perp * (aQuad.x * size * 0.88);
            offset = vec2(local.x / aspect, local.y);
        } else {
            offset = vec2(aQuad.x * size / aspect, aQuad.y * size);
        }
    }

    gl_Position = vec4(aInstPos.xy + offset, 0.0, 1.0);
}
)GLSL";

const char* kFireworkFrag = R"GLSL(#version 300 es
precision highp float;
precision highp int;

in vec2 vQuad;
in vec4 vColor;
in float vMode;

out vec4 fragColor;

void main() {
    float r2 = dot(vQuad, vQuad);
    if (r2 > 1.0) discard;

    vec3 outCol;
    if (vMode > 0.5) {
        // Soft atmospheric sky / bay flash halo
        float halo = exp(-r2 * 4.2) * (1.0 - r2);
        outCol = vColor.rgb * (halo * vColor.a);
    } else if (vMode < -0.5) {
        // Water reflection sparkle
        float shimmer = exp(-r2 * 5.6) * (1.0 - r2);
        outCol = vColor.rgb * (shimmer * vColor.a);
    } else {
        // Crisp comet / starburst spark with white-hot leading head and glowing tail
        float headDist2 = dot(vQuad - vec2(0.0, 0.36), vQuad - vec2(0.0, 0.36));
        float body = exp(-(vQuad.x * vQuad.x * 11.5 + vQuad.y * vQuad.y * 2.6)) * (1.0 - r2);
        float hotCore = exp(-headDist2 * 19.0);
        vec3 tinted = vColor.rgb * (body * 1.45);
        vec3 whiteHot = mix(vColor.rgb, vec3(1.0, 0.97, 0.90), 0.72) * (hotCore * 1.85);
        outCol = (tinted + whiteHot) * vColor.a;
    }

    fragColor = vec4(outCol, 1.0);
}
)GLSL";

// Instanced 3D Particle Vertex & Fragment Shaders (Snow, Rain, Storm, Sparks, Starfall, Plankton)
const char* kParticleVert = R"GLSL(#version 300 es
precision highp float;
precision highp int;
layout(location = 0) in vec2 aQuad;
layout(location = 1) in vec3 aInstPos;    // x, y in [-1..1], z in [0.2..1.0]
layout(location = 2) in vec2 aInstParams; // size, phase

uniform vec2 uResolution;
uniform int uWeather;
uniform int uScene;
uniform float uBass;
uniform float uMid;
uniform float uHigh;
uniform float uBeat;

out vec2 vQuad;
out float vDepth;
out float vPhase;

void main() {
    vQuad = aQuad;
    vDepth = aInstPos.z;
    vPhase = aInstParams.y;

    float aspect = uResolution.x / max(uResolution.y, 1.0);
    // Keep Abyssal Garden (Scene 3, clear weather) untouched
    bool isAbyssalGarden = (uWeather == 0 && uScene == 3);
    float musicScale = isAbyssalGarden ? 1.0 : (1.0 + uBass * 0.24 + uBeat * 0.44);
    float baseSize = aInstParams.x * (0.45 + aInstPos.z * 0.95) * musicScale;
    vec2 scale;

    if (uWeather == 2 || uWeather == 3) {
        // Slanted elongated rain streaks stretch slightly on beats
        float streakLen = 4.2 * (1.0 + uBass * 0.18 + uBeat * 0.28);
        scale = vec2(baseSize * 0.16 / aspect, baseSize * streakLen);
    } else if (uWeather == 5) {
        // Luminous embers / starfall motes
        scale = vec2(baseSize * 1.1 / aspect, baseSize * 1.1);
    } else {
        // Round soft bokeh snowflakes / sparks / stardust
        scale = vec2(baseSize / aspect, baseSize);
    }

    vec2 offset = aQuad * scale;
    if (uWeather == 2 || uWeather == 3) {
        // Wind tilt for rain/storm intensifies slightly with rhythmic gusts
        float tilt = ((uWeather == 3) ? -0.32 : -0.14) * (1.0 + uMid * 0.25 + uBeat * 0.35);
        offset.x += offset.y * tilt;
    }

    gl_Position = vec4(aInstPos.xy + offset, 0.0, 1.0);
}
)GLSL";

const char* kParticleFrag = R"GLSL(#version 300 es
precision highp float;
precision highp int;
in vec2 vQuad;
in float vDepth;
in float vPhase;

uniform int uWeather;
uniform int uScene;
uniform float uTime;
uniform float uLightning;
uniform float uBass;
uniform float uMid;
uniform float uHigh;
uniform float uBeat;

out vec4 fragColor;

void main() {
    float twinkle = 0.65 + 0.35 * sin(uTime * 3.5 + vPhase * 12.0);
    float shimmer = 1.0 + uHigh * 0.38 * (0.5 + 0.5 * sin(uTime * 7.5 + vPhase * 23.0));
    float audioGlow = (1.0 + uBass * 0.22 + uMid * 0.16 + uBeat * 0.52) * shimmer;
    float dist = length(vQuad);

    if (uWeather == 1) {
        // Soft 3D bokeh snowflakes
        float alpha = smoothstep(1.0, 0.18, dist) * (0.28 + vDepth * 0.58);
        vec3 snowCol = mix(vec3(0.75, 0.88, 1.05), vec3(1.25, 1.32, 1.42), vDepth) * (1.0 + uBeat * 0.35 + uHigh * 0.20);
        fragColor = vec4(snowCol * alpha, alpha);
    } else if (uWeather == 2 || uWeather == 3) {
        // Crisp falling rain streaks
        float streak = smoothstep(1.0, 0.0, abs(vQuad.x)) * smoothstep(1.0, 0.0, abs(vQuad.y));
        float alpha = streak * (0.22 + vDepth * 0.45);
        vec3 rainCol = vec3(0.68, 0.88, 1.15) * (1.0 + uLightning * 1.1 + uBeat * 0.38 + uHigh * 0.18);
        fragColor = vec4(rainCol * alpha, alpha);
    } else if (uWeather == 4) {
        // Soft misty nocturnal air motes
        float alpha = smoothstep(1.0, 0.0, dist) * 0.16 * vDepth;
        fragColor = vec4(vec3(0.65, 0.82, 0.95) * alpha * (1.0 + uMid * 0.32 + uBeat * 0.40), alpha);
    } else if (uWeather == 5) {
        // Golden fireflies / starfall glow
        float core = exp(-dist * dist * 4.5);
        float alpha = core * twinkle * (0.45 + vDepth * 0.55);
        vec3 gold = mix(vec3(1.5, 0.82, 0.22), vec3(0.35, 1.25, 1.55), step(0.55, fract(vPhase)));
        fragColor = vec4(gold * alpha * audioGlow, alpha);
    } else {
        // Scene-native ambient particles (Clear weather)
        float core = exp(-dist * dist * 5.0);
        if (uScene == 0) {
            // Rising incandescent fireplace sparks
            float alpha = core * twinkle * (0.45 + vDepth * 0.55);
            fragColor = vec4(vec3(1.85, 0.85, 0.22) * alpha * audioGlow, alpha);
        } else if (uScene == 3) {
            // Abyssal Garden: refractive rising air bubbles + golden/emerald kelp sparkles (untouched)
            if (fract(vPhase * 3.7) > 0.48) {
                float disc = 1.0 - smoothstep(0.86, 1.0, dist);
                float rim = smoothstep(0.52, 0.96, dist);
                float hl = smoothstep(0.36, 0.0, length(vQuad - vec2(-0.34, 0.38)));
                float alpha = disc * (0.10 + rim * rim * 0.55 + hl * 0.95) * (0.35 + vDepth * 0.55);
                vec3 bubCol = mix(vec3(0.32, 0.88, 1.18), vec3(1.45, 1.52, 1.60), hl);
                fragColor = vec4(bubCol * alpha, alpha);
            } else {
                float alpha = core * twinkle * (0.35 + vDepth * 0.50);
                vec3 moteCol = mix(vec3(1.35, 0.92, 0.22), vec3(0.20, 1.38, 0.72), fract(vPhase * 7.1));
                fragColor = vec4(moteCol * alpha, alpha);
            }
        } else if (uScene == 5) {
            // Bioluminescent deep sea plankton
            float alpha = core * twinkle * 0.55;
            vec3 bio = mix(vec3(0.1, 1.35, 1.2), vec3(0.65, 0.35, 1.45), fract(vPhase));
            fragColor = vec4(bio * alpha * audioGlow, alpha);
        } else if (uScene == 2 || uScene == 8 || uScene == 10) {
            // Acoustic cobalt & ice-white sparks (Sonic Tunnel / Bass Fountains / Prism Highway)
            float alpha = core * twinkle * (0.40 + vDepth * 0.48);
            vec3 neon = mix(vec3(0.28, 0.72, 1.75), vec3(1.38, 1.62, 2.05), step(0.60, fract(vPhase * 5.3)));
            fragColor = vec4(neon * alpha * audioGlow, alpha);
        } else if (uScene == 9) {
            // Clarity Lanterns: warm gold embers + sapphire stardust
            float alpha = core * twinkle * (0.36 + vDepth * 0.48);
            vec3 clar = mix(vec3(1.62, 0.96, 0.30), vec3(0.42, 0.82, 1.75), step(0.55, fract(vPhase * 4.1)));
            fragColor = vec4(clar * alpha * audioGlow, alpha);
        } else {
            // Subtle cosmic dust / ambient starlight (Singularity, Aurora Lake, Orbital Planet)
            float alpha = core * twinkle * 0.40 * vDepth;
            fragColor = vec4(vec3(0.55, 0.95, 1.35) * alpha * audioGlow, alpha);
        }
    }
}
)GLSL";

// High-Precision Dual-Kawase Blur Pass (powers both HDR Bloom and Live Glass Bokeh Blur!)
const char* kKawaseBlurFrag = R"GLSL(#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uTex;
uniform vec2 uTexelSize;
uniform float uOffset;

void main() {
    vec2 o = uTexelSize * uOffset;
    vec4 sum = texture(uTex, vUv) * 4.0;
    sum += texture(uTex, vUv + vec2(-o.x, -o.y));
    sum += texture(uTex, vUv + vec2( o.x, -o.y));
    sum += texture(uTex, vUv + vec2(-o.x,  o.y));
    sum += texture(uTex, vUv + vec2( o.x,  o.y));
    fragColor = sum * 0.125;
}
)GLSL";

// Final Composite Pass: Scene Crossfade + Live Glass Bokeh + HDR Bloom + Volumetric Fog + ACES Tone Map + Dithering
const char* kCompositeFrag = R"GLSL(#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uSceneCurr;
uniform sampler2D uScenePrev;
uniform sampler2D uBlurTex;
uniform float uCrossfade;
uniform float uDeckBlur;
uniform float uFogAmount;
uniform float uLightning;
uniform float uTime;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float fogNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    vec3 sharpCurr = texture(uSceneCurr, vUv).rgb;
    vec3 sharp = sharpCurr;
    if (uCrossfade < 0.999) {
        vec3 sharpPrev = texture(uScenePrev, vUv).rgb;
        sharp = mix(sharpPrev, sharpCurr, smoothstep(0.0, 1.0, uCrossfade));
    }

    vec3 blurred = texture(uBlurTex, vUv).rgb;

    // 1. Subtle cinematic HDR bloom from highlights (>0.65)
    vec3 bloom = max(blurred - vec3(0.65), vec3(0.0)) * 0.42;

    // 2. Smooth live optical bokeh when Holographic Hi-Fi Deck is open
    vec3 col = mix(sharp + bloom, blurred * 0.72 + bloom * 0.45, clamp(uDeckBlur, 0.0, 1.0));

    // 3. Volumetric nocturnal drifting Fog overlay (when Fog weather is active)
    if (uFogAmount > 0.01) {
        float f1 = fogNoise(vec2(vUv.x * 3.2 + uTime * 0.07, vUv.y * 2.4));
        float f2 = fogNoise(vec2(vUv.x * 6.5 - uTime * 0.11, vUv.y * 4.5 + 2.1));
        float mist = (f1 * 0.6 + f2 * 0.4) * smoothstep(0.95, 0.05, vUv.y);
        col = mix(col, vec3(0.28, 0.36, 0.46), mist * 0.55 * uFogAmount);
    }

    // 4. Atmospheric storm lightning sheet flash
    if (uLightning > 0.01) {
        col += vec3(0.45, 0.65, 0.95) * uLightning * 0.32;
    }

    // 5. ACES Filmic Tone Mapping + 8-bit OLED/QLED Anti-Banding Dithering
    col = acesToneMap(col);
    float dither = (hash12(gl_FragCoord.xy + fract(uTime * 37.0)) - 0.5) / 255.0;
    fragColor = vec4(col + vec3(dither), 1.0);
}
)GLSL";

bool containsIgnoreCase(const char* haystack, const char* needle) {
    if (!haystack || !needle || !*needle) return false;
    const size_t nLen = std::strlen(needle);
    for (const char* p = haystack; *p; ++p) {
        size_t i = 0;
        while (i < nLen && p[i] != '\0') {
            char a = p[i];
            char b = needle[i];
            if (a >= 'A' && a <= 'Z') a = static_cast<char>(a - 'A' + 'a');
            if (b >= 'A' && b <= 'Z') b = static_cast<char>(b - 'A' + 'a');
            if (a != b) break;
            ++i;
        }
        if (i == nLen) return true;
    }
    return false;
}

const char* sceneFragmentSource(int sceneId) {
    switch (std::clamp(sceneId, 0, kSceneCount - 1)) {
        case 0: return kSceneFireplace;
        case 1: return kSceneSingularity;
        case 2: return kSceneSonicTunnel;
        case 3: return kSceneAbyssalGarden;
        case 4: return kSceneAuroraLake;
        case 5: return kSceneAbyssalOcean;
        case 6: return kSceneOrbitalPlanet;
        case 7: return kSceneFireworks;
        case 8: return kSceneBassFountains;
        case 9: return kSceneClarityLanterns;
        case 10: return kScenePrismHighway;
        default: return kSceneFireplace;
    }
}

} // namespace

AmbientGlEngine::AmbientGlEngine() {
    for (auto& band : targetBands_) {
        band.store(0.0f, std::memory_order_relaxed);
    }
    initParticles();
    initFireworks();
}

void AmbientGlEngine::setScene(int sceneId) {
    requestedScene_.store(std::clamp(sceneId, 0, kSceneCount - 1), std::memory_order_relaxed);
}

void AmbientGlEngine::setWeatherFx(int weatherFxId) {
    requestedWeather_.store(std::clamp(weatherFxId, 0, 5), std::memory_order_relaxed);
}

void AmbientGlEngine::setDeckBlurTarget(float targetBlur) {
    requestedDeckBlur_.store(std::clamp(targetBlur, 0.0f, 1.0f), std::memory_order_relaxed);
}

void AmbientGlEngine::setAudioSpectrum(
    float bass, float mid, float high,
    float b0, float b1, float b2, float b3,
    float b4, float b5, float b6, float b7
) {
    targetBass_.store(std::clamp(bass, 0.0f, 1.5f), std::memory_order_relaxed);
    targetMid_.store(std::clamp(mid, 0.0f, 1.5f), std::memory_order_relaxed);
    targetHigh_.store(std::clamp(high, 0.0f, 1.5f), std::memory_order_relaxed);
    const float bands[8] = {b0, b1, b2, b3, b4, b5, b6, b7};
    for (size_t i = 0; i < targetBands_.size(); ++i) {
        targetBands_[i].store(std::clamp(bands[i], 0.0f, 1.5f), std::memory_order_relaxed);
    }
}

GLuint AmbientGlEngine::compileShader(GLenum type, const char* source) {
    GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint compiled = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &compiled);
    if (!compiled) {
        char logBuf[512];
        glGetShaderInfoLog(shader, sizeof(logBuf), nullptr, logBuf);
        LOGE("Shader compile error: %s", logBuf);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

GLuint AmbientGlEngine::linkProgram(GLuint vertShader, const char* fragSource) {
    GLuint frag = compileShader(GL_FRAGMENT_SHADER, fragSource);
    if (!frag) return 0;
    GLuint prog = glCreateProgram();
    glAttachShader(prog, vertShader);
    glAttachShader(prog, frag);
    glLinkProgram(prog);
    glDeleteShader(frag);

    GLint linked = 0;
    glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (!linked) {
        char logBuf[512];
        glGetProgramInfoLog(prog, sizeof(logBuf), nullptr, logBuf);
        LOGE("Program link error: %s", logBuf);
        glDeleteProgram(prog);
        return 0;
    }
    return prog;
}

bool AmbientGlEngine::createFramebuffer(Framebuffer& fb, int width, int height, bool tryHalfFloat) {
    destroyFramebuffer(fb);
    fb.width = std::max(width, 1);
    fb.height = std::max(height, 1);

    glGenFramebuffers(1, &fb.fbo);
    glGenTextures(1, &fb.tex);
    glBindTexture(GL_TEXTURE_2D, fb.tex);

    // Google Filament mobile HDR standard: GL_R11F_G11F_B10F packs full HDR (0..65000) into
    // 32 bits/pixel (HALF the memory bandwidth of GL_RGBA16F on Mali-G31 with ZERO clipping!)
    GLint internalFmt = tryHalfFloat ? GL_R11F_G11F_B10F : GL_RGBA8;
    GLenum format = tryHalfFloat ? GL_RGB : GL_RGBA;
    GLenum pixelType = tryHalfFloat ? GL_UNSIGNED_INT_10F_11F_11F_REV : GL_UNSIGNED_BYTE;
    glTexImage2D(GL_TEXTURE_2D, 0, internalFmt, fb.width, fb.height, 0, format, pixelType, nullptr);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

    glBindFramebuffer(GL_FRAMEBUFFER, fb.fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, fb.tex, 0);
    GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);

    if (status != GL_FRAMEBUFFER_COMPLETE && tryHalfFloat) {
        // Fallback 1: GL_RGBA16F
        glBindTexture(GL_TEXTURE_2D, fb.tex);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, fb.width, fb.height, 0, GL_RGBA, GL_HALF_FLOAT, nullptr);
        status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0);

    if (status != GL_FRAMEBUFFER_COMPLETE && tryHalfFloat) {
        // Fallback 2: GL_RGBA8
        return createFramebuffer(fb, width, height, false);
    }
    return status == GL_FRAMEBUFFER_COMPLETE;
}

void AmbientGlEngine::destroyFramebuffer(Framebuffer& fb) {
    if (fb.fbo) {
        glDeleteFramebuffers(1, &fb.fbo);
        fb.fbo = 0;
    }
    if (fb.tex) {
        glDeleteTextures(1, &fb.tex);
        fb.tex = 0;
    }
    fb.width = 0;
    fb.height = 0;
}

void AmbientGlEngine::setupGeometry() {
    static constexpr float kQuad[8] = {
        -1.0f, -1.0f,
         1.0f, -1.0f,
        -1.0f,  1.0f,
         1.0f,  1.0f
    };

    glGenVertexArrays(1, &quadVao_);
    glGenBuffers(1, &quadVbo_);
    glBindVertexArray(quadVao_);
    glBindBuffer(GL_ARRAY_BUFFER, quadVbo_);
    glBufferData(GL_ARRAY_BUFFER, sizeof(kQuad), kQuad, GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, nullptr);
    glBindVertexArray(0);

    glGenVertexArrays(1, &particleVao_);
    glGenBuffers(1, &particleQuadVbo_);
    glGenBuffers(1, &particleInstanceVbo_);

    glBindVertexArray(particleVao_);
    glBindBuffer(GL_ARRAY_BUFFER, particleQuadVbo_);
    glBufferData(GL_ARRAY_BUFFER, sizeof(kQuad), kQuad, GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, nullptr);
    glVertexAttribDivisor(0, 0);

    glBindBuffer(GL_ARRAY_BUFFER, particleInstanceVbo_);
    const auto bufferBytes =
        static_cast<GLsizeiptr>(instanceData_.size()) * static_cast<GLsizeiptr>(sizeof(float));
    glBufferData(GL_ARRAY_BUFFER, bufferBytes, nullptr, GL_STREAM_DRAW);
    const GLsizei stride = 5 * sizeof(float);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(1, 3, GL_FLOAT, GL_FALSE, stride, reinterpret_cast<void*>(0));
    glVertexAttribDivisor(1, 1);

    glEnableVertexAttribArray(2);
    glVertexAttribPointer(2, 2, GL_FLOAT, GL_FALSE, stride, reinterpret_cast<void*>(3 * sizeof(float)));
    glVertexAttribDivisor(2, 1);

    // GPU-Instanced Firework VAO + Streaming Instance Buffer (10 floats/instance)
    glGenVertexArrays(1, &fireworkVao_);
    glGenBuffers(1, &fireworkInstanceVbo_);

    glBindVertexArray(fireworkVao_);
    glBindBuffer(GL_ARRAY_BUFFER, particleQuadVbo_);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, nullptr);
    glVertexAttribDivisor(0, 0);

    glBindBuffer(GL_ARRAY_BUFFER, fireworkInstanceVbo_);
    const auto fwBytes =
        static_cast<GLsizeiptr>(fwInstanceData_.size()) * static_cast<GLsizeiptr>(sizeof(float));
    glBufferData(GL_ARRAY_BUFFER, fwBytes, nullptr, GL_STREAM_DRAW);
    const GLsizei fwStride = 10 * sizeof(float);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(1, 4, GL_FLOAT, GL_FALSE, fwStride, reinterpret_cast<void*>(0));
    glVertexAttribDivisor(1, 1);

    glEnableVertexAttribArray(2);
    glVertexAttribPointer(2, 4, GL_FLOAT, GL_FALSE, fwStride, reinterpret_cast<void*>(4 * sizeof(float)));
    glVertexAttribDivisor(2, 1);

    glEnableVertexAttribArray(3);
    glVertexAttribPointer(3, 2, GL_FLOAT, GL_FALSE, fwStride, reinterpret_cast<void*>(8 * sizeof(float)));
    glVertexAttribDivisor(3, 1);

    glBindVertexArray(0);
}

void AmbientGlEngine::createNoiseTexture() {
    if (noiseTex_) {
        glDeleteTextures(1, &noiseTex_);
        noiseTex_ = 0;
    }
    constexpr int kSize = 256;
    std::array<uint8_t, kSize * kSize> texels{};
    uint32_t seed = 0x9E3779B9u;
    for (int i = 0; i < kSize * kSize; ++i) {
        seed ^= seed << 13;
        seed ^= seed >> 17;
        seed ^= seed << 5;
        texels[i] = static_cast<uint8_t>((seed >> 16) & 0xFFu);
    }
    glGenTextures(1, &noiseTex_);
    glBindTexture(GL_TEXTURE_2D, noiseTex_);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, kSize, kSize, 0, GL_RED, GL_UNSIGNED_BYTE, texels.data());
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
    glBindTexture(GL_TEXTURE_2D, 0);
}

void AmbientGlEngine::initParticles() {
    for (auto& pt : particles_) {
        pt.x = nextRand01() * 2.2f - 1.1f;
        pt.y = nextRand01() * 2.2f - 1.1f;
        pt.z = 0.22f + nextRand01() * 0.78f;
        pt.vx = (nextRand01() - 0.5f) * 0.12f;
        pt.vy = 0.25f + nextRand01() * 0.45f;
        pt.size = 0.008f + nextRand01() * 0.018f;
        pt.phase = nextRand01();
    }
}

void AmbientGlEngine::ensureSceneCompiled(int sceneId) {
    const int idx = std::clamp(sceneId, 0, kSceneCount - 1);
    if (scenePrograms_[idx].program != 0 || !fsVert_) return;

    const int64_t t0 = monotonicNanos();
    std::string fullSrc = std::string(kSceneCommon) + sceneFragmentSource(idx);
    GLuint prog = linkProgram(fsVert_, fullSrc.c_str());
    scenePrograms_[idx].program = prog;
    if (prog) {
        scenePrograms_[idx].uResolution = glGetUniformLocation(prog, "uResolution");
        scenePrograms_[idx].uTime = glGetUniformLocation(prog, "uTime");
        scenePrograms_[idx].uBass = glGetUniformLocation(prog, "uBass");
        scenePrograms_[idx].uMid = glGetUniformLocation(prog, "uMid");
        scenePrograms_[idx].uHigh = glGetUniformLocation(prog, "uHigh");
        scenePrograms_[idx].uSpecA = glGetUniformLocation(prog, "uSpecA");
        scenePrograms_[idx].uSpecB = glGetUniformLocation(prog, "uSpecB");
        scenePrograms_[idx].uBeat = glGetUniformLocation(prog, "uBeat");
        scenePrograms_[idx].uLightning = glGetUniformLocation(prog, "uLightning");
        scenePrograms_[idx].uCrackle = glGetUniformLocation(prog, "uCrackle");
        scenePrograms_[idx].uNoiseTex = glGetUniformLocation(prog, "uNoiseTex");
    }
    const float ms = static_cast<float>(monotonicNanos() - t0) / 1e6f;
    LOGI("Compiled scene %d lazily in %.1f ms (prog=%u)", idx, ms, prog);
    lastFrameNanos_ = monotonicNanos();
    scaleCooldownFrames_ = 40;
}

void AmbientGlEngine::recreateFramebuffers() {
    const float aspect = static_cast<float>(width_) / static_cast<float>(std::max(height_, 1));
    int sceneW = std::max(static_cast<int>(1920.0f * renderScale_), 640);
    sceneW = std::min(sceneW, std::max(width_, 640));
    int sceneH = std::max(static_cast<int>(static_cast<float>(sceneW) / std::max(aspect, 0.5f)), 360);
    // Align to 4px boundaries for Mali Bifrost/Valhall tile efficiency
    sceneW = (sceneW + 3) & ~3;
    sceneH = (sceneH + 3) & ~3;

    createFramebuffer(fboCurr_, sceneW, sceneH, useHalfFloat_);
    createFramebuffer(fboPrev_, sceneW, sceneH, useHalfFloat_);

    const int blurW = std::max((sceneW / 4) & ~3, 96);
    const int blurH = std::max((sceneH / 4) & ~3, 54);
    createFramebuffer(fboBlurA_, blurW, blurH, useHalfFloat_);
    createFramebuffer(fboBlurB_, blurW, blurH, useHalfFloat_);
    hasValidPrevFrame_ = false;
    LOGI("FBO resolution set to %dx%d (surface %dx%d, blur %dx%d, scale=%.2f, halfFloat=%d)",
         sceneW, sceneH, width_, height_, blurW, blurH, renderScale_, useHalfFloat_ ? 1 : 0);
}

void AmbientGlEngine::updateDynamicResolution(float rawDtMs) {
    const float clampedMs = std::clamp(rawDtMs, 8.0f, 180.0f);
    emaFrameMs_ = emaFrameMs_ * 0.88f + clampedMs * 0.12f;

    if (scaleCooldownFrames_ > 0) {
        --scaleCooldownFrames_;
        return;
    }

    const float highThreshMs = isLowEndGpu_ ? 29.0f : 22.0f;
    const float lowThreshMs = isLowEndGpu_ ? 19.0f : 14.0f;

    if (emaFrameMs_ > highThreshMs && renderScale_ > minRenderScale_ + 0.005f) {
        renderScale_ = std::max(minRenderScale_, renderScale_ - 0.04f);
        recreateFramebuffers();
        scaleCooldownFrames_ = 40;
    } else if (emaFrameMs_ < lowThreshMs && smoothDeckBlur_ < 0.2f && renderScale_ < maxRenderScale_ - 0.005f) {
        renderScale_ = std::min(maxRenderScale_, renderScale_ + 0.03f);
        recreateFramebuffers();
        scaleCooldownFrames_ = 70;
    }
}

void AmbientGlEngine::onSurfaceCreated() {
    if (initialized_) {
        release();
    }

    glClearColor(0.039f, 0.051f, 0.078f, 1.0f);
    glDisable(GL_DEPTH_TEST);

    const char* rendererStr = reinterpret_cast<const char*>(glGetString(GL_RENDERER));
    const char* versionStr = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    const char* ext = reinterpret_cast<const char*>(glGetString(GL_EXTENSIONS));
    supportsHalfFloat_ = (ext != nullptr) && (
        std::strstr(ext, "EXT_color_buffer_float") != nullptr ||
        std::strstr(ext, "EXT_color_buffer_half_float") != nullptr
    );

    isLowEndGpu_ = containsIgnoreCase(rendererStr, "mali-g31")
                || containsIgnoreCase(rendererStr, "mali-g51")
                || containsIgnoreCase(rendererStr, "mali-g52")
                || containsIgnoreCase(rendererStr, "mali-t")
                || containsIgnoreCase(rendererStr, "mali-4")
                || containsIgnoreCase(rendererStr, "powervr")
                || containsIgnoreCase(rendererStr, "vivante")
                || containsIgnoreCase(rendererStr, "adreno (tm) 3")
                || containsIgnoreCase(rendererStr, "adreno (tm) 4")
                || containsIgnoreCase(rendererStr, "adreno (tm) 50");

    // Packed 32-bit R11F_G11F_B10F HDR on both TV & Emulator: full HDR bloom + ACES at 50% bandwidth!
    // Hardware-filtered uNoiseTex LUT makes all scenes 4x-6x faster on Mali-G31 at crisp resolution!
    useHalfFloat_ = supportsHalfFloat_;
    if (isLowEndGpu_) {
        renderScale_ = 0.44f;       // 844x476 sharp starting resolution on Smart TV
        minRenderScale_ = 0.36f;    // 692x392 crisp floor (never pixelated 384x216!)
        maxRenderScale_ = 0.50f;    // 960x540 1:1 with HWC surface on Mali-G31
    } else {
        renderScale_ = 0.50f;       // 960x540 1:1 with HWC surface on high-end / emulator
        minRenderScale_ = 0.40f;
        maxRenderScale_ = 0.50f;
    }

    startNanos_ = monotonicNanos();
    lastFrameNanos_ = startNanos_;
    fpsLogLastNanos_ = startNanos_;
    fpsFrameCount_ = 0;
    emaFrameMs_ = 16.6f;
    lastSleepMs_ = 0.0f;
    scaleCooldownFrames_ = 30;
    hasValidPrevFrame_ = false;

    setupGeometry();
    createNoiseTexture();

    fsVert_ = compileShader(GL_VERTEX_SHADER, kFullscreenVert);
    if (!fsVert_) return;

    kawaseProgram_ = linkProgram(fsVert_, kKawaseBlurFrag);
    if (kawaseProgram_) {
        kUTex_ = glGetUniformLocation(kawaseProgram_, "uTex");
        kUTexelSize_ = glGetUniformLocation(kawaseProgram_, "uTexelSize");
        kUOffset_ = glGetUniformLocation(kawaseProgram_, "uOffset");
    }

    compositeProgram_ = linkProgram(fsVert_, kCompositeFrag);
    if (compositeProgram_) {
        cUSceneCurr_ = glGetUniformLocation(compositeProgram_, "uSceneCurr");
        cUScenePrev_ = glGetUniformLocation(compositeProgram_, "uScenePrev");
        cUBlurTex_ = glGetUniformLocation(compositeProgram_, "uBlurTex");
        cUCrossfade_ = glGetUniformLocation(compositeProgram_, "uCrossfade");
        cUDeckBlur_ = glGetUniformLocation(compositeProgram_, "uDeckBlur");
        cUFogAmount_ = glGetUniformLocation(compositeProgram_, "uFogAmount");
        cULightning_ = glGetUniformLocation(compositeProgram_, "uLightning");
        cUTime_ = glGetUniformLocation(compositeProgram_, "uTime");
    }

    GLuint pVert = compileShader(GL_VERTEX_SHADER, kParticleVert);
    if (pVert) {
        particleProgram_ = linkProgram(pVert, kParticleFrag);
        glDeleteShader(pVert);
        if (particleProgram_) {
            pUResolution_ = glGetUniformLocation(particleProgram_, "uResolution");
            pUWeather_ = glGetUniformLocation(particleProgram_, "uWeather");
            pUScene_ = glGetUniformLocation(particleProgram_, "uScene");
            pUTime_ = glGetUniformLocation(particleProgram_, "uTime");
            pULightning_ = glGetUniformLocation(particleProgram_, "uLightning");
            pUBass_ = glGetUniformLocation(particleProgram_, "uBass");
            pUMid_ = glGetUniformLocation(particleProgram_, "uMid");
            pUHigh_ = glGetUniformLocation(particleProgram_, "uHigh");
            pUBeat_ = glGetUniformLocation(particleProgram_, "uBeat");
        }
    }

    GLuint fwVert = compileShader(GL_VERTEX_SHADER, kFireworkVert);
    if (fwVert) {
        fireworkProgram_ = linkProgram(fwVert, kFireworkFrag);
        glDeleteShader(fwVert);
        if (fireworkProgram_) {
            fwUResolution_ = glGetUniformLocation(fireworkProgram_, "uResolution");
        }
    }

    currentScene_ = requestedScene_.load(std::memory_order_relaxed);
    prevScene_ = currentScene_;
    crossfade_ = 1.0f;
    ensureSceneCompiled(currentScene_);

    initialized_ = true;
    LOGI("DeepNight GLES 3.0 Engine ready | GPU='%s' (%s) | lowEnd=%d HDR16F=%d scale=%.2f",
         rendererStr ? rendererStr : "unknown",
         versionStr ? versionStr : "unknown",
         isLowEndGpu_ ? 1 : 0,
         useHalfFloat_ ? 1 : 0,
         renderScale_);
}

void AmbientGlEngine::onSurfaceChanged(int width, int height) {
    width_ = std::max(width, 1);
    height_ = std::max(height, 1);
    glViewport(0, 0, width_, height_);
    recreateFramebuffers();
}

int AmbientGlEngine::computeActiveParticleCount(int activeWeather, int sceneId) const {
    int count = 160;
    if (activeWeather == 1) count = 420;       // Snow
    else if (activeWeather == 2) count = 380;  // Rain
    else if (activeWeather == 3) count = 560;  // Storm
    else if (activeWeather == 4) count = 120;  // Fog
    else if (activeWeather == 5) count = 240;  // Starfall/Embers
    else if (sceneId == 0) count = 200;        // Fireplace sparks
    else if (sceneId == 3) count = 48;         // Abyssal Garden underwater micro-bubbles (untouched)
    else if (sceneId == 7) count = 0;          // Fireworks renders dedicated 640-spark GPU pyrotechnics
    else if (sceneId == 2 || sceneId == 9 || sceneId == 10) count = 64; // Acoustic radial / clarity / highway motes
    else if (sceneId == 8) count = 72;         // Bass Fountains rising electric sparks

    if (isLowEndGpu_ && count > 48) {
        count = std::max(count * 50 / 100, 48);
    }
    return std::min(count, kMaxParticles);
}

void AmbientGlEngine::updateParticles(float dt, int activeWeather, int sceneId, int activeCount) {
    const float bass = smoothBass_;
    const float mid = smoothMid_;
    const float high = smoothHigh_;
    const float beat = beatPulse_;
    const float swayPhase = musicPhase_;

    // Check if audio is active
    const float audioTotal = bass + mid + high + beat;
    const bool hasAudio = audioTotal > 0.02f;

    // Minimal idle speed (0.15x) when silent; dynamically ramps up on audio
    const float speedScale = hasAudio ? (0.25f + std::min(1.85f, audioTotal * 1.25f)) : 0.15f;
    const float effDt = dt * speedScale;

    const float beatSurge = hasAudio ? (1.0f + bass * 0.85f + beat * 1.45f) : 1.0f;
    const float midSway = hasAudio ? (1.0f + mid * 1.25f + beat * 0.55f) : 1.0f;

    for (int i = 0; i < activeCount; ++i) {
        auto& pt = particles_[i];
        const float depthSpeed = 0.35f + pt.z * 0.95f;
        const float bandEnergy = hasAudio ? smoothBands_[static_cast<size_t>(i & 7)] : 0.0f;
        const float particleBeat = hasAudio ? (1.0f + bandEnergy * 0.75f + beat * 1.20f) : 1.0f;
        float sizeScale = 1.0f;

        if (activeWeather == 1) {
            // Snow: rhythmic lateral dance with mids/bands + flurry surge on kicks
            const float sway = std::sin(pt.phase * 12.0f + pt.y * 2.5f + swayPhase * 0.85f)
                             * (0.16f + mid * 0.26f + bandEnergy * 0.18f);
            const float gust = beat * 0.26f * std::cos(pt.phase * 9.0f + swayPhase * 0.5f);
            pt.x += (sway + 0.04f + gust) * effDt * depthSpeed;
            pt.y -= (0.20f + pt.vy * 0.25f) * (1.0f + bass * 0.55f + beat * 0.95f + bandEnergy * 0.35f) * effDt * depthSpeed;
            if (pt.y < -1.12f) {
                pt.y = 1.12f;
                pt.x = nextRand01() * 2.2f - 1.1f;
            }
            if (pt.x > 1.16f) pt.x = -1.16f;
            if (pt.x < -1.16f) pt.x = 1.16f;
            sizeScale = 1.0f + bandEnergy * 0.28f;
        } else if (activeWeather == 2 || activeWeather == 3) {
            // Rain / Storm: downpour speed & gust wind surge on bass/beats
            const float stormMult = (activeWeather == 3) ? 1.55f : 1.0f;
            const float windX = ((activeWeather == 3) ? -0.68f : -0.22f) * (1.0f + mid * 0.45f + beat * 0.75f);
            const float rainPulse = 1.0f + bass * 0.65f + beat * 1.05f + bandEnergy * 0.30f;
            pt.x += windX * effDt * depthSpeed;
            pt.y -= (1.55f + pt.vy * 0.85f) * stormMult * rainPulse * effDt * depthSpeed;
            if (pt.y < -1.18f || pt.x < -1.25f) {
                pt.y = 1.15f + nextRand01() * 0.25f;
                pt.x = nextRand01() * 2.5f - 1.0f;
            }
            sizeScale = 1.0f + bandEnergy * 0.22f;
        } else if (activeWeather == 4) {
            // Fog: drifting motes pulse horizontally with bass/beat and undulate with mids
            pt.x += (0.06f + pt.vx * 0.5f) * (1.0f + bass * 0.95f + beat * 1.45f + bandEnergy * 0.45f) * effDt * depthSpeed;
            pt.y += std::sin(pt.phase * 8.0f + pt.x * 2.0f + swayPhase * 0.75f)
                  * (0.03f + mid * 0.14f + beat * 0.14f) * effDt;
            if (pt.x > 1.15f) pt.x = -1.15f;
            if (pt.y > 1.12f) pt.y = -1.12f;
            if (pt.y < -1.12f) pt.y = 1.12f;
            sizeScale = 1.0f + bandEnergy * 0.30f;
        } else if (activeWeather == 5) {
            // Starfall / Embers: fireflies rising on beats and weaving with mids/highs
            pt.x += std::cos(pt.phase * 10.0f + pt.y * 3.0f + swayPhase)
                  * (0.12f + mid * 0.24f + high * 0.12f + bandEnergy * 0.18f) * effDt;
            pt.y += (0.08f + pt.vy * 0.16f) * (beatSurge + bandEnergy * 0.65f) * effDt;
            if (pt.y > 1.12f) {
                pt.y = -1.12f;
                pt.x = nextRand01() * 2.0f - 1.0f;
            }
            if (pt.x > 1.14f) pt.x = -1.14f;
            if (pt.x < -1.14f) pt.x = 1.14f;
            sizeScale = 1.0f + bandEnergy * 0.38f;
        } else {
            if (sceneId == 0) {
                // Fireplace: incandescent sparks shoot up on kick beats & sway with mids/highs
                pt.x += std::sin(pt.phase * 15.0f + pt.y * 5.0f + swayPhase * 1.15f)
                      * (0.22f + mid * 0.28f + high * 0.18f) * effDt;
                pt.y += (0.28f + pt.vy * 0.55f) * (1.0f + bass * 0.95f + beat * 1.65f + bandEnergy * 0.55f) * effDt;
                if (pt.y > 1.15f) {
                    pt.y = -1.05f;
                    pt.x = (nextRand01() - 0.5f) * 1.35f;
                }
                sizeScale = 1.0f + bandEnergy * 0.35f;
            } else if (sceneId == 1) {
                // Singularity: multi-frequency dynamics (orbital rotation + radial bass shockwave + mid spiral wave + high scatter)
                const float r = std::sqrt(pt.x * pt.x + pt.y * pt.y + 1e-4f);
                const float invR = 1.0f / r;
                const float tx = -pt.y * invR;
                const float ty = pt.x * invR;
                const float nx = pt.x * invR;
                const float ny = pt.y * invR;

                const float orbitSpd = (0.14f + pt.vy * 0.18f) * (1.0f + bandEnergy * 0.50f);
                const float radialShock = (beat * 0.42f + bass * 0.30f) * std::sin(r * 12.0f - swayPhase * 2.5f);
                const float midSerpentine = std::sin(pt.phase * 8.0f + r * 6.0f + swayPhase) * mid * 0.28f;
                const float highScatter = (nextRand01() - 0.5f) * high * 0.12f;

                pt.x += (tx * orbitSpd + nx * radialShock + ty * midSerpentine + highScatter) * effDt;
                pt.y += (ty * orbitSpd + ny * radialShock - tx * midSerpentine + highScatter) * effDt;

                const float rNew = std::sqrt(pt.x * pt.x + pt.y * pt.y + 1e-4f);
                if (rNew < 0.20f || rNew > 1.35f) {
                    const float ang = nextRand01() * 6.2831853f;
                    const float spawnR = 0.32f + nextRand01() * 0.88f;
                    pt.x = std::cos(ang) * spawnR;
                    pt.y = std::sin(ang) * spawnR;
                }
                sizeScale = 1.0f + bandEnergy * 0.40f + beat * 0.25f;
            } else if (sceneId == 2) {
                // Sonic Tunnel: gentle forward star stream at reduced speed + serpentine mid weave
                const float cx = 0.0f;
                const float cy = 0.0f;
                const float dx = pt.x - cx;
                const float dy = pt.y - cy;
                const float r = std::sqrt(dx * dx + dy * dy + 1e-4f);
                const float invR = 1.0f / r;
                const float warpSpd = (0.12f + pt.vy * 0.18f) * (0.45f + r * 1.15f)
                                    * (1.0f + bandEnergy * 0.25f + beat * 0.35f);

                const float midWeave = std::sin(pt.phase * 8.0f + swayPhase * 0.9f) * mid * 0.15f;

                pt.x += ((dx * invR * warpSpd) + midWeave) * effDt;
                pt.y += (dy * invR * warpSpd) * effDt;

                if (std::abs(pt.x) > 1.18f || std::abs(pt.y) > 1.18f || r < 0.03f) {
                    const float ang = nextRand01() * 6.2831853f;
                    const float spawnR = 0.05f + nextRand01() * 0.12f;
                    pt.x = cx + std::cos(ang) * spawnR;
                    pt.y = cy + std::sin(ang) * spawnR;
                }
                sizeScale = 1.0f + bandEnergy * 0.35f + beat * 0.25f;
            } else if (sceneId == 10) {
                // Prism Highway: forward stream + 3D serpentine weaving on mids + radial pulse on bass
                const float cx = 0.0f;
                const float cy = -0.18f;
                const float dx = pt.x - cx;
                const float dy = pt.y - cy;
                const float r = std::sqrt(dx * dx + dy * dy + 1e-4f);
                const float invR = 1.0f / r;
                const float warpSpd = (0.24f + pt.vy * 0.36f) * (0.45f + r * 1.35f)
                                    * (1.0f + bandEnergy * 0.35f + beat * 0.45f);

                const float midWeave = std::sin(pt.phase * 10.0f + swayPhase * 1.2f) * mid * 0.22f;

                pt.x += ((dx * invR * warpSpd) + midWeave) * effDt;
                pt.y += (dy * invR * warpSpd) * effDt;

                if (std::abs(pt.x) > 1.18f || std::abs(pt.y) > 1.18f || r < 0.03f) {
                    const float ang = nextRand01() * 6.2831853f;
                    const float spawnR = 0.06f + nextRand01() * 0.14f;
                    pt.x = cx + std::cos(ang) * spawnR;
                    pt.y = cy + std::sin(ang) * spawnR;
                }
                sizeScale = 1.0f + bandEnergy * 0.50f + beat * 0.35f;
            } else if (sceneId == 3) {
                // Abyssal Garden: untouched gentle underwater bubbles
                pt.x += (std::sin(pt.phase * 14.0f + pt.y * 4.5f) * 0.10f + 0.025f) * effDt * depthSpeed;
                pt.y += (0.12f + pt.vy * 0.24f) * effDt * depthSpeed;
                if (pt.y > 1.14f) {
                    pt.y = -1.12f;
                    pt.x = nextRand01() * 2.1f - 1.05f;
                }
                if (pt.x > 1.14f) pt.x = -1.14f;
            } else if (sceneId == 5) {
                // Abyssal Ocean: bioluminescent plankton dancing in harmonic currents
                pt.x += (pt.vx * 0.45f + std::sin(pt.phase * 9.0f + swayPhase * 0.9f)
                      * (0.05f + mid * 0.22f + bandEnergy * 0.18f)) * effDt * depthSpeed;
                pt.y += (0.045f + pt.vy * 0.09f) * (1.0f + bass * 0.95f + beat * 1.55f + bandEnergy * 0.65f) * effDt * depthSpeed;
                if (pt.y > 1.12f) {
                    pt.y = -1.12f;
                    pt.x = nextRand01() * 2.0f - 1.0f;
                }
                if (pt.x > 1.14f) pt.x = -1.14f;
                if (pt.x < -1.14f) pt.x = 1.14f;
                sizeScale = 1.0f + bandEnergy * 0.42f;
            } else if (sceneId == 8) {
                // Bass Fountains: rising ballistic sparks launching from the 5 emitter columns
                const int emIdx = i % 5;
                const float emBand = hasAudio ? smoothBands_[static_cast<size_t>(std::min(emIdx * 2, 7))] : 0.0f;
                const float emLift = hasAudio ? (1.0f + emBand * 1.45f + bass * 0.85f + beat * 1.80f) : 0.20f;
                pt.x += std::sin(pt.phase * 14.0f + swayPhase * 1.2f) * (0.08f + mid * 0.16f + high * 0.12f) * effDt;
                pt.y += (0.24f + pt.vy * 0.46f) * emLift * effDt;
                if (pt.y > 0.95f || pt.y < -0.78f) {
                    const float normX = (static_cast<float>(emIdx) / 4.0f) * 2.0f - 1.0f;
                    pt.x = normX * 0.78f + (nextRand01() - 0.5f) * 0.14f;
                    pt.y = -0.68f + nextRand01() * 0.12f;
                }
                sizeScale = 1.0f + emBand * 0.45f;
            } else if (sceneId == 9) {
                // Clarity Lanterns: warm floating stardust swaying with mids/highs and rising on beats
                pt.x += std::sin(pt.phase * 10.0f + pt.y * 3.0f + swayPhase * 0.9f)
                      * (0.06f + mid * 0.20f + bandEnergy * 0.16f) * effDt;
                pt.y += (0.08f + pt.vy * 0.14f) * (1.0f + bass * 0.75f + beat * 1.35f + bandEnergy * 0.55f) * effDt;
                if (pt.y > 1.12f) {
                    pt.y = -0.85f;
                    pt.x = nextRand01() * 2.0f - 1.0f;
                }
                if (pt.x > 1.14f) pt.x = -1.14f;
                if (pt.x < -1.14f) pt.x = 1.14f;
                sizeScale = 1.0f + bandEnergy * 0.35f;
            } else {
                // Aurora Lake (4), Orbital Planet (6): cosmic stardust weaving & breathing radially to the beat
                pt.x += (pt.vx * 0.4f * midSway + std::sin(pt.phase * 11.0f + swayPhase * 0.9f)
                      * (0.04f + mid * 0.18f + high * 0.10f + bandEnergy * 0.14f)) * effDt;
                pt.y += (0.04f + pt.vy * 0.08f) * particleBeat * effDt;
                const float breath = beat * 0.24f * effDt;
                pt.x += pt.x * breath;
                pt.y += pt.y * breath;
                if (pt.y > 1.12f) pt.y = -1.12f;
                if (pt.y < -1.12f) pt.y = 1.12f;
                if (pt.x > 1.12f) pt.x = -1.12f;
                if (pt.x < -1.12f) pt.x = 1.12f;
                sizeScale = 1.0f + bandEnergy * 0.35f;
            }
        }

        const int base = i * 5;
        instanceData_[base + 0] = pt.x;
        instanceData_[base + 1] = pt.y;
        instanceData_[base + 2] = pt.z;
        instanceData_[base + 3] = pt.size * sizeScale;
        instanceData_[base + 4] = pt.phase;
    }
}

void AmbientGlEngine::renderSceneToFbo(int sceneId, const Framebuffer& target, float timeSec, float lightning, float crackle) {
    const int idx = std::clamp(sceneId, 0, kSceneCount - 1);
    ensureSceneCompiled(idx);
    const auto& sp = scenePrograms_[idx];
    if (!sp.program || !target.fbo) return;

    glBindFramebuffer(GL_FRAMEBUFFER, target.fbo);
    static constexpr GLenum kColorAtt = GL_COLOR_ATTACHMENT0;
    glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, &kColorAtt);
    glViewport(0, 0, target.width, target.height);
    glUseProgram(sp.program);
    if (sp.uResolution >= 0) glUniform2f(sp.uResolution, static_cast<float>(target.width), static_cast<float>(target.height));
    if (sp.uTime >= 0) glUniform1f(sp.uTime, timeSec);
    if (sp.uBass >= 0) glUniform1f(sp.uBass, smoothBass_);
    if (sp.uMid >= 0) glUniform1f(sp.uMid, smoothMid_);
    if (sp.uHigh >= 0) glUniform1f(sp.uHigh, smoothHigh_);
    if (sp.uSpecA >= 0) {
        glUniform4f(sp.uSpecA, smoothBands_[0], smoothBands_[1], smoothBands_[2], smoothBands_[3]);
    }
    if (sp.uSpecB >= 0) {
        glUniform4f(sp.uSpecB, smoothBands_[4], smoothBands_[5], smoothBands_[6], smoothBands_[7]);
    }
    if (sp.uBeat >= 0) glUniform1f(sp.uBeat, beatPulse_);
    if (sp.uLightning >= 0) glUniform1f(sp.uLightning, lightning);
    if (sp.uCrackle >= 0) glUniform1f(sp.uCrackle, crackle);
    if (sp.uNoiseTex >= 0 && noiseTex_) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, noiseTex_);
        glUniform1i(sp.uNoiseTex, 0);
    }

    glBindVertexArray(quadVao_);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);
}

void AmbientGlEngine::renderParticles(int activeWeather, int sceneId, float timeSec, float lightning, int activeCount) {
    if (!particleProgram_ || !fboCurr_.fbo || activeCount <= 0) return;

    glBindFramebuffer(GL_FRAMEBUFFER, fboCurr_.fbo);
    glViewport(0, 0, fboCurr_.width, fboCurr_.height);
    glEnable(GL_BLEND);
    glBlendFunc(GL_ONE, GL_ONE);

    glBindBuffer(GL_ARRAY_BUFFER, particleInstanceVbo_);
    const auto uploadBytes =
        static_cast<GLsizeiptr>(activeCount) * 5 * static_cast<GLsizeiptr>(sizeof(float));
    glBufferSubData(GL_ARRAY_BUFFER, 0, uploadBytes, instanceData_.data());

    glUseProgram(particleProgram_);
    if (pUResolution_ >= 0) glUniform2f(pUResolution_, static_cast<float>(fboCurr_.width), static_cast<float>(fboCurr_.height));
    if (pUWeather_ >= 0) glUniform1i(pUWeather_, activeWeather);
    if (pUScene_ >= 0) glUniform1i(pUScene_, sceneId);
    if (pUTime_ >= 0) glUniform1f(pUTime_, timeSec);
    if (pULightning_ >= 0) glUniform1f(pULightning_, lightning);
    if (pUBass_ >= 0) glUniform1f(pUBass_, smoothBass_);
    if (pUMid_ >= 0) glUniform1f(pUMid_, smoothMid_);
    if (pUHigh_ >= 0) glUniform1f(pUHigh_, smoothHigh_);
    if (pUBeat_ >= 0) glUniform1f(pUBeat_, beatPulse_);

    glBindVertexArray(particleVao_);
    glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, activeCount);
    glBindVertexArray(0);
    glDisable(GL_BLEND);
}

void AmbientGlEngine::initFireworks() {
    for (auto& r : fwRockets_) r.active = false;
    for (auto& s : fwSparks_) s.active = false;
    fwSparkCursor_ = 0;
    nextFwLaunchTimer_ = 0.08f;
    // Queue two opening rockets immediately so the show begins on frame 1
    launchFireworkRocket();
}

void AmbientGlEngine::spawnFireworkSpark(float x, float y, float vx, float vy,
                                         float r, float g, float b, float maxLife,
                                         float size, float drag, float gravity,
                                         float softness, bool twinkle) {
    FireworkSpark& s = fwSparks_[fwSparkCursor_];
    fwSparkCursor_ = (fwSparkCursor_ + 1) % kMaxFireworkSparks;
    s.x = x;
    s.y = y;
    s.vx = vx;
    s.vy = vy;
    s.r = r;
    s.g = g;
    s.b = b;
    s.life = 0.0f;
    s.maxLife = std::max(maxLife, 0.15f);
    s.size = size;
    s.drag = drag;
    s.gravity = gravity;
    s.softness = softness;
    s.twinkle = twinkle;
    s.active = true;
}

void AmbientGlEngine::launchFireworkRocket() {
    // Rich curated HDR pyrotechnic palettes (strontium crimson, gold, cyan-sapphire, emerald, magenta, coral)
    static constexpr float kPalettes[7][3] = {
        {1.75f, 0.24f, 0.34f}, // Ruby Crimson
        {1.70f, 1.24f, 0.36f}, // Champagne Gold
        {0.22f, 1.28f, 1.85f}, // Electric Cyan
        {0.30f, 1.65f, 0.68f}, // Barium Emerald
        {1.48f, 0.32f, 1.78f}, // Royal Violet
        {1.82f, 0.64f, 0.18f}, // Sunset Amber
        {1.65f, 0.42f, 1.05f}  // Neon Rose
    };

    for (auto& rocket : fwRockets_) {
        if (rocket.active) continue;
        rocket.active = true;
        rocket.x = -0.68f + nextRand01() * 1.36f;
        rocket.y = -0.46f;
        rocket.targetY = 0.12f + nextRand01() * 0.56f;
        rocket.vx = (nextRand01() - 0.5f) * 0.18f;
        rocket.vy = 0.88f + nextRand01() * 0.38f;
        const int pal = static_cast<int>(nextRand01() * 7.0f) % 7;
        rocket.r = kPalettes[pal][0];
        rocket.g = kPalettes[pal][1];
        rocket.b = kPalettes[pal][2];
        rocket.style = static_cast<int>(nextRand01() * 4.0f) % 4;
        rocket.trailAccum = 0.0f;
        break;
    }
}

void AmbientGlEngine::explodeFirework(const FireworkRocket& rocket) {
    constexpr float kTwoPi = 6.2831853f;
    const float aspect = static_cast<float>(std::max(fboCurr_.width, 1))
                       / static_cast<float>(std::max(fboCurr_.height, 1));
    const float invAspect = 1.0f / std::max(aspect, 0.5f);

    // Vivid HDR sky-illumination flash halo at burst epicenter
    spawnFireworkSpark(rocket.x, rocket.y, 0.0f, 0.0f,
                       rocket.r * 0.95f, rocket.g * 0.95f, rocket.b * 0.95f,
                       0.46f, 0.58f, 0.96f, 0.0f, 1.0f, false);
    // Hot white-gold central flash core
    spawnFireworkSpark(rocket.x, rocket.y, 0.0f, 0.0f,
                       1.9f, 1.82f, 1.65f,
                       0.18f, 0.22f, 0.92f, 0.0f, 1.0f, false);

    // Secondary complementary hue for dual-tone bursts
    const float secR = std::clamp(1.65f - rocket.r * 0.45f + 0.35f, 0.25f, 1.85f);
    const float secG = std::clamp(1.55f - rocket.g * 0.35f + 0.25f, 0.25f, 1.85f);
    const float secB = std::clamp(1.75f - rocket.b * 0.45f + 0.35f, 0.30f, 1.90f);

    const float densityScale = isLowEndGpu_ ? 0.72f : 1.0f;

    if (rocket.style == 0) {
        // Style 0: Classic Chrysanthemum (dense spherical flower + inner contrasting pistil)
        const int outerCount = static_cast<int>(92.0f * densityScale);
        const float burstPower = 0.52f + nextRand01() * 0.24f;
        for (int i = 0; i < outerCount; ++i) {
            const float angle = (static_cast<float>(i) + nextRand01() * 0.7f) * (kTwoPi / static_cast<float>(outerCount));
            // 3D sphere projection for volumetric depth
            const float z = nextRand01() * 2.0f - 1.0f;
            const float ringR = std::sqrt(std::max(1.0f - z * z, 0.04f));
            const float spd = burstPower * (0.76f + 0.28f * ringR) * (0.90f + nextRand01() * 0.20f);
            const float vx = std::cos(angle) * spd * invAspect;
            const float vy = std::sin(angle) * spd;
            spawnFireworkSpark(rocket.x, rocket.y, vx, vy,
                               rocket.r, rocket.g, rocket.b,
                               1.55f + nextRand01() * 0.55f,
                               0.015f + nextRand01() * 0.008f,
                               0.22f, 0.26f, 0.0f, (i % 5 == 0));
        }
        const int coreCount = static_cast<int>(28.0f * densityScale);
        for (int i = 0; i < coreCount; ++i) {
            const float angle = static_cast<float>(i) * (kTwoPi / static_cast<float>(coreCount));
            const float spd = burstPower * 0.42f * (0.85f + nextRand01() * 0.3f);
            spawnFireworkSpark(rocket.x, rocket.y,
                               std::cos(angle) * spd * invAspect,
                               std::sin(angle) * spd,
                               secR, secG, secB,
                               1.15f + nextRand01() * 0.35f,
                               0.014f, 0.24f, 0.22f, 0.0f, true);
        }
    } else if (rocket.style == 1) {
        // Style 1: Golden Willow / Brocade Crown (long cascading shimmering golden arcs)
        const int count = static_cast<int>(104.0f * densityScale);
        const float burstPower = 0.56f + nextRand01() * 0.22f;
        for (int i = 0; i < count; ++i) {
            const float angle = nextRand01() * kTwoPi;
            const float rad = std::sqrt(nextRand01());
            const float spd = burstPower * (0.35f + 0.65f * rad);
            const float vx = std::cos(angle) * spd * invAspect;
            const float vy = std::sin(angle) * spd;
            const float warmShift = 0.85f + nextRand01() * 0.30f;
            spawnFireworkSpark(rocket.x, rocket.y, vx, vy,
                               1.72f * warmShift, 1.24f * warmShift, 0.38f * warmShift,
                               2.25f + nextRand01() * 0.85f,
                               0.014f + nextRand01() * 0.006f,
                               0.30f, 0.34f, 0.0f, true);
        }
    } else if (rocket.style == 2) {
        // Style 2: 3D Tilted Dual Neon Ring (Saturn burst)
        const float tilt = -0.55f + nextRand01() * 1.10f;
        const float squash = 0.36f + nextRand01() * 0.28f;
        const float ct = std::cos(tilt);
        const float st = std::sin(tilt);
        const int ringCount = static_cast<int>(64.0f * densityScale);
        const float ringSpd = 0.62f + nextRand01() * 0.18f;
        for (int i = 0; i < ringCount; ++i) {
            const float a = static_cast<float>(i) * (kTwoPi / static_cast<float>(ringCount));
            const float lx = std::cos(a) * ringSpd;
            const float ly = std::sin(a) * ringSpd * squash;
            const float vx = (lx * ct - ly * st) * invAspect;
            const float vy = (lx * st + ly * ct);
            spawnFireworkSpark(rocket.x, rocket.y, vx, vy,
                               rocket.r, rocket.g, rocket.b,
                               1.60f + nextRand01() * 0.35f,
                               0.017f, 0.26f, 0.19f, 0.0f, false);
        }
        // Inner perpendicular neon ring + central star ball
        const int innerCount = static_cast<int>(40.0f * densityScale);
        for (int i = 0; i < innerCount; ++i) {
            const float a = static_cast<float>(i) * (kTwoPi / static_cast<float>(innerCount));
            const float spd = ringSpd * 0.48f * (0.90f + nextRand01() * 0.2f);
            spawnFireworkSpark(rocket.x, rocket.y,
                               std::cos(a) * spd * invAspect,
                               std::sin(a) * spd,
                               secR, secG, secB,
                               1.35f + nextRand01() * 0.35f,
                               0.015f, 0.26f, 0.24f, 0.0f, true);
        }
    } else {
        // Style 3: Multi-Color Strobe Peony (bi-color glitter finale burst)
        const int count = static_cast<int>(96.0f * densityScale);
        const float burstPower = 0.50f + nextRand01() * 0.28f;
        for (int i = 0; i < count; ++i) {
            const float a = nextRand01() * kTwoPi;
            const float z = nextRand01() * 2.0f - 1.0f;
            const float r3d = std::sqrt(std::max(1.0f - z * z, 0.05f));
            const float spd = burstPower * (0.45f + 0.58f * r3d);
            const bool alt = (i & 1) == 0;
            spawnFireworkSpark(rocket.x, rocket.y,
                               std::cos(a) * spd * invAspect,
                               std::sin(a) * spd,
                               alt ? rocket.r : secR,
                               alt ? rocket.g : secG,
                               alt ? rocket.b : secB,
                               1.65f + nextRand01() * 0.60f,
                               0.016f + nextRand01() * 0.007f,
                               0.20f, 0.25f, 0.0f, true);
        }
    }
}

void AmbientGlEngine::updateAndRenderFireworks(float dt, float timeSec) {
    if (!fireworkProgram_ || !fboCurr_.fbo) return;

    // Horizon in NDC matches horizonY = 0.27 in kSceneFireworks -> 2 * 0.27 - 1 = -0.46
    constexpr float kHorizonNdc = -0.46f;

    // Launch cadence reacts to music bass + triggers rockets on strong kick beats
    const float bassSpeedup = 1.0f + std::clamp(smoothBass_, 0.0f, 1.2f) * 0.95f + beatPulse_ * 0.75f;
    nextFwLaunchTimer_ -= dt * bassSpeedup;
    if (beatPulse_ > 0.42f && fwBeatCooldown_ <= 0.0f) {
        launchFireworkRocket();
        fwBeatCooldown_ = 0.42f;
        nextFwLaunchTimer_ = std::max(nextFwLaunchTimer_, 0.35f);
    } else if (nextFwLaunchTimer_ <= 0.0f) {
        launchFireworkRocket();
        // Occasional double salvo for festive rhythm
        if (nextRand01() < 0.34f + beatPulse_ * 0.25f) {
            launchFireworkRocket();
        }
        nextFwLaunchTimer_ = 0.65f + nextRand01() * 1.05f;
    }

    const float fwBeatScale = 1.0f + smoothBass_ * 0.18f + beatPulse_ * 0.35f;
    const float fwGlowBoost = 1.0f + smoothHigh_ * 0.25f + beatPulse_ * 0.38f;
    const float fwMotionBoost = 1.0f + smoothBass_ * 0.35f + beatPulse_ * 0.55f;

    int instCount = 0;
    auto pushInstance = [&](float x, float y, float size, float mode,
                            float r, float g, float b, float alpha,
                            float vx, float vy) {
        if (instCount >= kMaxFireworkInstances || alpha <= 0.004f) return;
        const size_t base = static_cast<size_t>(instCount) * 10;
        fwInstanceData_[base + 0] = x;
        fwInstanceData_[base + 1] = y;
        fwInstanceData_[base + 2] = size;
        fwInstanceData_[base + 3] = mode;
        fwInstanceData_[base + 4] = r;
        fwInstanceData_[base + 5] = g;
        fwInstanceData_[base + 6] = b;
        fwInstanceData_[base + 7] = alpha;
        fwInstanceData_[base + 8] = vx;
        fwInstanceData_[base + 9] = vy;
        ++instCount;
    };

    // Helper to emit a horizontally wave-rippled bay water reflection below kHorizonNdc
    auto pushWaterReflection = [&](float x, float y, float size, bool isHalo,
                                   float r, float g, float b, float alpha) {
        if (y <= kHorizonNdc) return;
        const float above = y - kHorizonNdc;
        const float refY = kHorizonNdc - above * 0.44f;
        if (refY < -1.06f) return;
        const float depth = std::clamp((kHorizonNdc - refY) / 0.54f, 0.0f, 1.0f);
        const float wave = std::sin(timeSec * 5.6f + refY * 38.0f + x * 9.0f)
                         * (0.010f + depth * 0.036f) * (1.0f + smoothMid_ * 0.45f);
        const float refAlpha = alpha * (isHalo ? 0.38f : 0.42f) * (1.0f - depth * 0.32f);
        pushInstance(x + wave, refY, size * (isHalo ? 0.85f : 1.15f),
                     isHalo ? 2.0f : -1.0f, r, g, b, refAlpha, 0.0f, 0.0f);
    };

    // 1. Update ascending pyrotechnic rockets + golden fuse trail + bay reflection
    for (auto& rocket : fwRockets_) {
        if (!rocket.active) continue;
        rocket.x += rocket.vx * dt;
        rocket.y += rocket.vy * dt * (1.0f + smoothBass_ * 0.25f + beatPulse_ * 0.35f);
        rocket.vy -= 0.42f * dt;

        // Emit golden tail sparks behind rising rocket
        rocket.trailAccum += dt;
        if (rocket.trailAccum >= 0.022f) {
            rocket.trailAccum = 0.0f;
            spawnFireworkSpark(rocket.x, rocket.y,
                               rocket.vx * 0.15f + (nextRand01() - 0.5f) * 0.06f,
                               -0.12f - nextRand01() * 0.10f,
                               1.65f, 1.12f, 0.46f,
                               0.26f + nextRand01() * 0.14f,
                               0.011f, 0.18f, 0.25f, 0.0f, false);
        }

        // Rocket comet head + subtle halo
        pushInstance(rocket.x, rocket.y, 0.018f * fwBeatScale, 0.0f, 1.9f, 1.55f, 0.92f, 1.0f, rocket.vx, rocket.vy);
        pushInstance(rocket.x, rocket.y, 0.10f * fwBeatScale, 1.0f, rocket.r, rocket.g, rocket.b, 0.26f * fwGlowBoost, 0.0f, 0.0f);
        pushWaterReflection(rocket.x, rocket.y, 0.024f * fwBeatScale, false, 1.6f, 1.25f, 0.72f, 0.75f);

        if (rocket.y >= rocket.targetY || rocket.vy <= 0.12f) {
            explodeFirework(rocket);
            rocket.active = false;
        }
    }

    // 2. Update starburst sparks & sky halos + mirrored bay water reflections
    for (auto& s : fwSparks_) {
        if (!s.active) continue;
        s.life += dt;
        if (s.life >= s.maxLife) {
            s.active = false;
            continue;
        }

        const float progress = s.life / s.maxLife;
        const bool isHalo = (s.softness > 0.5f);

        if (!isHalo) {
            const float damping = std::exp(-s.drag * dt * 4.5f);
            s.vx *= damping;
            s.vy = s.vy * damping - s.gravity * dt;
            s.x += s.vx * dt * fwMotionBoost;
            s.y += s.vy * dt * fwMotionBoost;
        }

        // Fade curve: punchy bright peak -> smooth incandescent cool-down
        float alpha = isHalo
            ? std::pow(std::max(1.0f - progress, 1e-4f), 2.1f) * 0.46f * fwGlowBoost
            : std::pow(std::max(1.0f - progress, 1e-4f), 1.45f) * fwGlowBoost;

        if (s.twinkle && progress > 0.35f) {
            const float strobe = 0.38f + 0.62f * std::abs(std::sin(timeSec * 24.0f + s.x * 37.0f + s.y * 29.0f));
            alpha *= strobe;
        }

        const float curSize = isHalo
            ? s.size * (0.65f + progress * 0.75f) * fwBeatScale
            : s.size * (1.0f - progress * 0.38f) * fwBeatScale;

        // Clip falling sparks right at the water surface
        if (!isHalo && s.y < kHorizonNdc) {
            s.active = false;
            continue;
        }

        pushInstance(s.x, s.y, curSize, isHalo ? 1.0f : 0.0f,
                     s.r, s.g, s.b, alpha, s.vx, s.vy);
        pushWaterReflection(s.x, s.y, curSize, isHalo, s.r, s.g, s.b, alpha);
    }

    if (instCount <= 0) return;

    glBindFramebuffer(GL_FRAMEBUFFER, fboCurr_.fbo);
    glViewport(0, 0, fboCurr_.width, fboCurr_.height);
    glEnable(GL_BLEND);
    glBlendFunc(GL_ONE, GL_ONE);

    glBindBuffer(GL_ARRAY_BUFFER, fireworkInstanceVbo_);
    const auto uploadBytes =
        static_cast<GLsizeiptr>(instCount) * 10 * static_cast<GLsizeiptr>(sizeof(float));
    glBufferSubData(GL_ARRAY_BUFFER, 0, uploadBytes, fwInstanceData_.data());

    glUseProgram(fireworkProgram_);
    if (fwUResolution_ >= 0) {
        glUniform2f(fwUResolution_, static_cast<float>(fboCurr_.width), static_cast<float>(fboCurr_.height));
    }

    glBindVertexArray(fireworkVao_);
    glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, instCount);
    glBindVertexArray(0);
    glDisable(GL_BLEND);
}

void AmbientGlEngine::runKawaseBlur(const Framebuffer& src, const Framebuffer& dst, float offset) const {
    if (!kawaseProgram_ || !src.tex || !dst.fbo) return;

    glBindFramebuffer(GL_FRAMEBUFFER, dst.fbo);
    static constexpr GLenum kColorAtt = GL_COLOR_ATTACHMENT0;
    glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, &kColorAtt);
    glViewport(0, 0, dst.width, dst.height);
    glUseProgram(kawaseProgram_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, src.tex);
    if (kUTex_ >= 0) glUniform1i(kUTex_, 0);
    if (kUTexelSize_ >= 0) {
        glUniform2f(kUTexelSize_, 1.0f / static_cast<float>(src.width), 1.0f / static_cast<float>(src.height));
    }
    if (kUOffset_ >= 0) glUniform1f(kUOffset_, offset);

    glBindVertexArray(quadVao_);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);
}

void AmbientGlEngine::onDrawFrame() {
    if (!initialized_ || !fboCurr_.fbo) return;

    const int64_t now = monotonicNanos();
    const float rawDtMs = static_cast<float>(now - lastFrameNanos_) / 1e6f;
    const float activeGpuMs = std::max(rawDtMs - lastSleepMs_, 4.0f);
    lastSleepMs_ = 0.0f;
    float dt = std::clamp(rawDtMs / 1000.0f, 0.001f, 0.06f);
    lastFrameNanos_ = now;
    const float timeSec = std::fmod(static_cast<float>(now - startNanos_) / 1e9f, 3600.0f);

    updateDynamicResolution(activeGpuMs);

    ++fpsFrameCount_;
    const int64_t fpsElapsedNs = now - fpsLogLastNanos_;
    if (fpsElapsedNs >= 5000000000LL) {
        const float fps = static_cast<float>(fpsFrameCount_) / (static_cast<float>(fpsElapsedNs) / 1e9f);
        LOGI("Telemetry | FPS=%.1f activeGpu=%.1fms res=%dx%d scene=%d deckBlur=%.2f",
             fps, emaFrameMs_, fboCurr_.width, fboCurr_.height, currentScene_, smoothDeckBlur_);
        fpsFrameCount_ = 0;
        fpsLogLastNanos_ = now;
    }

    const float targetBass = targetBass_.load(std::memory_order_relaxed);
    const float targetMid = targetMid_.load(std::memory_order_relaxed);
    const float targetHigh = targetHigh_.load(std::memory_order_relaxed);
    const float levelAttack = std::min(dt * 16.0f, 1.0f);
    const float levelRelease = std::min(dt * 8.5f, 1.0f);
    smoothBass_ += (targetBass - smoothBass_) * ((targetBass > smoothBass_) ? levelAttack : levelRelease);
    smoothMid_ += (targetMid - smoothMid_) * ((targetMid > smoothMid_) ? levelAttack : levelRelease);
    smoothHigh_ += (targetHigh - smoothHigh_) * ((targetHigh > smoothHigh_) ? levelAttack : levelRelease);

    const float bandAttack = std::min(dt * 18.0f, 1.0f);
    const float bandRelease = std::min(dt * 10.0f, 1.0f);
    for (size_t i = 0; i < smoothBands_.size(); ++i) {
        const float targetBand = targetBands_[i].load(std::memory_order_relaxed);
        const float alpha = (targetBand > smoothBands_[i]) ? bandAttack : bandRelease;
        smoothBands_[i] += (targetBand - smoothBands_[i]) * alpha;
    }

    slowBassAvg_ += (smoothBass_ - slowBassAvg_) * std::min(dt * 2.4f, 1.0f);
    const float bassDelta = smoothBass_ - slowBassAvg_;
    if (bassDelta > 0.08f && smoothBass_ > 0.16f) {
        beatPulse_ = std::max(beatPulse_, std::clamp(bassDelta * 3.6f, 0.0f, 1.0f));
    }
    beatPulse_ *= std::exp(-dt * 6.0f);
    if (fwBeatCooldown_ > 0.0f) {
        fwBeatCooldown_ = std::max(0.0f, fwBeatCooldown_ - dt);
    }
    // Monotonic phase accumulator for jitter-free musical sway/waves across particles
    musicPhase_ = std::fmod(musicPhase_ + dt * (1.0f + smoothMid_ * 1.6f + beatPulse_ * 1.4f), 6283.1853f);

    const float targetBlur = requestedDeckBlur_.load(std::memory_order_relaxed);
    smoothDeckBlur_ += (targetBlur - smoothDeckBlur_) * std::min(dt * 6.5f, 1.0f);

    const int reqScene = requestedScene_.load(std::memory_order_relaxed);
    if (reqScene != currentScene_) {
        prevScene_ = currentScene_;
        currentScene_ = reqScene;
        ensureSceneCompiled(currentScene_);
        if (hasValidPrevFrame_) {
            std::swap(fboCurr_, fboPrev_);
            crossfade_ = 0.0f;
        } else {
            crossfade_ = 1.0f;
        }
    }
    if (crossfade_ < 1.0f) {
        crossfade_ = std::min(1.0f, crossfade_ + dt * 1.65f);
    }

    const int activeWeather = requestedWeather_.load(std::memory_order_relaxed);
    // Underwater scenes (Abyssal Garden & Abyssal Ocean): suppress surface rain/snow/fog/lightning
    const bool isUnderwater = (currentScene_ == 3 || currentScene_ == 5);
    const int effectiveWeather = isUnderwater ? 0 : activeWeather;

    const float dspThunder = globalSoundscapeDsp().getThunderFlash();
    const float dspCrackle = globalSoundscapeDsp().getFireCracklePulse();

    if (effectiveWeather == 3) {
        nextStormFlashTimer_ -= dt;
        if (nextStormFlashTimer_ <= 0.0f) {
            stormFlash_ = 0.92f;
            nextStormFlashTimer_ = 4.0f + nextRand01() * 6.5f;
        }
    }
    stormFlash_ = std::max(stormFlash_ * std::exp(-dt * 4.5f), dspThunder);
    const float effectiveLightning = isUnderwater ? 0.0f : stormFlash_;

    const int activeParticles = computeActiveParticleCount(effectiveWeather, currentScene_);
    updateParticles(dt, effectiveWeather, currentScene_, activeParticles);

    // Pass 1: Render active scene to HDR FBO
    renderSceneToFbo(currentScene_, fboCurr_, timeSec, effectiveLightning, dspCrackle);
    if (crossfade_ < 0.999f && !isLowEndGpu_) {
        renderSceneToFbo(prevScene_, fboPrev_, timeSec, effectiveLightning, dspCrackle);
    }
    hasValidPrevFrame_ = true;

    // Pass 1.5: Additive 3D GPU Instanced Weather & Ambient Particles
    renderParticles(effectiveWeather, currentScene_, timeSec, effectiveLightning, activeParticles);

    // Pass 1.6: GPU-Instanced HDR Pyrotechnic Fireworks + Live Water Reflections (Scene 7)
    if (currentScene_ == 7) {
        updateAndRenderFireworks(dt, timeSec);
    }

    // Pass 2: Dual-Kawase HDR Bloom + Live Glass Bokeh Blur
    const float blurStrength = 1.0f + smoothDeckBlur_ * 2.4f;
    if (isLowEndGpu_) {
        runKawaseBlur(fboCurr_, fboBlurB_, smoothDeckBlur_ > 0.15f ? (2.4f * blurStrength) : 1.5f);
    } else {
        runKawaseBlur(fboCurr_, fboBlurA_, 1.3f * blurStrength);
        runKawaseBlur(fboBlurA_, fboBlurB_, 2.4f * blurStrength);
        if (smoothDeckBlur_ > 0.15f) {
            runKawaseBlur(fboBlurB_, fboBlurA_, 3.0f * blurStrength);
            runKawaseBlur(fboBlurA_, fboBlurB_, 2.0f * blurStrength);
        }
    }

    // Pass 3: Final Composite -> Screen (Crossfade + Bloom + Bokeh + Fog + ACES Tone Map + Dither)
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glClear(GL_COLOR_BUFFER_BIT);
    glViewport(0, 0, width_, height_);
    glUseProgram(compositeProgram_);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, fboCurr_.tex);
    if (cUSceneCurr_ >= 0) glUniform1i(cUSceneCurr_, 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, fboPrev_.tex);
    if (cUScenePrev_ >= 0) glUniform1i(cUScenePrev_, 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, fboBlurB_.tex);
    if (cUBlurTex_ >= 0) glUniform1i(cUBlurTex_, 2);

    if (cUCrossfade_ >= 0) glUniform1f(cUCrossfade_, crossfade_);
    if (cUDeckBlur_ >= 0) glUniform1f(cUDeckBlur_, smoothDeckBlur_);
    if (cUFogAmount_ >= 0) glUniform1f(cUFogAmount_, (!isUnderwater && activeWeather == 4) ? 1.0f : 0.0f);
    if (cULightning_ >= 0) glUniform1f(cULightning_, effectiveLightning);
    if (cUTime_ >= 0) glUniform1f(cUTime_, timeSec);

    glBindVertexArray(quadVao_);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);

    // Yield Mali TV GPU queue when Holographic Deck UI is open so Compose D-Pad stays locked at 60 FPS
    if (isLowEndGpu_ && smoothDeckBlur_ > 0.5f) {
        const int64_t elapsedNs = monotonicNanos() - now;
        constexpr int64_t kDeckTargetNs = 75000000LL;
        if (elapsedNs < kDeckTargetNs) {
            const int64_t sleepNs = kDeckTargetNs - elapsedNs;
            lastSleepMs_ = static_cast<float>(sleepNs) / 1e6f;
            timespec req{};
            req.tv_sec = static_cast<time_t>(sleepNs / 1000000000LL);
            req.tv_nsec = static_cast<long>(sleepNs % 1000000000LL);
            nanosleep(&req, nullptr);
        }
    }
}

void AmbientGlEngine::release() {
    if (!initialized_) return;
    destroyFramebuffer(fboCurr_);
    destroyFramebuffer(fboPrev_);
    destroyFramebuffer(fboBlurA_);
    destroyFramebuffer(fboBlurB_);

    for (auto& sp : scenePrograms_) {
        if (sp.program) {
            glDeleteProgram(sp.program);
            sp.program = 0;
        }
    }
    if (fsVert_) { glDeleteShader(fsVert_); fsVert_ = 0; }
    if (particleProgram_) { glDeleteProgram(particleProgram_); particleProgram_ = 0; }
    if (fireworkProgram_) { glDeleteProgram(fireworkProgram_); fireworkProgram_ = 0; }
    if (kawaseProgram_) { glDeleteProgram(kawaseProgram_); kawaseProgram_ = 0; }
    if (compositeProgram_) { glDeleteProgram(compositeProgram_); compositeProgram_ = 0; }

    if (quadVao_) { glDeleteVertexArrays(1, &quadVao_); quadVao_ = 0; }
    if (quadVbo_) { glDeleteBuffers(1, &quadVbo_); quadVbo_ = 0; }
    if (noiseTex_) { glDeleteTextures(1, &noiseTex_); noiseTex_ = 0; }
    if (particleVao_) { glDeleteVertexArrays(1, &particleVao_); particleVao_ = 0; }
    if (particleQuadVbo_) { glDeleteBuffers(1, &particleQuadVbo_); particleQuadVbo_ = 0; }
    if (particleInstanceVbo_) { glDeleteBuffers(1, &particleInstanceVbo_); particleInstanceVbo_ = 0; }
    if (fireworkVao_) { glDeleteVertexArrays(1, &fireworkVao_); fireworkVao_ = 0; }
    if (fireworkInstanceVbo_) { glDeleteBuffers(1, &fireworkInstanceVbo_); fireworkInstanceVbo_ = 0; }

    hasValidPrevFrame_ = false;
    initialized_ = false;
}

AmbientGlEngine& globalGlEngine() {
    static AmbientGlEngine instance;
    return instance;
}

} // namespace deepnight::ambient
