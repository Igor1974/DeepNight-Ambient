#pragma once

#include <GLES3/gl3.h>
#include <array>
#include <atomic>
#include <cstdint>

namespace deepnight::ambient {

static constexpr int kSceneCount = 11;
static constexpr int kMaxParticles = 700;
static constexpr int kMaxFireworkRockets = 5;
static constexpr int kMaxFireworkSparks = 640;
static constexpr int kMaxFireworkInstances = kMaxFireworkSparks * 2 + 48;

// Weather FX modes rendered by C++ particle physics + GLES 3.0 composite pass
// 0=Clear/SceneNative, 1=Snow, 2=Rain, 3=Storm(Rain+Lightning), 4=Fog, 5=Starfall/Embers
struct Particle {
    float x;
    float y;
    float z;      // depth 0.2 (far) .. 1.0 (near)
    float vx;
    float vy;
    float size;
    float phase;
};

struct FireworkRocket {
    float x = 0.0f;
    float y = 0.0f;
    float vx = 0.0f;
    float vy = 0.0f;
    float targetY = 0.3f;
    float r = 1.0f;
    float g = 0.8f;
    float b = 0.3f;
    int style = 0;
    float trailAccum = 0.0f;
    bool active = false;
};

struct FireworkSpark {
    float x = 0.0f;
    float y = 0.0f;
    float vx = 0.0f;
    float vy = 0.0f;
    float r = 1.0f;
    float g = 0.8f;
    float b = 0.3f;
    float life = 0.0f;
    float maxLife = 1.0f;
    float size = 0.02f;
    float drag = 0.96f;
    float gravity = 0.35f;
    float softness = 0.0f; // >0 = large soft sky/flash halo, 0 = crisp spark/streak
    bool twinkle = false;
    bool active = false;
};

struct SceneProgram {
    GLuint program = 0;
    GLint uResolution = -1;
    GLint uTime = -1;
    GLint uBass = -1;
    GLint uMid = -1;
    GLint uHigh = -1;
    GLint uSpecA = -1;
    GLint uSpecB = -1;
    GLint uBeat = -1;
    GLint uLightning = -1;
    GLint uCrackle = -1;
    GLint uNoiseTex = -1;
};

struct Framebuffer {
    GLuint fbo = 0;
    GLuint tex = 0;
    int width = 0;
    int height = 0;
};

class AmbientGlEngine {
public:
    AmbientGlEngine();
    ~AmbientGlEngine() = default;

    AmbientGlEngine(const AmbientGlEngine&) = delete;
    AmbientGlEngine& operator=(const AmbientGlEngine&) = delete;
    AmbientGlEngine(AmbientGlEngine&&) = delete;
    AmbientGlEngine& operator=(AmbientGlEngine&&) = delete;

    void onSurfaceCreated();
    void onSurfaceChanged(int width, int height);
    void onDrawFrame();
    void release();

    void setScene(int sceneId);
    void setWeatherFx(int weatherFxId);
    void setDeckBlurTarget(float targetBlur); // 0.0 = Cinema/Screensaver, 1.0 = Holographic Deck Glass Blur
    void setAudioSpectrum(float bass, float mid, float high,
                          float b0, float b1, float b2, float b3,
                          float b4, float b5, float b6, float b7);

private:
    static GLuint compileShader(GLenum type, const char* source);
    static GLuint linkProgram(GLuint vertShader, const char* fragSource);
    void ensureSceneCompiled(int sceneId);
    void recreateFramebuffers();
    void updateDynamicResolution(float rawDtMs);
    bool createFramebuffer(Framebuffer& fb, int width, int height, bool tryHalfFloat);
    static void destroyFramebuffer(Framebuffer& fb);
    void setupGeometry();
    void createNoiseTexture();
    void initParticles();
    void initFireworks();
    void launchFireworkRocket();
    void explodeFirework(const FireworkRocket& rocket);
    void spawnFireworkSpark(float x, float y, float vx, float vy,
                            float r, float g, float b, float maxLife,
                            float size, float drag, float gravity,
                            float softness, bool twinkle);
    void updateAndRenderFireworks(float dt, float timeSec);
    int computeActiveParticleCount(int activeWeather, int sceneId) const;
    void updateParticles(float dt, int activeWeather, int sceneId, int activeCount);
    void renderSceneToFbo(int sceneId, const Framebuffer& target, float timeSec, float lightning, float crackle);
    void renderParticles(int activeWeather, int sceneId, float timeSec, float lightning, int activeCount);
    void runKawaseBlur(const Framebuffer& src, const Framebuffer& dst, float offset) const;

