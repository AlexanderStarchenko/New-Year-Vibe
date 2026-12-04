#include "win32_windows.hpp"

#include <dwmapi.h>
#include <shellapi.h>

#include <algorithm>
#include <cstdint>
#include <cwchar>

#ifndef DWMWA_EXTENDED_FRAME_BOUNDS
#define DWMWA_EXTENDED_FRAME_BOUNDS 9
#endif

#ifndef DWMWA_CLOAKED
#define DWMWA_CLOAKED 14
#endif

namespace nyv {

namespace {

struct EnumContext {
    HWND selfOverlay = nullptr;
    HWND selfSettings = nullptr;
    HWND foreground = nullptr;
    int screenW = 0;
    int screenH = 0;
    std::vector<WindowRect> windows;
};

bool isIgnoredSystemClass(const wchar_t* cls) {
    if (!cls || cls[0] == L'\0') return false;
    return wcscmp(cls, L"Progman") == 0 ||
           wcscmp(cls, L"WorkerW") == 0 ||
           wcscmp(cls, L"Shell_TrayWnd") == 0 ||
           wcscmp(cls, L"Shell_SecondaryTrayWnd") == 0 ||
           wcscmp(cls, L"NotifyIconOverflowWindow") == 0 ||
           wcscmp(cls, L"TopLevelWindowForOverflowXamlIsland") == 0;
}

BOOL CALLBACK enumWindowsProc(HWND hwnd, LPARAM lParam) {
    auto* ctx = reinterpret_cast<EnumContext*>(lParam);
    if (!ctx) return FALSE;

    if (hwnd == ctx->selfOverlay || hwnd == ctx->selfSettings) {
        return TRUE;
    }

    if (!IsWindowVisible(hwnd) || IsIconic(hwnd)) {
        return TRUE;
    }

    // Skip cloaked UWP/virtual-desktop/background windows.
    DWORD cloaked = 0;
    if (SUCCEEDED(DwmGetWindowAttribute(hwnd, DWMWA_CLOAKED, &cloaked, sizeof(cloaked))) && cloaked != 0) {
        return TRUE;
    }

    LONG_PTR exStyle = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
    LONG_PTR style = GetWindowLongPtrW(hwnd, GWL_STYLE);

    // Skip tool windows and ownerless/captionless no-activate overlays.
    if ((exStyle & WS_EX_TOOLWINDOW) != 0) {
        return TRUE;
    }
    if ((exStyle & WS_EX_NOACTIVATE) != 0 && (style & WS_CAPTION) == 0) {
        return TRUE;
    }

    // Skip invisible or click-through transparent layered windows (e.g. HUD overlays).
    if ((exStyle & WS_EX_LAYERED) != 0) {
        if ((exStyle & WS_EX_TRANSPARENT) != 0) {
            return TRUE;
        }
        BYTE alpha = 255;
        DWORD flags = 0;
        if (GetLayeredWindowAttributes(hwnd, nullptr, &alpha, &flags)) {
            if ((flags & LWA_ALPHA) != 0 && alpha == 0) {
                return TRUE;
            }
        }
    }

    wchar_t className[64] = {};
    if (GetClassNameW(hwnd, className, static_cast<int>(std::size(className))) > 0) {
        if (isIgnoredSystemClass(className)) {
            return TRUE;
        }
    }

    RECT rc{};
    if (FAILED(DwmGetWindowAttribute(hwnd, DWMWA_EXTENDED_FRAME_BOUNDS, &rc, sizeof(rc)))) {
        if (!GetWindowRect(hwnd, &rc)) {
            return TRUE;
        }
    }

    const int w = rc.right - rc.left;
    const int h = rc.bottom - rc.top;
    if (w < 80 || h < 30) {
        return TRUE;
    }

    if (rc.right <= 0 || rc.left >= ctx->screenW || rc.bottom <= 0 || rc.top >= ctx->screenH) {
        return TRUE;
    }

    // Skip true borderless fullscreen apps covering the entire monitor without a caption
    // so fullscreen games/videos are not awkwardly treated as ledges.
    const bool coversFullMonitor =
        rc.left <= 0 && rc.top <= 0 && rc.right >= ctx->screenW && rc.bottom >= ctx->screenH;
    if (coversFullMonitor && (style & WS_CAPTION) == 0) {
        return TRUE;
    }

    WindowRect wr;
    wr.id = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(hwnd));
    wr.left = static_cast<int>(rc.left);
    wr.top = static_cast<int>(rc.top);
    wr.right = static_cast<int>(rc.right);
    wr.bottom = static_cast<int>(rc.bottom);
    wr.isForeground = (hwnd == ctx->foreground);
    wr.zOrder = static_cast<int>(ctx->windows.size());
    ctx->windows.push_back(wr);

