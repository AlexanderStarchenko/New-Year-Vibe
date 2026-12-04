#include "config.hpp"
#include "snow_sim.hpp"
#include "updater_core.hpp"
#include "window_tracker.hpp"

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <numeric>
#include <sstream>
#include <string>
#include <vector>

namespace {

bool approxEqual(float a, float b, float eps = 1e-3f) {
    return std::fabs(a - b) <= eps;
}

void testConfigIniRoundTripAndPresets() {
    nyv::Config defaults;
    assert(defaults.theme == nyv::ThemePalette::ClassicWinter);
    assert(defaults.enableFrostCorners == true);
    assert(approxEqual(defaults.frostIntensity, 0.75f));
    assert(defaults.enableFireplaceSound == false);
    assert(defaults.enableSleighBells == false);
    assert(defaults.soundVolume == 35);

    nyv::Config cfg;
    cfg.intensity = 0.82f;
    cfg.windStrength = -0.35f;
    cfg.flakeSize = 1.45f;
    cfg.accumulationRate = 1.25f;
    cfg.maxBottomPilePx = 140;
    cfg.maxWindowSnowPx = 18;
    cfg.idleProtection = false;
    cfg.idleTimeoutSec = 120;
    cfg.idleAccumScale = 0.25f;
    cfg.subtleSublimationWhenIdle = false;
    cfg.cursorInteraction = false;
    cfg.brushRadiusPx = 64;
    cfg.brushForce = 1.75f;
    cfg.brushMode = nyv::BrushToolMode::ClearSnow;
    cfg.interactiveOverlayMode = true;
    cfg.enableGarlands = false;
    cfg.enableWindowGarlands = true;
    cfg.enableSantaSleigh = false;
    cfg.enableSparkles = false;
    cfg.enableWindGusts = false;
    cfg.theme = nyv::ThemePalette::NorthernLights;
    cfg.enableFrostCorners = false;
    cfg.frostIntensity = 0.85f;
    cfg.enableFireplaceSound = true;
    cfg.enableSleighBells = true;
    cfg.soundVolume = 72;
    cfg.deleteHotkey = nyv::DeleteHotkeyMode::AltDelete;
    cfg.paused = true;
    cfg.targetFps = 30;

    const std::string tmpPath = "build/test_config_roundtrip.ini";
    assert(nyv::saveConfigToIni(tmpPath, cfg));

    nyv::Config loaded;
    assert(nyv::loadConfigFromIni(tmpPath, loaded));
    assert(approxEqual(loaded.intensity, cfg.intensity));
    assert(approxEqual(loaded.windStrength, cfg.windStrength));
    assert(approxEqual(loaded.flakeSize, cfg.flakeSize));
    assert(approxEqual(loaded.accumulationRate, cfg.accumulationRate));
    assert(loaded.maxBottomPilePx == cfg.maxBottomPilePx);
    assert(loaded.maxWindowSnowPx == cfg.maxWindowSnowPx);
    assert(loaded.idleProtection == cfg.idleProtection);
    assert(loaded.idleTimeoutSec == cfg.idleTimeoutSec);
    assert(approxEqual(loaded.idleAccumScale, cfg.idleAccumScale));
    assert(loaded.subtleSublimationWhenIdle == cfg.subtleSublimationWhenIdle);
    assert(loaded.cursorInteraction == cfg.cursorInteraction);
    assert(loaded.brushRadiusPx == cfg.brushRadiusPx);
    assert(approxEqual(loaded.brushForce, cfg.brushForce));
    assert(loaded.brushMode == cfg.brushMode);
    assert(loaded.interactiveOverlayMode == cfg.interactiveOverlayMode);
    assert(loaded.enableGarlands == cfg.enableGarlands);
    assert(loaded.enableWindowGarlands == cfg.enableWindowGarlands);
    assert(loaded.enableSantaSleigh == cfg.enableSantaSleigh);
    assert(loaded.enableSparkles == cfg.enableSparkles);
    assert(loaded.enableWindGusts == cfg.enableWindGusts);
    assert(loaded.theme == cfg.theme);
    assert(loaded.enableFrostCorners == cfg.enableFrostCorners);
    assert(approxEqual(loaded.frostIntensity, cfg.frostIntensity));
    assert(loaded.enableFireplaceSound == cfg.enableFireplaceSound);
    assert(loaded.enableSleighBells == cfg.enableSleighBells);
    assert(loaded.soundVolume == cfg.soundVolume);
    assert(loaded.deleteHotkey == cfg.deleteHotkey);
    assert(loaded.paused == cfg.paused);
    assert(loaded.targetFps == cfg.targetFps);

    // Cyrillic UTF-8 path round-trip
    const std::string utf8Path = "build/\xD1\x82\xD0\xB5\xD1\x81\xD1\x82_\xD0\xBA\xD0\xBE\xD0\xBD\xD1\x84\xD0\xB8\xD0\xB3.ini";
    assert(nyv::saveConfigToIni(utf8Path, cfg));
    nyv::Config loadedUtf8;
    assert(nyv::loadConfigFromIni(utf8Path, loadedUtf8));
    assert(loadedUtf8.theme == cfg.theme);
    assert(loadedUtf8.soundVolume == cfg.soundVolume);
    std::remove(utf8Path.c_str());

    // Non-existent INI returns false
    nyv::Config missing;
    assert(!nyv::loadConfigFromIni("build/does_not_exist_12345.ini", missing));

    // Intensity presets 0..3 should monotonically increase intensity
    float prevIntensity = -1.0f;
    for (int preset = 0; preset <= 3; ++preset) {
        nyv::Config p;
        nyv::applyIntensityPreset(p, preset);
        assert(p.intensity > prevIntensity);
        prevIntensity = p.intensity;
    }

    std::remove(tmpPath.c_str());
}

void testWindowTrackerOcclusionAndDeltas() {
    nyv::WindowTracker tracker;
    const int W = 1280;
    const int H = 720;

    // Upper window (zOrder 0) covers [300, 700] x [150, 450]
    // Lower window (zOrder 1) spans [200, 800] x [250, 600] -> its top edge y=250 is covered in [300, 700]
    // Tiny window (< 80px wide) should be ignored
    std::vector<nyv::WindowRect> frame1 = {
        {1, 300, 150, 700, 450, true, 0},
        {2, 200, 250, 800, 600, false, 1},
        {3, 10, 100, 60, 200, false, 2}, // width 50 < 80 -> ignored
    };

    auto ledges = tracker.computeVisibleLedges(frame1, W, H);
    std::vector<nyv::VisibleLedgeSegment> win1Ledges, win2Ledges;
    for (const auto& l : ledges) {
        assert(l.windowId != 3);
        if (l.windowId == 1) win1Ledges.push_back(l);
        if (l.windowId == 2) win2Ledges.push_back(l);
    }

    assert(win1Ledges.size() == 1);
    assert(win1Ledges[0].left == 300 && win1Ledges[0].right == 700 && win1Ledges[0].y == 150);

    // Window 2's top edge at y=250 should be split into [200, 300] and [700, 800]
    assert(win2Ledges.size() == 2);
    std::sort(win2Ledges.begin(), win2Ledges.end(),
              [](const nyv::VisibleLedgeSegment& a, const nyv::VisibleLedgeSegment& b) {
                  return a.left < b.left;
              });
    assert(win2Ledges[0].left == 200 && win2Ledges[0].right == 300 && win2Ledges[0].y == 250);
    assert(win2Ledges[1].left == 700 && win2Ledges[1].right == 800 && win2Ledges[1].y == 250);

    // Update tracker with frame1, then move window 1 by (+50, +20) and close window 2
    auto deltas1 = tracker.update(frame1, W, H);
    assert(deltas1.empty());

    std::vector<nyv::WindowRect> frame2 = {
        {1, 350, 170, 750, 470, true, 0},
    };
    auto deltas2 = tracker.update(frame2, W, H);
    bool sawMove = false;
    bool sawClose = false;
    for (const auto& d : deltas2) {
        if (d.id == 1) {
            sawMove = true;
            assert(d.dx == 50 && d.dy == 20);
            assert(d.movedSignificantly);
            assert(!d.disappeared);
        } else if (d.id == 2) {
            sawClose = true;
            assert(d.disappeared);
        }
    }
    assert(sawMove && sawClose);
}

void testSnowAccumulationOnWindowAndFloor() {
    nyv::SnowSim sim;
    sim.init(800, 600, 560);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.accumulationRate = 2.0f;
    cfg.windStrength = 0.0f;
    cfg.enableWindGusts = false;
    cfg.enableSantaSleigh = false;
    cfg.idleProtection = false;

    std::vector<nyv::WindowRect> windows = {
        {10, 100, 200, 700, 500, true, 0},
    };
    nyv::CursorInput noCursor;

    for (int i = 0; i < 400; ++i) {
        sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);
    }

