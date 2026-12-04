#pragma once

#include "config.hpp"
#include "window_tracker.hpp"

#include <cstdint>
#include <random>
#include <unordered_map>
#include <vector>

namespace nyv {

struct Snowflake {
    float x = 0.0f;
    float y = 0.0f;
    float vx = 0.0f;
    float vy = 0.0f;
    float radius = 2.0f;
    float alpha = 0.85f;
    float phase = 0.0f;
    float swayAmp = 14.0f;
    float swayFreq = 1.4f;
    float sparkle = 0.0f;
    int layer = 1;
    bool isCrystal = false;
    bool fromShake = false;
    uint64_t ignoreWindowId = 0;
};

struct WindowSnowView {
    uint64_t windowId = 0;
    int left = 0;
    int y = 0;
    bool isForeground = false;
    const std::vector<float>* heights = nullptr;
    int binWidth = 4;
};

struct SantaState {
    bool active = false;
    float x = 0.0f;
    float y = 0.0f;
    float speed = 0.0f;
    bool movingRight = true;
};

struct CursorInput {
    float x = 0.0f;
    float y = 0.0f;
    float vx = 0.0f;
    float vy = 0.0f;
    bool leftDown = false;
    bool rightDown = false;
    bool valid = false;
};

class SnowSim {
public:
    SnowSim();

    void init(int screenWidth, int screenHeight, int floorY);
    void resize(int screenWidth, int screenHeight, int floorY);
    void step(float dt, const Config& cfg, const std::vector<WindowRect>& windows,
              const CursorInput& cursor, float idleSeconds);

    void resetSnow(bool spawnBurst = true, const Config* cfg = nullptr);
    void clearBottomArea(float cx, float radius);
    void interactAt(float cx, float cy, float vx, float vy, float radius,
                    BrushToolMode mode, float strength);

    const std::vector<Snowflake>& flakes() const { return flakes_; }
    const std::vector<float>& bottomPile() const { return bottomPile_; }
    int binWidth() const { return binWidth_; }
    int floorY() const { return floorY_; }
    int screenWidth() const { return screenWidth_; }
    int screenHeight() const { return screenHeight_; }
    const std::vector<WindowSnowView>& windowSnowViews() const { return windowSnowViews_; }
    const SantaState& santa() const { return santa_; }
    float currentWind() const { return currentWind_; }
    float totalSnowVolume() const;
    bool isIdleThrottled() const { return idleThrottled_; }

private:
    struct WindowSnowData {
        uint64_t windowId = 0;
        int left = 0;
        int right = 0;
        int y = 0;
        bool isForeground = false;
        std::vector<float> heights;
    };

    struct SegmentSnow {
        uint64_t windowId = 0;
        int left = 0;
        int right = 0;
        int y = 0;
        bool isForeground = false;
        std::vector<float> heights;
    };

    float randRange(float lo, float hi);
    Snowflake makeFlake(bool atTop, const Config* cfg = nullptr);
    void spawnShakeFlakes(float x, float y, float amount, float baseVx, uint64_t sourceWindowId = 0);
    void spawnPuffFlakes(float cx, float cy, int count, float vxHint);
    void relaxPile(std::vector<float>& pile, float maxDiff, float maxCap, int passes);
    void syncSegmentToWindowMap(const SegmentSnow& seg);
    void applyBrushToPile(std::vector<float>& pile, int pileLeftPx, float cx, float vx,
                          float radius, BrushToolMode mode, float strength, float maxCap);

    int screenWidth_ = 1920;
    int screenHeight_ = 1080;
    int floorY_ = 1040;
    int binWidth_ = 4;

    float time_ = 0.0f;
    float currentWind_ = 0.0f;
    float santaTimer_ = 0.0f;
    float nextSantaTime_ = 20.0f;
    bool idleThrottled_ = false;
    float lastMaxBottomCap_ = 110.0f;
    float lastMaxWindowCap_ = 14.0f;

    std::vector<Snowflake> flakes_;
    std::vector<float> bottomPile_;

    WindowTracker tracker_;
    std::unordered_map<uint64_t, WindowSnowData> windowSnowMap_;
    std::vector<SegmentSnow> activeSegments_;
    std::vector<WindowSnowView> windowSnowViews_;

    SantaState santa_;
    std::mt19937 rng_;
};

} // namespace nyv
