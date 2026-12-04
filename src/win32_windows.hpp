#pragma once

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif

#include <windows.h>
#include <vector>

#include "window_tracker.hpp"
#include "snow_sim.hpp"

namespace nyv {

struct DesktopSnapshot {
    int screenWidth = 0;
    int screenHeight = 0;
    int floorY = 0;
    std::vector<WindowRect> windows;
    CursorInput cursor{};
    float idleSeconds = 0.0f;
};

class Win32WindowCollector {
public:
    Win32WindowCollector() = default;

    DesktopSnapshot collect(HWND selfOverlayHwnd, HWND selfSettingsHwnd, float dt);

private:
    bool hasPrevCursor_ = false;
    POINT prevCursorPos_{0, 0};
};

} // namespace nyv