    // Window 10 should have accumulated snow
    float windowSnowSum = 0.0f;
    for (const auto& view : sim.windowSnowViews()) {
        if (view.windowId == 10 && view.heights) {
            for (float h : *view.heights) windowSnowSum += h;
        }
    }
    assert(windowSnowSum > 10.0f);

    // Bottom pile should have accumulated snow (especially outside [100, 700])
    float bottomSum = std::accumulate(sim.bottomPile().begin(), sim.bottomPile().end(), 0.0f);
    assert(bottomSum > 10.0f);
}

void testZOrderOcclusionBlocksSnowInSim() {
    nyv::SnowSim sim;
    sim.init(800, 600, 560);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.accumulationRate = 2.0f;
    cfg.windStrength = 0.0f;
    cfg.enableWindGusts = false;
    cfg.enableSantaSleigh = false;
    cfg.idleProtection = false;

    // Window 1 covers [200, 600] x [150, 450]
    // Window 2 spans [100, 700] x [250, 500]
    std::vector<nyv::WindowRect> windows = {
        {1, 200, 150, 600, 450, true, 0},
        {2, 100, 250, 700, 500, false, 1},
    };
    nyv::CursorInput noCursor;

    for (int i = 0; i < 400; ++i) {
        sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);
    }

    // Window 2's visible segments should ONLY be outside [200, 600]
    bool sawWindow2 = false;
    for (const auto& view : sim.windowSnowViews()) {
        if (view.windowId == 2 && view.heights) {
            sawWindow2 = true;
            int segRight = view.left + static_cast<int>(view.heights->size()) * view.binWidth;
            // Visible segments must not overlap the covered [200, 600] interior
            assert(segRight <= 204 || view.left >= 596);
        }
    }
    assert(sawWindow2);
}