    int width_ = 1920;
    int height_ = 1080;
    bool initialized_ = false;
    bool supportsHalfFloat_ = false;
    bool isLowEndGpu_ = false;
    bool useHalfFloat_ = false;

    // Dynamic Resolution Scaler (Frame-Time Governor for smooth FPS on TV Mali GPUs)
    float renderScale_ = 0.75f;
    float minRenderScale_ = 0.25f;
    float maxRenderScale_ = 1.0f;
    float emaFrameMs_ = 16.6f;
    float lastSleepMs_ = 0.0f;
    int scaleCooldownFrames_ = 0;
    int fpsFrameCount_ = 0;
    int64_t fpsLogLastNanos_ = 0;
    bool hasValidPrevFrame_ = false;

    // Shared atomic control state from UI thread
    std::atomic<int> requestedScene_{0};
    std::atomic<int> requestedWeather_{0};
    std::atomic<float> requestedDeckBlur_{0.0f};
    std::atomic<float> targetBass_{0.0f};
    std::atomic<float> targetMid_{0.0f};
    std::atomic<float> targetHigh_{0.0f};
    std::array<std::atomic<float>, 8> targetBands_{};

    // Render-thread smooth animation state
    int currentScene_ = 0;
    int prevScene_ = 0;
    float crossfade_ = 1.0f;
    float smoothDeckBlur_ = 0.0f;
    float smoothBass_ = 0.0f;
    float smoothMid_ = 0.0f;
    float smoothHigh_ = 0.0f;
    std::array<float, 8> smoothBands_{};
    float slowBassAvg_ = 0.0f;
    float beatPulse_ = 0.0f;
    float fwBeatCooldown_ = 0.0f;
    float musicPhase_ = 0.0f;
    float stormFlash_ = 0.0f;
    float nextStormFlashTimer_ = 5.0f;
    int64_t startNanos_ = 0;
    int64_t lastFrameNanos_ = 0;
    uint32_t rng_ = 0x13579BDFu;

    // GL Resources
    GLuint fsVert_ = 0;
    GLuint quadVao_ = 0;
    GLuint quadVbo_ = 0;
    GLuint noiseTex_ = 0;
    GLuint particleVao_ = 0;
    GLuint particleQuadVbo_ = 0;
    GLuint particleInstanceVbo_ = 0;

    GLuint fireworkVao_ = 0;
    GLuint fireworkInstanceVbo_ = 0;
    GLuint fireworkProgram_ = 0;
    GLint fwUResolution_ = -1;

    std::array<SceneProgram, kSceneCount> scenePrograms_{};

    GLuint particleProgram_ = 0;
    GLint pUResolution_ = -1;
    GLint pUWeather_ = -1;
    GLint pUScene_ = -1;
    GLint pUTime_ = -1;
    GLint pULightning_ = -1;
    GLint pUBass_ = -1;
    GLint pUMid_ = -1;
    GLint pUHigh_ = -1;
    GLint pUBeat_ = -1;

    GLuint kawaseProgram_ = 0;
    GLint kUTex_ = -1;
    GLint kUTexelSize_ = -1;
    GLint kUOffset_ = -1;

    GLuint compositeProgram_ = 0;
    GLint cUSceneCurr_ = -1;
    GLint cUScenePrev_ = -1;
    GLint cUBlurTex_ = -1;
    GLint cUCrossfade_ = -1;
    GLint cUDeckBlur_ = -1;
    GLint cUFogAmount_ = -1;
    GLint cULightning_ = -1;
    GLint cUTime_ = -1;

    Framebuffer fboCurr_{};
    Framebuffer fboPrev_{};
    Framebuffer fboBlurA_{};
    Framebuffer fboBlurB_{};

    std::array<Particle, kMaxParticles> particles_{};
    // Per-instance upload buffer: x, y, z, size, phase (5 floats * kMaxParticles)
    std::array<float, kMaxParticles * 5> instanceData_{};

    std::array<FireworkRocket, kMaxFireworkRockets> fwRockets_{};
    std::array<FireworkSpark, kMaxFireworkSparks> fwSparks_{};
    // Per-instance firework buffer: x, y, size, softness, r, g, b, alpha, vx, vy (10 floats)
    std::array<float, kMaxFireworkInstances * 10> fwInstanceData_{};
    float nextFwLaunchTimer_ = 0.25f;
    int fwSparkCursor_ = 0;

    inline float nextRand01() noexcept {
        rng_ ^= rng_ << 13;
        rng_ ^= rng_ >> 17;
        rng_ ^= rng_ << 5;
        return static_cast<float>(rng_ & 0x00FFFFFFu) * (1.0f / 16777216.0f);
    }
};

AmbientGlEngine& globalGlEngine();

} // namespace deepnight::ambient
