#include "config.hpp"

#include <algorithm>
#include <cctype>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <locale>
#include <sstream>

namespace nyv {

namespace {

std::string trim(const std::string& s) {
    size_t start = 0;
    while (start < s.size() && std::isspace(static_cast<unsigned char>(s[start]))) {
        ++start;
    }
    size_t end = s.size();
    while (end > start && std::isspace(static_cast<unsigned char>(s[end - 1]))) {
        --end;
    }
    return s.substr(start, end - start);
}

bool parseBool(const std::string& val, bool fallback) {
    std::string lower;
    lower.reserve(val.size());
    for (char c : val) {
        lower.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(c))));
    }
    if (lower == "1" || lower == "true" || lower == "yes" || lower == "on") return true;
    if (lower == "0" || lower == "false" || lower == "no" || lower == "off") return false;
    return fallback;
}

float parseFloat(const std::string& val, float fallback) {
    std::istringstream iss(val);
    iss.imbue(std::locale::classic());
    float out = fallback;
    if (iss >> out) return out;
    return fallback;
}

int parseInt(const std::string& val, int fallback) {
    std::istringstream iss(val);
    iss.imbue(std::locale::classic());
    int out = fallback;
    if (iss >> out) return out;
    return fallback;
}

template <typename T>
T clampVal(T v, T lo, T hi) {
    return std::max(lo, std::min(v, hi));
}

} // namespace

bool saveConfigToIni(const std::string& path, const Config& cfg) {
    std::ofstream out(std::filesystem::u8path(path), std::ios::out | std::ios::trunc);
    if (!out.is_open()) {
        return false;
    }
    out.imbue(std::locale::classic());

    out << "[Snow]\n";
    out << "intensity=" << cfg.intensity << "\n";
    out << "windStrength=" << cfg.windStrength << "\n";
    out << "flakeSize=" << cfg.flakeSize << "\n";
    out << "accumulationRate=" << cfg.accumulationRate << "\n";
    out << "maxBottomPilePx=" << cfg.maxBottomPilePx << "\n";
    out << "maxWindowSnowPx=" << cfg.maxWindowSnowPx << "\n";

    out << "\n[Idle]\n";
    out << "idleProtection=" << (cfg.idleProtection ? 1 : 0) << "\n";
    out << "idleTimeoutSec=" << cfg.idleTimeoutSec << "\n";
    out << "idleAccumScale=" << cfg.idleAccumScale << "\n";
    out << "subtleSublimationWhenIdle=" << (cfg.subtleSublimationWhenIdle ? 1 : 0) << "\n";

    out << "\n[Cursor]\n";
    out << "cursorInteraction=" << (cfg.cursorInteraction ? 1 : 0) << "\n";
    out << "brushRadiusPx=" << cfg.brushRadiusPx << "\n";
    out << "brushForce=" << cfg.brushForce << "\n";
    out << "brushMode=" << static_cast<int>(cfg.brushMode) << "\n";
    out << "interactiveOverlayMode=" << (cfg.interactiveOverlayMode ? 1 : 0) << "\n";

    out << "\n[Features]\n";
    out << "enableGarlands=" << (cfg.enableGarlands ? 1 : 0) << "\n";
    out << "enableWindowGarlands=" << (cfg.enableWindowGarlands ? 1 : 0) << "\n";
    out << "enableSantaSleigh=" << (cfg.enableSantaSleigh ? 1 : 0) << "\n";
    out << "enableSparkles=" << (cfg.enableSparkles ? 1 : 0) << "\n";
    out << "enableWindGusts=" << (cfg.enableWindGusts ? 1 : 0) << "\n";
    out << "theme=" << static_cast<int>(cfg.theme) << "\n";
    out << "enableFrostCorners=" << (cfg.enableFrostCorners ? 1 : 0) << "\n";
    out << "frostIntensity=" << cfg.frostIntensity << "\n";

    out << "\n[Audio]\n";
    out << "enableFireplaceSound=" << (cfg.enableFireplaceSound ? 1 : 0) << "\n";
    out << "enableSleighBells=" << (cfg.enableSleighBells ? 1 : 0) << "\n";
    out << "soundVolume=" << cfg.soundVolume << "\n";

    out << "\n[General]\n";
    out << "deleteHotkey=" << static_cast<int>(cfg.deleteHotkey) << "\n";
    out << "paused=" << (cfg.paused ? 1 : 0) << "\n";
    out << "targetFps=" << cfg.targetFps << "\n";

    out.flush();
    return out.good();
}