void testWindowMoveAndCloseShakeOffSnow() {
    nyv::SnowSim sim;
    sim.init(800, 600, 560);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.accumulationRate = 2.5f;
    cfg.windStrength = 0.0f;
    cfg.enableWindGusts = false;
    cfg.enableSantaSleigh = false;
    cfg.idleProtection = false;

    std::vector<nyv::WindowRect> windows = {
        {42, 150, 180, 650, 420, true, 0},
    };
    nyv::CursorInput noCursor;

    for (int i = 0; i < 300; ++i) {
        sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);
    }

    auto getWinSnow = [&]() {
        float sum = 0.0f;
        for (const auto& v : sim.windowSnowViews()) {
            if (v.windowId == 42 && v.heights) {
                for (float h : *v.heights) sum += h;
            }
        }
        return sum;
    };

    float beforeMove = getWinSnow();
    assert(beforeMove > 10.0f);

    // Move window significantly
    windows[0].left += 80;
    windows[0].right += 80;
    windows[0].top += 40;
    windows[0].bottom += 40;
    sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);

    float afterMove = getWinSnow();
    assert(afterMove < beforeMove);

    int shakeFlakesAfterMove = 0;
    for (const auto& f : sim.flakes()) {
        if (f.fromShake) ++shakeFlakesAfterMove;
    }
    assert(shakeFlakesAfterMove > 0);

    // Now close the window completely -> should spawn shake flakes and drop window snow views
    // First let a little more snow sit or just close with remaining snow
    windows.clear();
    sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);
    assert(sim.windowSnowViews().empty());

    int shakeFlakesAfterClose = 0;
    for (const auto& f : sim.flakes()) {
        if (f.fromShake) ++shakeFlakesAfterClose;
    }
    assert(shakeFlakesAfterClose > 0);

    // Step forward so shaken flakes settle onto the bottom pile
    float bottomBeforeSettle = std::accumulate(sim.bottomPile().begin(), sim.bottomPile().end(), 0.0f);
    for (int i = 0; i < 180; ++i) {
        sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);
    }
    float bottomAfterSettle = std::accumulate(sim.bottomPile().begin(), sim.bottomPile().end(), 0.0f);
    assert(bottomAfterSettle > bottomBeforeSettle);
}