    return TRUE;
}

int computeFloorY(int screenH) {
    int floorY = screenH;

    RECT workArea{};
    if (SystemParametersInfoW(SPI_GETWORKAREA, 0, &workArea, 0)) {
        if (workArea.bottom > 100 && workArea.bottom <= screenH) {
            floorY = static_cast<int>(workArea.bottom);
        }
    }

    APPBARDATA abd{};
    abd.cbSize = sizeof(abd);
    UINT_PTR state = SHAppBarMessage(ABM_GETSTATE, &abd);
    const bool autoHide = (state & ABS_AUTOHIDE) != 0;
    if (!autoHide && SHAppBarMessage(ABM_GETTASKBARPOS, &abd)) {
        if (abd.uEdge == ABE_BOTTOM && abd.rc.top > 100 && abd.rc.top < screenH) {
            floorY = std::min(floorY, static_cast<int>(abd.rc.top));
        }
    }

    return std::max(100, std::min(floorY, screenH));
}

} // namespace

DesktopSnapshot Win32WindowCollector::collect(HWND selfOverlayHwnd, HWND selfSettingsHwnd, float dt) {
    DesktopSnapshot snap;

    snap.screenWidth = std::max(1, GetSystemMetrics(SM_CXSCREEN));
    snap.screenHeight = std::max(1, GetSystemMetrics(SM_CYSCREEN));
    snap.floorY = computeFloorY(snap.screenHeight);

    EnumContext ctx;
    ctx.selfOverlay = selfOverlayHwnd;
    ctx.selfSettings = selfSettingsHwnd;
    ctx.foreground = GetForegroundWindow();
    ctx.screenW = snap.screenWidth;
    ctx.screenH = snap.screenHeight;
    ctx.windows.reserve(32);

    EnumWindows(enumWindowsProc, reinterpret_cast<LPARAM>(&ctx));
    snap.windows = std::move(ctx.windows);

    POINT pt{};
    if (GetCursorPos(&pt)) {
        snap.cursor.valid = true;
        snap.cursor.x = static_cast<float>(pt.x);
        snap.cursor.y = static_cast<float>(pt.y);
        if (hasPrevCursor_ && dt > 0.0001f) {
            snap.cursor.vx = static_cast<float>(pt.x - prevCursorPos_.x) / dt;
            snap.cursor.vy = static_cast<float>(pt.y - prevCursorPos_.y) / dt;
        }
        prevCursorPos_ = pt;
        hasPrevCursor_ = true;
    }

    snap.cursor.leftDown = (GetAsyncKeyState(VK_LBUTTON) & 0x8000) != 0;
    snap.cursor.rightDown = (GetAsyncKeyState(VK_RBUTTON) & 0x8000) != 0;

    LASTINPUTINFO lii{};
    lii.cbSize = sizeof(lii);
    if (GetLastInputInfo(&lii)) {
        const DWORD nowTick = GetTickCount();
        const int32_t signedDiff = static_cast<int32_t>(nowTick - lii.dwTime);
        snap.idleSeconds = (signedDiff > 0) ? (static_cast<float>(signedDiff) / 1000.0f) : 0.0f;
    }

    return snap;
}

} // namespace nyv
