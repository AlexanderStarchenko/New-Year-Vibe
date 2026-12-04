#include "snow_sim.hpp"

#include <algorithm>
#include <cmath>
#include <utility>

namespace nyv {

namespace {

constexpr float kPi = 3.14159265358979323846f;

template <typename T>
T clampVal(T v, T lo, T hi) {
    return std::max(lo, std::min(v, hi));
}

} // namespace

SnowSim::SnowSim()
    : rng_(0x20261204u) {
    init(1920, 1080, 1040);
}

float SnowSim::randRange(float lo, float hi) {
    std::uniform_real_distribution<float> dist(lo, hi);
    return dist(rng_);
}

void SnowSim::init(int screenWidth, int screenHeight, int floorY) {
    screenWidth_ = std::max(64, screenWidth);
    screenHeight_ = std::max(64, screenHeight);
    floorY_ = (floorY > 10 && floorY <= screenHeight_) ? floorY : screenHeight_;
    binWidth_ = 4;

    int numBins = std::max(1, (screenWidth_ + binWidth_ - 1) / binWidth_);
    bottomPile_.assign(numBins, 0.0f);
    windowSnowMap_.clear();
    activeSegments_.clear();
    windowSnowViews_.clear();
    tracker_.reset();

    resetSnow(true);
}

void SnowSim::resize(int screenWidth, int screenHeight, int floorY) {
    int newW = std::max(64, screenWidth);
    int newH = std::max(64, screenHeight);
    int newFloor = (floorY > 10 && floorY <= newH) ? floorY : newH;

    int newBins = std::max(1, (newW + binWidth_ - 1) / binWidth_);
    if (newBins != static_cast<int>(bottomPile_.size())) {
        std::vector<float> resampled(newBins, 0.0f);
        if (!bottomPile_.empty()) {
            float scale = static_cast<float>(bottomPile_.size()) / static_cast<float>(newBins);
            for (int i = 0; i < newBins; ++i) {
                int srcIdx = clampVal(static_cast<int>(i * scale), 0, static_cast<int>(bottomPile_.size()) - 1);
                resampled[i] = bottomPile_[srcIdx];
            }
        }
        bottomPile_ = std::move(resampled);
    }

    screenWidth_ = newW;
    screenHeight_ = newH;
    floorY_ = newFloor;

    float cap = std::min(lastMaxBottomCap_, static_cast<float>(std::max(1, static_cast<int>(screenHeight_ * 0.20f))));
    for (float& h : bottomPile_) {
        h = clampVal(h, 0.0f, cap);
    }
}

Snowflake SnowSim::makeFlake(bool atTop, const Config* cfg) {
    (void)cfg;
    Snowflake f;
    float r = randRange(0.0f, 1.0f);
    if (r < 0.35f) {
        f.layer = 0;
        f.radius = randRange(1.2f, 2.0f);
        f.vy = randRange(38.0f, 60.0f);
        f.alpha = randRange(0.42f, 0.65f);
        f.swayAmp = randRange(8.0f, 16.0f);
        f.isCrystal = false;
    } else if (r < 0.78f) {
        f.layer = 1;
        f.radius = randRange(2.0f, 3.2f);
        f.vy = randRange(58.0f, 90.0f);
        f.alpha = randRange(0.65f, 0.85f);
        f.swayAmp = randRange(12.0f, 24.0f);
        f.isCrystal = (randRange(0.0f, 1.0f) < 0.20f);
    } else {
        f.layer = 2;
        f.radius = randRange(3.2f, 4.8f);
        f.vy = randRange(82.0f, 125.0f);
        f.alpha = randRange(0.80f, 0.96f);
        f.swayAmp = randRange(16.0f, 30.0f);
        f.isCrystal = (randRange(0.0f, 1.0f) < 0.35f);
    }

    f.x = randRange(0.0f, static_cast<float>(screenWidth_));
    f.y = atTop ? randRange(-24.0f, -2.0f) : randRange(0.0f, static_cast<float>(floorY_) * 0.85f);
    f.vx = 0.0f;
    f.phase = randRange(0.0f, 2.0f * kPi);
    f.swayFreq = randRange(0.9f, 2.2f);
    f.sparkle = randRange(0.0f, 1.0f);
    f.fromShake = false;
    f.ignoreWindowId = 0;
    return f;
}

void SnowSim::spawnShakeFlakes(float x, float y, float amount, float baseVx, uint64_t sourceWindowId) {
    int count = clampVal(static_cast<int>(std::ceil(amount * 0.45f)), 1, 4);
    for (int i = 0; i < count; ++i) {
        if (flakes_.size() >= 1400) {
            break;
        }
        Snowflake f;
        f.x = x + randRange(-3.0f, 3.0f);
        f.y = y + randRange(3.0f, 8.0f);
        f.vx = baseVx * 0.35f + randRange(-35.0f, 35.0f);
        f.vy = randRange(110.0f, 210.0f);
        f.radius = randRange(2.2f, 4.2f);
        f.alpha = randRange(0.80f, 0.98f);
        f.phase = randRange(0.0f, 2.0f * kPi);
        f.swayAmp = randRange(6.0f, 14.0f);
        f.swayFreq = randRange(1.5f, 3.0f);
        f.sparkle = randRange(0.0f, 1.0f);
        f.layer = 2;
        f.isCrystal = false;
        f.fromShake = true;
        f.ignoreWindowId = sourceWindowId;
        flakes_.push_back(f);
    }
}

void SnowSim::spawnPuffFlakes(float cx, float cy, int count, float vxHint) {
    for (int i = 0; i < count; ++i) {
        if (flakes_.size() >= 1400) {
            break;
        }
        Snowflake f;
        f.x = cx + randRange(-14.0f, 14.0f);
        f.y = cy + randRange(-10.0f, 4.0f);
        f.vx = vxHint * 0.3f + randRange(-75.0f, 75.0f);
        f.vy = randRange(-120.0f, -35.0f);
        f.radius = randRange(1.8f, 3.4f);
        f.alpha = randRange(0.70f, 0.95f);
        f.phase = randRange(0.0f, 2.0f * kPi);
        f.swayAmp = randRange(10.0f, 20.0f);
        f.swayFreq = randRange(1.2f, 2.6f);
        f.sparkle = randRange(0.0f, 1.0f);
        f.layer = 2;
        f.isCrystal = false;
        f.fromShake = true;
        f.ignoreWindowId = 0;
        flakes_.push_back(f);
    }
}

void SnowSim::relaxPile(std::vector<float>& pile, float maxDiff, float maxCap, int passes) {
    const int n = static_cast<int>(pile.size());
    if (n <= 1) {
        if (n == 1) {
            pile[0] = clampVal(pile[0], 0.0f, maxCap);
        }
        return;
    }

    for (int p = 0; p < passes; ++p) {
        for (int i = 0; i < n - 1; ++i) {
            float diff = pile[i] - pile[i + 1];
            if (diff > maxDiff) {
                float transfer = (diff - maxDiff) * 0.35f;
                pile[i] -= transfer;
                pile[i + 1] += transfer;
            } else if (-diff > maxDiff) {
                float transfer = (-diff - maxDiff) * 0.35f;
                pile[i + 1] -= transfer;
                pile[i] += transfer;
            }
        }
        for (int i = n - 2; i >= 0; --i) {
            float diff = pile[i] - pile[i + 1];
            if (diff > maxDiff) {
                float transfer = (diff - maxDiff) * 0.35f;
                pile[i] -= transfer;
                pile[i + 1] += transfer;
            } else if (-diff > maxDiff) {
                float transfer = (-diff - maxDiff) * 0.35f;
                pile[i + 1] -= transfer;
                pile[i] += transfer;
            }
        }
    }

    for (int i = 0; i < n; ++i) {
        pile[i] = clampVal(pile[i], 0.0f, maxCap);
    }
}

void SnowSim::syncSegmentToWindowMap(const SegmentSnow& seg) {
    auto it = windowSnowMap_.find(seg.windowId);
    if (it == windowSnowMap_.end()) {
        return;
    }
    WindowSnowData& wdata = it->second;
    int offsetBins = (seg.left - wdata.left) / binWidth_;
    for (size_t k = 0; k < seg.heights.size(); ++k) {
        int dstIdx = offsetBins + static_cast<int>(k);
        if (dstIdx >= 0 && dstIdx < static_cast<int>(wdata.heights.size())) {
            wdata.heights[dstIdx] = seg.heights[k];
        }
    }
}

void SnowSim::resetSnow(bool spawnBurst, const Config* cfg) {
    std::fill(bottomPile_.begin(), bottomPile_.end(), 0.0f);
    windowSnowMap_.clear();
    activeSegments_.clear();
    windowSnowViews_.clear();
    flakes_.clear();

    idleThrottled_ = false;
    currentWind_ = 0.0f;
    santa_.active = false;
    santaTimer_ = 0.0f;

    if (spawnBurst) {
        int burstCount = 50;
        flakes_.reserve(burstCount);
        for (int i = 0; i < burstCount; ++i) {
            Snowflake f = makeFlake(false, cfg);
            f.y = randRange(0.0f, static_cast<float>(screenHeight_) * 0.28f);
            flakes_.push_back(f);
        }
    }
}

void SnowSim::clearBottomArea(float cx, float radius) {
    if (radius <= 0.0f || bottomPile_.empty()) {
        return;
    }
    int minBin = clampVal(static_cast<int>((cx - radius) / binWidth_), 0, static_cast<int>(bottomPile_.size()) - 1);
    int maxBin = clampVal(static_cast<int>((cx + radius) / binWidth_), 0, static_cast<int>(bottomPile_.size()) - 1);
    for (int i = minBin; i <= maxBin; ++i) {
        float bx = (i + 0.5f) * binWidth_;
        float dist = std::abs(bx - cx);
        if (dist <= radius) {
            float t = dist / radius;
            // Completely zero inside 75% radius, smooth taper near edge
            if (t < 0.75f) {
                bottomPile_[i] = 0.0f;
            } else {
                float keep = (t - 0.75f) / 0.25f;
                bottomPile_[i] *= keep;
            }
        }
    }
}

void SnowSim::applyBrushToPile(std::vector<float>& pile, int pileLeftPx, float cx, float vx,
                               float radius, BrushToolMode mode, float strength, float maxCap) {
    const int n = static_cast<int>(pile.size());
    if (n == 0 || radius <= 1.0f) {
        return;
    }

    float effRadius = std::max(8.0f, radius);
    int minBin = clampVal(static_cast<int>((cx - effRadius * 1.4f - pileLeftPx) / binWidth_), 0, n - 1);
    int maxBin = clampVal(static_cast<int>((cx + effRadius * 1.4f - pileLeftPx) / binWidth_), 0, n - 1);

    if (mode == BrushToolMode::ClearSnow) {
        for (int i = minBin; i <= maxBin; ++i) {
            float bx = pileLeftPx + (i + 0.5f) * binWidth_;
            float dist = std::abs(bx - cx);
            if (dist < effRadius) {
                float factor = (1.0f - dist / effRadius) * clampVal(strength * 0.55f, 0.1f, 1.0f);
                float removed = pile[i] * factor;
                pile[i] = std::max(0.0f, pile[i] - removed);
            }
        }
    } else if (mode == BrushToolMode::SweepAndPile) {
        float dirBias = 0.0f;
        if (std::abs(vx) > 25.0f) {
            dirBias = (vx > 0.0f) ? 1.0f : -1.0f;
        }
        float displacedLeft = 0.0f;
        float displacedRight = 0.0f;

        for (int i = minBin; i <= maxBin; ++i) {
            float bx = pileLeftPx + (i + 0.5f) * binWidth_;
            float dx = bx - cx;
            float dist = std::abs(dx);
            if (dist < effRadius * 0.85f && pile[i] > 0.01f) {
                float factor = (1.0f - dist / (effRadius * 0.85f)) * clampVal(strength * 0.48f, 0.08f, 0.85f);
                float taken = pile[i] * factor;
                pile[i] -= taken;

                if (dirBias > 0.0f) {
                    displacedRight += taken * 0.85f;
                    displacedLeft += taken * 0.15f;
                } else if (dirBias < 0.0f) {
                    displacedLeft += taken * 0.85f;
                    displacedRight += taken * 0.15f;
                } else {
                    if (dx >= 0.0f) displacedRight += taken;
                    else displacedLeft += taken;
                }
            }
        }

        // Deposit displaced snow into outer mound rings
        int leftCenter = clampVal(static_cast<int>((cx - effRadius * 1.05f - pileLeftPx) / binWidth_), 0, n - 1);
        int rightCenter = clampVal(static_cast<int>((cx + effRadius * 1.05f - pileLeftPx) / binWidth_), 0, n - 1);

        auto depositMound = [&](int centerBin, float totalAmount) {
            if (totalAmount <= 0.001f) return;
            const int spread = 3;
            float weights[7] = {0.06f, 0.12f, 0.19f, 0.26f, 0.19f, 0.12f, 0.06f};
            for (int k = -spread; k <= spread; ++k) {
                int idx = clampVal(centerBin + k, 0, n - 1);
                pile[idx] = std::min(maxCap, pile[idx] + totalAmount * weights[k + spread]);
            }
        };

        depositMound(leftCenter, displacedLeft);
        depositMound(rightCenter, displacedRight);
    } else if (mode == BrushToolMode::PileUp) {
        float gathered = 0.0f;
        for (int i = minBin; i <= maxBin; ++i) {
            float bx = pileLeftPx + (i + 0.5f) * binWidth_;
            float dist = std::abs(bx - cx);
            if (dist >= effRadius * 0.35f && dist <= effRadius * 1.35f && pile[i] > 0.01f) {
                float taken = pile[i] * clampVal(strength * 0.32f, 0.05f, 0.65f);
                pile[i] -= taken;
                gathered += taken;
            }
        }
        if (gathered > 0.001f) {
            int centerBin = clampVal(static_cast<int>((cx - pileLeftPx) / binWidth_), 0, n - 1);
            const int spread = 3;
            float weights[7] = {0.06f, 0.12f, 0.19f, 0.26f, 0.19f, 0.12f, 0.06f};
            for (int k = -spread; k <= spread; ++k) {
                int idx = clampVal(centerBin + k, 0, n - 1);
                pile[idx] = std::min(maxCap, pile[idx] + gathered * weights[k + spread]);
            }
        }
    }
}

void SnowSim::interactAt(float cx, float cy, float vx, float vy, float radius,
                         BrushToolMode mode, float strength) {
    (void)vy;
    float maxBottomCap = std::min(lastMaxBottomCap_, static_cast<float>(std::max(1, static_cast<int>(screenHeight_ * 0.20f))));

    // Affect bottom snow pile if cursor is near floor
    if (cy >= static_cast<float>(floorY_) - maxBottomCap - radius &&
        cy <= static_cast<float>(floorY_) + radius) {
        applyBrushToPile(bottomPile_, 0, cx, vx, radius, mode, strength, maxBottomCap);
        if (mode == BrushToolMode::ClearSnow || mode == BrushToolMode::SweepAndPile) {
            if (randRange(0.0f, 1.0f) < 0.45f) {
                spawnPuffFlakes(cx, static_cast<float>(floorY_) - 8.0f, 2, vx);
            }
        }
    }

    // Affect any visible window ledges near cursor
    for (auto& seg : activeSegments_) {
        if (std::abs(cy - static_cast<float>(seg.y)) <= radius + lastMaxWindowCap_ &&
            cx >= static_cast<float>(seg.left) - radius &&
            cx <= static_cast<float>(seg.right) + radius) {
            applyBrushToPile(seg.heights, seg.left, cx, vx, radius, mode, strength, lastMaxWindowCap_);
            syncSegmentToWindowMap(seg);
            if (mode == BrushToolMode::ClearSnow || mode == BrushToolMode::SweepAndPile) {
                if (randRange(0.0f, 1.0f) < 0.35f) {
                    spawnPuffFlakes(cx, static_cast<float>(seg.y) - 4.0f, 1, vx);
                }
            }
        }
    }
}

void SnowSim::step(float dt, const Config& cfg, const std::vector<WindowRect>& windows,
                   const CursorInput& cursor, float idleSeconds) {
    dt = clampVal(dt, 0.0f, 0.1f);
    if (cfg.paused || dt <= 0.0f) {
        return;
    }

    time_ += dt;
    lastMaxBottomCap_ = static_cast<float>(std::max(1, cfg.maxBottomPilePx));
    lastMaxWindowCap_ = static_cast<float>(std::max(1, cfg.maxWindowSnowPx));

    const float hardBottomCap = std::min(lastMaxBottomCap_, static_cast<float>(std::max(1, static_cast<int>(screenHeight_ * 0.20f))));

    // 1. Update window tracker and shake off snow from moved/closed windows
    auto deltas = tracker_.update(windows, screenWidth_, screenHeight_);
    for (const auto& d : deltas) {
        auto it = windowSnowMap_.find(d.id);
        if (it == windowSnowMap_.end()) {
            continue;
        }
        WindowSnowData& wdata = it->second;
        if (d.disappeared) {
            for (size_t i = 0; i < wdata.heights.size(); ++i) {
                if (wdata.heights[i] > 0.3f) {
                    float fx = static_cast<float>(wdata.left) + (static_cast<float>(i) + 0.5f) * binWidth_;
                    spawnShakeFlakes(fx, static_cast<float>(d.oldTop), wdata.heights[i], 0.0f, 0);
                }
            }
            windowSnowMap_.erase(it);
        } else if (d.movedSignificantly) {
            float moveDist = std::hypot(static_cast<float>(d.dx), static_cast<float>(d.dy));
            float shakeFrac = clampVal(0.45f + moveDist * 0.025f, 0.45f, 0.95f);
            for (size_t i = 0; i < wdata.heights.size(); ++i) {
                if (wdata.heights[i] > 0.3f) {
                    float dropAmt = wdata.heights[i] * shakeFrac;
                    wdata.heights[i] -= dropAmt;
                    if (dropAmt > 0.25f) {
                        float fx = static_cast<float>(d.oldLeft) + (static_cast<float>(i) + 0.5f) * binWidth_;
                        spawnShakeFlakes(fx, static_cast<float>(d.oldTop), dropAmt, static_cast<float>(d.dx) * 8.0f, d.id);
                    }
                }
            }
        }
    }

    // Sync windowSnowMap_ with current window rectangles
    for (const auto& w : windows) {
        if ((w.right - w.left) < 80 || (w.bottom - w.top) < 30) {
            continue;
        }
        int bins = std::max(1, (w.right - w.left + binWidth_ - 1) / binWidth_);
        auto it = windowSnowMap_.find(w.id);
        if (it == windowSnowMap_.end()) {
            WindowSnowData wdata;
            wdata.windowId = w.id;
            wdata.left = w.left;
            wdata.right = w.right;
            wdata.y = w.top;
            wdata.isForeground = w.isForeground;
            wdata.heights.assign(bins, 0.0f);
            windowSnowMap_.emplace(w.id, std::move(wdata));
        } else {
            WindowSnowData& wdata = it->second;
            if (bins < static_cast<int>(wdata.heights.size())) {
                for (int i = bins; i < static_cast<int>(wdata.heights.size()); ++i) {
                    if (wdata.heights[i] > 0.3f) {
                        float fx = static_cast<float>(wdata.left) + (static_cast<float>(i) + 0.5f) * binWidth_;
                        spawnShakeFlakes(fx, static_cast<float>(wdata.y), wdata.heights[i], 0.0f, w.id);
                    }
                }
            }
            if (static_cast<int>(wdata.heights.size()) != bins) {
                wdata.heights.resize(bins, 0.0f);
            }
            wdata.left = w.left;
            wdata.right = w.right;
            wdata.y = w.top;
            wdata.isForeground = w.isForeground;
        }
    }

    // Compute Z-order occluded visible ledges
    auto visibleLedges = tracker_.computeVisibleLedges(windows, screenWidth_, screenHeight_);
    activeSegments_.clear();
    activeSegments_.reserve(visibleLedges.size());
    for (const auto& ledge : visibleLedges) {
        auto it = windowSnowMap_.find(ledge.windowId);
        if (it == windowSnowMap_.end()) {
            continue;
        }
        const WindowSnowData& wdata = it->second;
        SegmentSnow seg;
        seg.windowId = ledge.windowId;
        seg.left = ledge.left;
        seg.right = ledge.right;
        seg.y = ledge.y;
        seg.isForeground = ledge.isForeground;
        int segBins = std::max(1, (ledge.right - ledge.left + binWidth_ - 1) / binWidth_);
        seg.heights.assign(segBins, 0.0f);
        int offsetBins = (ledge.left - wdata.left) / binWidth_;
        for (int k = 0; k < segBins; ++k) {
            int srcIdx = offsetBins + k;
            if (srcIdx >= 0 && srcIdx < static_cast<int>(wdata.heights.size())) {
                seg.heights[k] = clampVal(wdata.heights[srcIdx], 0.0f, lastMaxWindowCap_);
            }
        }
        activeSegments_.push_back(std::move(seg));
    }

    // 2. Idle protection check
    idleThrottled_ = cfg.idleProtection && (idleSeconds >= static_cast<float>(cfg.idleTimeoutSec));
    float accumScale = idleThrottled_ ? cfg.idleAccumScale : 1.0f;

    // 3. Wind calculation
    float baseWind = cfg.windStrength * 95.0f;
    float gust = 0.0f;
    if (cfg.enableWindGusts) {
        float gustAmp = 24.0f + std::abs(cfg.windStrength) * 45.0f;
        gust = (std::sin(time_ * 0.41f) * 0.65f + std::sin(time_ * 1.13f) * 0.35f) * gustAmp;
    }
    currentWind_ = baseWind + gust;

    // 4. Maintain target snowflake count
    int targetFlakes = clampVal(
        static_cast<int>(35.0f + cfg.intensity * 300.0f * (static_cast<float>(screenWidth_) / 1920.0f)),
        25, 650);
    int normalCount = 0;
    for (const auto& f : flakes_) {
        if (!f.fromShake) ++normalCount;
    }
    int toSpawn = std::min(12, std::max(0, targetFlakes - normalCount));
    for (int i = 0; i < toSpawn; ++i) {
        flakes_.push_back(makeFlake(true, &cfg));
    }

    // 5. Cursor interaction (swirl + pile manipulation)
    float cursorSpeed = cursor.valid ? std::hypot(cursor.vx, cursor.vy) : 0.0f;
    if (cursor.valid && cfg.cursorInteraction) {
        if (cursor.rightDown) {
            interactAt(cursor.x, cursor.y, cursor.vx, cursor.vy,
                       static_cast<float>(cfg.brushRadiusPx), BrushToolMode::ClearSnow, cfg.brushForce * 1.4f);
        } else if (cursor.leftDown || cursorSpeed > 40.0f) {
            float strength = cfg.brushForce * (cursor.leftDown ? 1.35f : 0.70f);
            interactAt(cursor.x, cursor.y, cursor.vx, cursor.vy,
                       static_cast<float>(cfg.brushRadiusPx), cfg.brushMode, strength);
        }
    }

    // 6. Update snowflakes & handle landing
    const float swirlRadius = static_cast<float>(cfg.brushRadiusPx) * 1.6f;
    std::vector<Snowflake> nextFlakes;
    nextFlakes.reserve(flakes_.size());
    int remainingNormal = normalCount + toSpawn;

    for (auto& f : flakes_) {
        float prevY = f.y;

        // Swirl near cursor
        if (cursor.valid && cfg.cursorInteraction && (cursorSpeed > 40.0f || cursor.leftDown || cursor.rightDown)) {
            float dx = f.x - cursor.x;
            float dy = f.y - cursor.y;
            float distSq = dx * dx + dy * dy;
            if (distSq < swirlRadius * swirlRadius && distSq > 1.0f) {
                float dist = std::sqrt(distSq);
                float falloff = 1.0f - dist / swirlRadius;
                f.vx += (cursor.vx * 0.45f + (dx / dist) * 65.0f) * falloff * dt * 3.5f;
                f.vy += (cursor.vy * 0.25f - 30.0f) * falloff * dt * 2.5f;
            }
        }

        if (f.fromShake) {
            f.vy += 260.0f * dt; // gravity for shaken clumps/puffs
            f.vx *= std::max(0.0f, 1.0f - 1.5f * dt);
            f.x += (f.vx + currentWind_ * 0.35f) * dt;
            f.y += f.vy * dt;
        } else {
            float layerWindScale = 0.55f + 0.25f * static_cast<float>(f.layer);
            float sway = std::sin(f.phase + time_ * f.swayFreq) * f.swayAmp;
            f.vx *= std::max(0.0f, 1.0f - 2.5f * dt);
            f.x += (currentWind_ * layerWindScale + sway + f.vx) * dt;
            f.y += f.vy * dt;
        }

        // Horizontal wrap
        if (f.x < -12.0f) f.x += static_cast<float>(screenWidth_) + 24.0f;
        else if (f.x > static_cast<float>(screenWidth_) + 12.0f) f.x -= static_cast<float>(screenWidth_) + 24.0f;

        bool landed = false;

        // Check window ledge landing (only when moving downward)
        if (f.vy > 0.0f && f.x >= 0.0f && f.x < static_cast<float>(screenWidth_)) {
            for (auto& seg : activeSegments_) {
                if (f.ignoreWindowId != 0 && seg.windowId == f.ignoreWindowId) {
                    continue;
                }
                if (f.x >= static_cast<float>(seg.left) && f.x < static_cast<float>(seg.right)) {
                    float ledgeY = static_cast<float>(seg.y);
                    if (prevY <= ledgeY + 2.0f && f.y >= ledgeY) {
                        int bin = clampVal(static_cast<int>((f.x - seg.left) / binWidth_),
                                           0, static_cast<int>(seg.heights.size()) - 1);
                        if (seg.heights[bin] < lastMaxWindowCap_) {
                            float deposit = (f.fromShake ? 0.95f : 0.65f) * accumScale * cfg.accumulationRate;
                            if (deposit > 0.0f) {
                                seg.heights[bin] = std::min(lastMaxWindowCap_, seg.heights[bin] + deposit);
                                if (bin > 0) {
                                    seg.heights[bin - 1] = std::min(lastMaxWindowCap_, seg.heights[bin - 1] + deposit * 0.35f);
                                }
                                if (bin + 1 < static_cast<int>(seg.heights.size())) {
                                    seg.heights[bin + 1] = std::min(lastMaxWindowCap_, seg.heights[bin + 1] + deposit * 0.35f);
                                }
                            }
                            landed = true;
                            break;
                        }
                    }
                }
            }
        }

        // Check bottom floor landing
        if (!landed && !bottomPile_.empty()) {
            int bin = clampVal(static_cast<int>(f.x / binWidth_), 0, static_cast<int>(bottomPile_.size()) - 1);
            float surfaceY = static_cast<float>(floorY_) - bottomPile_[bin];
            if (f.y >= surfaceY) {
                float deposit = (f.fromShake ? 1.15f : 0.72f) * accumScale * cfg.accumulationRate;
                if (deposit > 0.0f) {
                    bottomPile_[bin] = std::min(hardBottomCap, bottomPile_[bin] + deposit);
                    if (bin > 0) {
                        bottomPile_[bin - 1] = std::min(hardBottomCap, bottomPile_[bin - 1] + deposit * 0.4f);
                    }
                    if (bin + 1 < static_cast<int>(bottomPile_.size())) {
                        bottomPile_[bin + 1] = std::min(hardBottomCap, bottomPile_[bin + 1] + deposit * 0.4f);
                    }
                }
                landed = true;
            }
        }

        if (!landed && f.y <= static_cast<float>(screenHeight_) + 20.0f) {
            nextFlakes.push_back(f);
        } else if (landed && !f.fromShake && remainingNormal <= targetFlakes) {
            // Recycle normal flake at top
            nextFlakes.push_back(makeFlake(true, &cfg));
        } else if (!f.fromShake) {
            --remainingNormal;
        }
    }

    flakes_ = std::move(nextFlakes);

    // 7. Idle subtle sublimation
    if (idleThrottled_ && cfg.subtleSublimationWhenIdle) {
        float sublimate = 0.12f * dt;
        for (float& h : bottomPile_) {
            if (h > hardBottomCap * 0.35f) {
                h = std::max(0.0f, h - sublimate);
            }
        }
    }

    // 8. Smooth angle-of-repose relaxation
    relaxPile(bottomPile_, 2.2f, hardBottomCap, 2);

    windowSnowViews_.clear();
    windowSnowViews_.reserve(activeSegments_.size());
    for (auto& seg : activeSegments_) {
        relaxPile(seg.heights, 1.5f, lastMaxWindowCap_, 1);
        syncSegmentToWindowMap(seg);

        WindowSnowView view;
        view.windowId = seg.windowId;
        view.left = seg.left;
        view.y = seg.y;
        view.isForeground = seg.isForeground;
        view.heights = &seg.heights;
        view.binWidth = binWidth_;
        windowSnowViews_.push_back(view);
    }

    // 9. Santa sleigh easter egg
    if (cfg.enableSantaSleigh) {
        if (!santa_.active) {
            santaTimer_ += dt;
            if (santaTimer_ >= nextSantaTime_) {
                santaTimer_ = 0.0f;
                nextSantaTime_ = randRange(45.0f, 75.0f);
                santa_.active = true;
                santa_.movingRight = (randRange(0.0f, 1.0f) < 0.5f);
                santa_.x = santa_.movingRight ? -180.0f : static_cast<float>(screenWidth_) + 180.0f;
                santa_.y = static_cast<float>(screenHeight_) * randRange(0.10f, 0.24f);
                santa_.speed = randRange(155.0f, 215.0f);
            }
        } else {
            float dir = santa_.movingRight ? 1.0f : -1.0f;
            santa_.x += dir * santa_.speed * dt;
            santa_.y += std::sin(time_ * 2.4f) * 10.0f * dt;
            if ((santa_.movingRight && santa_.x > static_cast<float>(screenWidth_) + 220.0f) ||
                (!santa_.movingRight && santa_.x < -220.0f)) {
                santa_.active = false;
            }
        }
    } else {
        santa_.active = false;
    }
}

float SnowSim::totalSnowVolume() const {
    float vol = 0.0f;
    for (float h : bottomPile_) {
        vol += h;
    }
    for (const auto& seg : activeSegments_) {
        for (float h : seg.heights) {
            vol += h;
        }
    }
    return vol;
}

} // namespace nyv