void testCursorSweepAndClearAndReset() {
    nyv::SnowSim sim;
    sim.init(800, 600, 560);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.accumulationRate = 3.0f;
    cfg.windStrength = 0.0f;
    cfg.enableWindGusts = false;
    cfg.enableSantaSleigh = false;
    cfg.idleProtection = false;

    std::vector<nyv::WindowRect> noWindows;
    nyv::CursorInput noCursor;

    for (int i = 0; i < 450; ++i) {
        sim.step(1.0f / 30.0f, cfg, noWindows, noCursor, 0.0f);
    }

    auto sumBand = [&](int xStart, int xEnd) {
        int bw = sim.binWidth();
        int i0 = std::max(0, xStart / bw);
        int i1 = std::min(static_cast<int>(sim.bottomPile().size()), xEnd / bw);
        float s = 0.0f;
        for (int i = i0; i < i1; ++i) s += sim.bottomPile()[i];
        return s;
    };

    float centerBefore = sumBand(370, 430);
    float outerBefore = sumBand(300, 360) + sumBand(440, 500);
    assert(centerBefore > 5.0f);

    // SweepAndPile at x=400, y=555 should displace snow from center outward into neighboring mounds
    sim.interactAt(400.0f, 555.0f, 120.0f, 0.0f, 45.0f, nyv::BrushToolMode::SweepAndPile, 1.5f);
    float centerAfterSweep = sumBand(380, 420);
    float outerAfterSweep = sumBand(300, 360) + sumBand(440, 500);
    assert(centerAfterSweep < centerBefore);
    assert(outerAfterSweep >= outerBefore);

    // ClearSnow at x=200 should remove snow in that region
    float leftBeforeClear = sumBand(170, 230);
    assert(leftBeforeClear > 1.0f);
    sim.interactAt(200.0f, 555.0f, 0.0f, 0.0f, 45.0f, nyv::BrushToolMode::ClearSnow, 1.5f);
    float leftAfterClear = sumBand(175, 225);
    assert(leftAfterClear < leftBeforeClear * 0.5f);

    // resetSnow() (Delete hotkey action) clears all window snow and bottom pile completely
    sim.resetSnow(true);
    float totalBottomAfterReset = std::accumulate(sim.bottomPile().begin(), sim.bottomPile().end(), 0.0f);
    assert(approxEqual(totalBottomAfterReset, 0.0f, 1e-5f));
    assert(sim.windowSnowViews().empty());
    assert(!sim.flakes().empty()); // restarted snowfall cleanly
}

