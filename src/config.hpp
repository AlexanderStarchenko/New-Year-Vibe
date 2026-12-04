#pragma once

#include <string>

namespace nyv {

enum class DeleteHotkeyMode {
    CtrlShiftDelete = 0,
    AltDelete = 1
};

enum class BrushToolMode {
    SweepAndPile = 0,
    ClearSnow = 1,
    PileUp = 2
};

enum class ThemePalette {
    ClassicWinter = 0,
    NorthernLights = 1,
    GoldenHoliday = 2
};

struct Config {
    float intensity = 0.55f;
    float windStrength = 0.15f;
    float flakeSize = 1.0f;
    float accumulationRate = 1.0f;

    int maxBottomPilePx = 110;
    int maxWindowSnowPx = 14;
    bool idleProtection = true;
    int idleTimeoutSec = 45;
    float idleAccumScale = 0.0f;
    bool subtleSublimationWhenIdle = true;

    bool cursorInteraction = true;
    int brushRadiusPx = 42;
    float brushForce = 1.0f;
    BrushToolMode brushMode = BrushToolMode::SweepAndPile;
    bool interactiveOverlayMode = false;

    bool enableGarlands = true;
    bool enableWindowGarlands = false;
    bool enableSantaSleigh = true;
    bool enableSparkles = true;
    bool enableWindGusts = true;

    ThemePalette theme = ThemePalette::ClassicWinter;
    bool enableFrostCorners = true;
    float frostIntensity = 0.75f;

    bool enableFireplaceSound = false;
    bool enableSleighBells = false;
    int soundVolume = 35;

    DeleteHotkeyMode deleteHotkey = DeleteHotkeyMode::CtrlShiftDelete;
    bool paused = false;
    int targetFps = 60;
};

bool saveConfigToIni(const std::string& path, const Config& cfg);
bool loadConfigFromIni(const std::string& path, Config& cfg);
void applyIntensityPreset(Config& cfg, int presetIndex);

} // namespace nyv
