#pragma once

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif

#include <windows.h>
#include <string>

#include "config.hpp"
#include "snow_sim.hpp"

namespace Gdiplus {
class Bitmap;
}

namespace nyv {

class OverlayWin32 {
public:
    OverlayWin32() = default;
    ~OverlayWin32();

    OverlayWin32(const OverlayWin32&) = delete;
    OverlayWin32& operator=(const OverlayWin32&) = delete;

    bool create(HINSTANCE hInst);
    void destroy();

    HWND hwnd() const { return hwnd_; }

    void setInteractiveMode(bool interactive);
    void setPassthroughRegions(HWND settingsHwnd, int floorY);
    bool hasActiveToast() const { return toastTimer_ > 0.0f && !toastMessage_.empty(); }
    void showToast(const std::wstring& message, float durationSec = 1.8f);
    void render(const SnowSim& sim, const Config& cfg, float timeSec, float dt);
    void renderToastOnly(int width, int height, float dt);
    void clearAndHide();

private:
    static LRESULT CALLBACK wndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam);
    bool ensureBackBuffer(int width, int height);
    void releaseBackBuffer();
    void ensureFrostCache(int width, int height, ThemePalette theme, float intensity);
    void releaseFrostCache();

    HWND hwnd_ = nullptr;
    HWND settingsHwnd_ = nullptr;
    int floorY_ = 0;
    HINSTANCE hInst_ = nullptr;
    int width_ = 0;
    int height_ = 0;

    HDC memDc_ = nullptr;
    HBITMAP dibBitmap_ = nullptr;
    HGDIOBJ oldBitmap_ = nullptr;
    void* dibBits_ = nullptr;

    Gdiplus::Bitmap* frostCache_ = nullptr;
    int frostCacheW_ = 0;
    int frostCacheH_ = 0;
    ThemePalette frostCacheTheme_ = ThemePalette::ClassicWinter;
    float frostCacheIntensity_ = -1.0f;

    bool interactive_ = false;
    std::wstring toastMessage_;
    float toastTimer_ = 0.0f;
    float toastDuration_ = 1.8f;
};

} // namespace nyv