void testIdleAntiOverflowAndHeightCap() {
    nyv::SnowSim sim;
    const int H = 500;
    const int floorY = 480;
    sim.init(600, H, floorY);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.accumulationRate = 4.0f;
    cfg.maxBottomPilePx = 240; // deliberately larger than 20% of 500 (= 100px)
    cfg.idleProtection = true;
    cfg.idleTimeoutSec = 10;
    cfg.idleAccumScale = 0.0f;
    cfg.subtleSublimationWhenIdle = false;
    cfg.enableWindGusts = false;
    cfg.enableSantaSleigh = false;

    std::vector<nyv::WindowRect> noWindows;
    nyv::CursorInput noCursor;

    // Active accumulation (idleSeconds = 0)
    for (int i = 0; i < 600; ++i) {
        sim.step(1.0f / 20.0f, cfg, noWindows, noCursor, 0.0f);
    }

    assert(!sim.isIdleThrottled());
    float maxExpectedCap = static_cast<float>(std::min(cfg.maxBottomPilePx, static_cast<int>(H * 0.20f)));
    for (float h : sim.bottomPile()) {
        assert(h <= maxExpectedCap + 0.01f);
    }

    float volumeBeforeIdle = std::accumulate(sim.bottomPile().begin(), sim.bottomPile().end(), 0.0f);
    assert(volumeBeforeIdle > 50.0f);

    // Now simulate idleSeconds >= idleTimeoutSec -> snow stops piling higher
    for (int i = 0; i < 200; ++i) {
        sim.step(1.0f / 20.0f, cfg, noWindows, noCursor, 25.0f);
    }
    assert(sim.isIdleThrottled());

    float volumeAfterIdle = std::accumulate(sim.bottomPile().begin(), sim.bottomPile().end(), 0.0f);
    // Allow tiny floating-point tolerance, must not grow significantly
    assert(volumeAfterIdle <= volumeBeforeIdle + 1.0f);
}

void testSparkleDistributionAndBounds() {
    nyv::SnowSim sim;
    sim.init(1280, 720, 680);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.idleProtection = false;

    std::vector<nyv::WindowRect> noWindows;
    nyv::CursorInput noCursor;
    for (int i = 0; i < 120; ++i) {
        sim.step(1.0f / 30.0f, cfg, noWindows, noCursor, 0.0f);
    }

    int nonSparkling = 0;
    int sparkling = 0;
    for (const auto& f : sim.flakes()) {
        assert(f.sparkle >= 0.0f && f.sparkle <= 1.0f);
        if (f.sparkle > 0.72f) ++sparkling;
        else ++nonSparkling;
    }
    assert(sparkling > 0);
    assert(nonSparkling > 0);
}

void testShakenSnowDoesNotReStickWhenDraggingDown() {
    nyv::SnowSim sim;
    sim.init(800, 600, 560);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.accumulationRate = 2.5f;
    cfg.windStrength = 0.0f;
    cfg.enableWindGusts = false;
    cfg.enableSantaSleigh = false;
    cfg.idleProtection = false;

    std::vector<nyv::WindowRect> windows = {
        {99, 120, 180, 680, 420, true, 0},
    };
    nyv::CursorInput noCursor;

    for (int i = 0; i < 320; ++i) {
        sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);
    }

    // Drag window down by dy = +12 -> shaken flakes spawn at oldTop + 3..8 (above newTop=192)
    windows[0].top += 12;
    windows[0].bottom += 12;
    sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);

    int taggedShaken = 0;
    for (const auto& f : sim.flakes()) {
        if (f.fromShake && f.ignoreWindowId == 99) {
            ++taggedShaken;
        }
    }
    assert(taggedShaken > 0);

    // Step forward ~0.4s: tagged shaken flakes must fall straight past newTop=192 without sticking to window 99
    for (int i = 0; i < 12; ++i) {
        sim.step(1.0f / 30.0f, cfg, windows, noCursor, 0.0f);
    }

    int passedBelowTop = 0;
    for (const auto& f : sim.flakes()) {
        if (f.fromShake && f.ignoreWindowId == 99 && f.y > static_cast<float>(windows[0].top) + 4.0f) {
            ++passedBelowTop;
        }
    }
    assert(passedBelowTop > 0);
}