bool loadConfigFromIni(const std::string& path, Config& cfg) {
    std::ifstream in(std::filesystem::u8path(path));
    if (!in.is_open()) {
        return false;
    }

    std::string line;
    while (std::getline(in, line)) {
        line = trim(line);
        if (line.empty() || line[0] == ';' || line[0] == '#' || line[0] == '[') {
            continue;
        }
        size_t eq = line.find('=');
        if (eq == std::string::npos) {
            continue;
        }
        std::string key = trim(line.substr(0, eq));
        std::string val = trim(line.substr(eq + 1));

        if (key == "intensity") {
            cfg.intensity = clampVal(parseFloat(val, cfg.intensity), 0.05f, 1.0f);
        } else if (key == "windStrength") {
            cfg.windStrength = clampVal(parseFloat(val, cfg.windStrength), -1.0f, 1.0f);
        } else if (key == "flakeSize") {
            cfg.flakeSize = clampVal(parseFloat(val, cfg.flakeSize), 0.3f, 3.0f);
        } else if (key == "accumulationRate") {
            cfg.accumulationRate = clampVal(parseFloat(val, cfg.accumulationRate), 0.0f, 3.0f);
        } else if (key == "maxBottomPilePx") {
            cfg.maxBottomPilePx = clampVal(parseInt(val, cfg.maxBottomPilePx), 10, 400);
        } else if (key == "maxWindowSnowPx") {
            cfg.maxWindowSnowPx = clampVal(parseInt(val, cfg.maxWindowSnowPx), 2, 60);
        } else if (key == "idleProtection") {
            cfg.idleProtection = parseBool(val, cfg.idleProtection);
        } else if (key == "idleTimeoutSec") {
            cfg.idleTimeoutSec = clampVal(parseInt(val, cfg.idleTimeoutSec), 5, 3600);
        } else if (key == "idleAccumScale") {
            cfg.idleAccumScale = clampVal(parseFloat(val, cfg.idleAccumScale), 0.0f, 1.0f);
        } else if (key == "subtleSublimationWhenIdle") {
            cfg.subtleSublimationWhenIdle = parseBool(val, cfg.subtleSublimationWhenIdle);
        } else if (key == "cursorInteraction") {
            cfg.cursorInteraction = parseBool(val, cfg.cursorInteraction);
        } else if (key == "brushRadiusPx") {
            cfg.brushRadiusPx = clampVal(parseInt(val, cfg.brushRadiusPx), 10, 200);
        } else if (key == "brushForce") {
            cfg.brushForce = clampVal(parseFloat(val, cfg.brushForce), 0.1f, 5.0f);
        } else if (key == "brushMode") {
            int m = clampVal(parseInt(val, static_cast<int>(cfg.brushMode)), 0, 2);
            cfg.brushMode = static_cast<BrushToolMode>(m);
        } else if (key == "interactiveOverlayMode") {
            cfg.interactiveOverlayMode = parseBool(val, cfg.interactiveOverlayMode);
        } else if (key == "enableGarlands") {
            cfg.enableGarlands = parseBool(val, cfg.enableGarlands);
        } else if (key == "enableWindowGarlands") {
            cfg.enableWindowGarlands = parseBool(val, cfg.enableWindowGarlands);
        } else if (key == "enableSantaSleigh") {
            cfg.enableSantaSleigh = parseBool(val, cfg.enableSantaSleigh);
        } else if (key == "enableSparkles") {
            cfg.enableSparkles = parseBool(val, cfg.enableSparkles);
        } else if (key == "enableWindGusts") {
            cfg.enableWindGusts = parseBool(val, cfg.enableWindGusts);
        } else if (key == "theme") {
            int t = clampVal(parseInt(val, static_cast<int>(cfg.theme)), 0, 2);
            cfg.theme = static_cast<ThemePalette>(t);
        } else if (key == "enableFrostCorners") {
            cfg.enableFrostCorners = parseBool(val, cfg.enableFrostCorners);
        } else if (key == "frostIntensity") {
            cfg.frostIntensity = clampVal(parseFloat(val, cfg.frostIntensity), 0.0f, 1.0f);
        } else if (key == "enableFireplaceSound") {
            cfg.enableFireplaceSound = parseBool(val, cfg.enableFireplaceSound);
        } else if (key == "enableSleighBells") {
            cfg.enableSleighBells = parseBool(val, cfg.enableSleighBells);
        } else if (key == "soundVolume") {
            cfg.soundVolume = clampVal(parseInt(val, cfg.soundVolume), 0, 100);
        } else if (key == "deleteHotkey") {
            int h = clampVal(parseInt(val, static_cast<int>(cfg.deleteHotkey)), 0, 1);
            cfg.deleteHotkey = static_cast<DeleteHotkeyMode>(h);
        } else if (key == "paused") {
            cfg.paused = parseBool(val, cfg.paused);
        } else if (key == "targetFps") {
            cfg.targetFps = clampVal(parseInt(val, cfg.targetFps), 15, 144);
        }
    }

    return true;
}

void applyIntensityPreset(Config& cfg, int presetIndex) {
    switch (presetIndex) {
        case 0: // Light
            cfg.intensity = 0.25f;
            cfg.windStrength = 0.05f;
            cfg.flakeSize = 0.85f;
            cfg.accumulationRate = 0.65f;
            break;
        case 1: // Cozy
            cfg.intensity = 0.55f;
            cfg.windStrength = 0.15f;
            cfg.flakeSize = 1.0f;
            cfg.accumulationRate = 1.0f;
            break;
        case 2: // Heavy
            cfg.intensity = 0.80f;
            cfg.windStrength = 0.28f;
            cfg.flakeSize = 1.15f;
            cfg.accumulationRate = 1.35f;
            break;
        case 3: // Blizzard
            cfg.intensity = 1.0f;
            cfg.windStrength = 0.65f;
            cfg.flakeSize = 1.25f;
            cfg.accumulationRate = 1.75f;
            break;
        default:
            applyIntensityPreset(cfg, 1);
            break;
    }
}

} // namespace nyv