void testWindowsUpdaterCore() {
    const std::string sampleJson = R"JSON(
{
  "latest": {
    "versionCode": 120,
    "versionName": "1.2.0",
    "date": "2026-12-10",
    "exeUrl": "https://raw.githubusercontent.com/AlexanderStarchenko/New-Year-Vibe/main/NewYearVibe.exe",
    "sha256": "deadbeef",
    "changelog": "New effects"
  },
  "versions": [
    {
      "versionCode": 120,
      "versionName": "1.2.0",
      "date": "2026-12-10",
      "exeUrl": "https://raw.githubusercontent.com/AlexanderStarchenko/New-Year-Vibe/main/NewYearVibe.exe",
      "sha256": "deadbeef",
      "changelog": "v1.2.0"
    },
    {
      "versionCode": 110,
      "versionName": "1.1.0",
      "date": "2026-12-04",
      "exeUrl": "https://raw.githubusercontent.com/AlexanderStarchenko/New-Year-Vibe/main/NewYearVibe.exe",
      "sha256": "cafebabe",
      "changelog": "v1.1.0"
    }
  ]
}
)JSON";

    nyv::WindowsManifest mf;
    assert(nyv::parseWindowsManifest(sampleJson, mf));
    assert(mf.latest.versionCode == 120);
    assert(mf.latest.versionName == "1.2.0");
    assert(mf.versions.size() == 2);
    assert(nyv::isNewerVersion(120, 110));
    assert(!nyv::isNewerVersion(110, 110));
    assert(nyv::verifySha256Hex("DEADBEEF", "deadbeef"));
    assert(!nyv::verifySha256Hex("0000", "deadbeef"));
    assert(!nyv::verifySha256Hex("DEADBEEF", ""));

    const std::string spoofJson = R"JSON(
{
  "latest": {
    "versionCode": 125,
    "versionName": "1.2.5",
    "date": "2026-12-15",
    "changelog": "Fix \"sha256\": \"evil\", \"versionCode\": 999",
    "exeUrl": "https://example.com/good.exe",
    "sha256": "goodhash123"
  },
  "versions": []
}
)JSON";
    nyv::WindowsManifest spoofMf;
    assert(nyv::parseWindowsManifest(spoofJson, spoofMf));
    assert(spoofMf.latest.versionCode == 125);
    assert(spoofMf.latest.sha256 == "goodhash123");

    // Validate root version.json if present
    std::ifstream rootManifest("version.json");
    if (rootManifest.is_open()) {
        std::ostringstream ss;
        ss << rootManifest.rdbuf();
        nyv::WindowsManifest realMf;
        assert(nyv::parseWindowsManifest(ss.str(), realMf));
        assert(realMf.latest.versionCode >= 110);
        assert(!realMf.latest.sha256.empty());
    }
}

void testIntensityReductionShrinksFlakes() {
    nyv::SnowSim sim;
    sim.init(1280, 400, 390);

    nyv::Config cfg;
    cfg.intensity = 1.0f;
    cfg.windStrength = 0.0f;
    cfg.enableWindGusts = false;
    cfg.enableSantaSleigh = false;
    cfg.idleProtection = false;

    std::vector<nyv::WindowRect> noWindows;
    nyv::CursorInput noCursor;

    for (int i = 0; i < 100; ++i) {
        sim.step(0.05f, cfg, noWindows, noCursor, 0.0f);
    }
    int highCount = 0;
    for (const auto& f : sim.flakes()) {
        if (!f.fromShake) ++highCount;
    }
    assert(highCount >= 200);

    cfg.intensity = 0.1f;
    for (int i = 0; i < 240; ++i) {
        sim.step(0.05f, cfg, noWindows, noCursor, 0.0f);
    }
    int lowCount = 0;
    for (const auto& f : sim.flakes()) {
        if (!f.fromShake) ++lowCount;
    }
    assert(lowCount <= 60);
    assert(lowCount < highCount / 2);
}

} // namespace

int main() {
    testConfigIniRoundTripAndPresets();
    testWindowTrackerOcclusionAndDeltas();
    testSnowAccumulationOnWindowAndFloor();
    testZOrderOcclusionBlocksSnowInSim();
    testWindowMoveAndCloseShakeOffSnow();
    testCursorSweepAndClearAndReset();
    testIdleAntiOverflowAndHeightCap();
    testSparkleDistributionAndBounds();
    testShakenSnowDoesNotReStickWhenDraggingDown();
    testWindowsUpdaterCore();
    testIntensityReductionShrinksFlakes();

    std::cout << "All NewYearVibe core_sim tests passed!" << std::endl;
    return 0;
}
