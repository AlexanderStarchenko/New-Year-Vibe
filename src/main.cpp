#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <commctrl.h>
#include <objbase.h>
#include <gdiplus.h>
#include <shlobj.h>

#include <algorithm>
#include <string>

#include "config.hpp"
#include "overlay_win32.hpp"
#include "snow_sim.hpp"
#include "sound_win32.hpp"
#include "tray_settings_win32.hpp"
#include "updater_win32.hpp"
#include "win32_windows.hpp"

#ifndef DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2
#define DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 (reinterpret_cast<HANDLE>(static_cast<INT_PTR>(-4)))
#endif

namespace {

constexpr wchar_t kMutexName[] = L"Local\\NewYearVibe_App_Mutex";
constexpr wchar_t kControllerClass[] = L"NewYearVibeControllerWnd";

enum HotkeyId : int {
    HK_RESET_SNOW = 1,
    HK_TOGGLE_PAUSE = 2,
    HK_TOGGLE_INTERACTIVE = 3,
};

struct AppState {
    nyv::Config cfg;
    std::string configPath;
    nyv::SnowSim sim;
    nyv::Win32WindowCollector collector;
    nyv::OverlayWin32 overlay;
    nyv::TraySettingsWin32 tray;
    nyv::SoundEngine soundEngine;
    nyv::Win32Updater updater;
    HWND ctrlHwnd = nullptr;
    UINT wmTaskbarCreated = 0;
    nyv::DeleteHotkeyMode registeredDeleteHotkey = nyv::DeleteHotkeyMode::CtrlShiftDelete;
    bool running = true;
    float timeSec = 0.0f;
};

void enableDpiAwareness() {
    HMODULE user32 = GetModuleHandleW(L"user32.dll");
    if (user32) {
        using SetDpiCtxFn = BOOL(WINAPI*)(HANDLE);
        auto setCtx = reinterpret_cast<SetDpiCtxFn>(
            reinterpret_cast<void*>(GetProcAddress(user32, "SetProcessDpiAwarenessContext")));
        if (setCtx && setCtx(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2)) {
            return;
        }
        using SetDpiAwareFn = BOOL(WINAPI*)();
        auto setAware = reinterpret_cast<SetDpiAwareFn>(
            reinterpret_cast<void*>(GetProcAddress(user32, "SetProcessDPIAware")));
        if (setAware) {
            setAware();
        }
    }
}

std::string wideToUtf8(const std::wstring& w) {
    if (w.empty()) return {};
    int len = WideCharToMultiByte(CP_UTF8, 0, w.c_str(), static_cast<int>(w.size()), nullptr, 0, nullptr, nullptr);
    if (len <= 0) return {};
    std::string out(static_cast<size_t>(len), '\0');
    WideCharToMultiByte(CP_UTF8, 0, w.c_str(), static_cast<int>(w.size()), out.data(), len, nullptr, nullptr);
    return out;
}

std::string getConfigFilePath() {
    wchar_t appData[MAX_PATH] = {};
    if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_APPDATA, nullptr, SHGFP_TYPE_CURRENT, appData))) {
        std::wstring dir = std::wstring(appData) + L"\\NewYearVibe";
        CreateDirectoryW(dir.c_str(), nullptr);
        return wideToUtf8(dir + L"\\config.ini");
    }
    return "config.ini";
}

void registerDeleteHotkey(HWND hwnd, nyv::DeleteHotkeyMode mode) {
    UnregisterHotKey(hwnd, HK_RESET_SNOW);
    UINT mods = (mode == nyv::DeleteHotkeyMode::AltDelete)
        ? MOD_ALT
        : (MOD_CONTROL | MOD_SHIFT);
    RegisterHotKey(hwnd, HK_RESET_SNOW, mods | MOD_NOREPEAT, VK_DELETE);
}

void registerAllHotkeys(AppState& app) {
    registerDeleteHotkey(app.ctrlHwnd, app.cfg.deleteHotkey);
    app.registeredDeleteHotkey = app.cfg.deleteHotkey;
    RegisterHotKey(app.ctrlHwnd, HK_TOGGLE_PAUSE, MOD_CONTROL | MOD_SHIFT | MOD_NOREPEAT, 'P');
    RegisterHotKey(app.ctrlHwnd, HK_TOGGLE_INTERACTIVE, MOD_CONTROL | MOD_SHIFT | MOD_NOREPEAT, 'B');
}

void unregisterAllHotkeys(HWND hwnd) {
    UnregisterHotKey(hwnd, HK_RESET_SNOW);
    UnregisterHotKey(hwnd, HK_TOGGLE_PAUSE);
    UnregisterHotKey(hwnd, HK_TOGGLE_INTERACTIVE);
}

void triggerResetSnow(AppState& app) {
    app.sim.resetSnow(true, &app.cfg);
    app.overlay.showToast(L"Снег сброшен", 1.5f);
}

void triggerTogglePause(AppState& app) {
    app.cfg.paused = !app.cfg.paused;
    app.soundEngine.update(app.cfg.enableFireplaceSound, app.cfg.paused, app.cfg.soundVolume);
    app.tray.syncUiFromConfig();
    nyv::saveConfigToIni(app.configPath, app.cfg);
    if (app.cfg.paused) {
        app.overlay.setInteractiveMode(false);
        app.overlay.showToast(L"Пауза — эффекты скрыты (Ctrl+Shift+P)", 1.5f);
    } else {
        app.overlay.setInteractiveMode(app.cfg.interactiveOverlayMode);
        app.overlay.showToast(L"Снегопад возобновлён", 1.5f);
    }
}

void triggerToggleInteractive(AppState& app) {
    app.cfg.interactiveOverlayMode = !app.cfg.interactiveOverlayMode;
    app.overlay.setInteractiveMode(app.cfg.interactiveOverlayMode && !app.cfg.paused);
    app.tray.syncUiFromConfig();
    nyv::saveConfigToIni(app.configPath, app.cfg);
    app.overlay.showToast(
        app.cfg.interactiveOverlayMode
            ? L"Режим лепки: ВКЛ (Ctrl+Shift+B — выход)"
            : L"Режим лепки: ВЫКЛ",
        1.8f);
}

LRESULT CALLBACK ControllerWndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    auto* app = reinterpret_cast<AppState*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));

    if (msg == WM_NCCREATE) {
        auto* cs = reinterpret_cast<CREATESTRUCTW*>(lParam);
        app = reinterpret_cast<AppState*>(cs->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(app));
        return TRUE;
    }

    if (app) {
        if (app->wmTaskbarCreated != 0 && msg == app->wmTaskbarCreated) {
            app->tray.recreateTrayIcon();
            return 0;
        }
        if (msg == nyv::TraySettingsWin32::kTrayCallbackMsg) {
            app->tray.handleTrayMessage(wParam, lParam);
            return 0;
        }
        if (msg == nyv::Win32Updater::kMsgUpdateCheckDone) {
            auto res = app->updater.takeLastCheckResult();
            HWND parent = (app->tray.settingsHwnd() && IsWindowVisible(app->tray.settingsHwnd()))
                ? app->tray.settingsHwnd()
                : hwnd;
            if (!res.ok) {
                app->tray.setUpdateStatusText(L"Ошибка проверки обновлений", false);
                MessageBoxW(parent, res.message.c_str(), L"New Year Vibe — Обновления",
                            MB_OK | MB_ICONWARNING | MB_TOPMOST);
            } else if (res.updateAvailable) {
                app->tray.setUpdateStatusText(L"Доступна новая версия!", false);
                std::wstring prompt = res.message + L"\n\nСкачать и установить обновление сейчас? (Резервная копия старой версии будет сохранена в %APPDATA%\\NewYearVibe\\backups)";
                if (MessageBoxW(parent, prompt.c_str(), L"New Year Vibe — Обновление",
                                MB_YESNO | MB_ICONINFORMATION | MB_TOPMOST) == IDYES) {
                    app->tray.setUpdateStatusText(L"Загрузка обновления...", true);
                    app->updater.startDownloadAsync(hwnd, res.manifest.latest);
                }
            } else {
                app->tray.setUpdateStatusText(
                    std::wstring(L"Версия актуальна (v") + nyv::Win32Updater::kCurrentVersionName + L")", false);
                MessageBoxW(parent, res.message.c_str(), L"New Year Vibe — Обновления",
                            MB_OK | MB_ICONINFORMATION | MB_TOPMOST);
            }
            return 0;
        }
        if (msg == nyv::Win32Updater::kMsgUpdateDownloadDone) {
            auto res = app->updater.takeLastDownloadResult();
            HWND parent = (app->tray.settingsHwnd() && IsWindowVisible(app->tray.settingsHwnd()))
                ? app->tray.settingsHwnd()
                : hwnd;
            if (!res.ok) {
                app->tray.setUpdateStatusText(L"Ошибка загрузки обновления", false);
                MessageBoxW(parent, res.message.c_str(), L"New Year Vibe — Обновление",
                            MB_OK | MB_ICONERROR | MB_TOPMOST);
            } else {
                std::wstring err;
                if (nyv::Win32Updater::applyStagedUpdateAndRestart(res.stagedExePath, err)) {
                    nyv::saveConfigToIni(app->configPath, app->cfg);
                    app->running = false;
                    PostQuitMessage(0);
                } else {
                    app->tray.setUpdateStatusText(L"Не удалось применить обновление", false);
                    MessageBoxW(parent, err.c_str(), L"New Year Vibe — Обновление",
                                MB_OK | MB_ICONERROR | MB_TOPMOST);
                }
            }
            return 0;
        }
        if (msg == WM_HOTKEY) {
            switch (static_cast<int>(wParam)) {
            case HK_RESET_SNOW:
                triggerResetSnow(*app);
                break;
            case HK_TOGGLE_PAUSE:
                triggerTogglePause(*app);
                break;
            case HK_TOGGLE_INTERACTIVE:
                triggerToggleInteractive(*app);
                break;
            default:
                break;
            }
            return 0;
        }
        if (msg == WM_CLOSE || (msg == WM_ENDSESSION && wParam != FALSE)) {
            nyv::saveConfigToIni(app->configPath, app->cfg);
            app->running = false;
            PostQuitMessage(0);
            return 0;
        }
    }

    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

} // namespace

int WINAPI wWinMain(HINSTANCE hInst, HINSTANCE, PWSTR, int) {
    HANDLE mutex = CreateMutexW(nullptr, TRUE, kMutexName);
    if (!mutex || GetLastError() == ERROR_ALREADY_EXISTS) {
        if (mutex) CloseHandle(mutex);
        return 0;
    }

    enableDpiAwareness();

    INITCOMMONCONTROLSEX icc = {};
    icc.dwSize = sizeof(icc);
    icc.dwICC = ICC_BAR_CLASSES | ICC_STANDARD_CLASSES;
    InitCommonControlsEx(&icc);

    Gdiplus::GdiplusStartupInput gdiplusInput;
    ULONG_PTR gdiplusToken = 0;
    if (Gdiplus::GdiplusStartup(&gdiplusToken, &gdiplusInput, nullptr) != Gdiplus::Ok) {
        CloseHandle(mutex);
        return 1;
    }

    AppState app;
    app.configPath = getConfigFilePath();
    nyv::loadConfigFromIni(app.configPath, app.cfg);
    app.wmTaskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");

    // Register hidden controller window for tray, hotkeys, and shutdown events
    WNDCLASSEXW wc = {};
    wc.cbSize = sizeof(WNDCLASSEXW);
    wc.lpfnWndProc = ControllerWndProc;
    wc.hInstance = hInst;
    wc.lpszClassName = kControllerClass;
    RegisterClassExW(&wc);

    app.ctrlHwnd = CreateWindowExW(
        0, kControllerClass, L"NewYearVibeController",
        WS_OVERLAPPED, 0, 0, 0, 0,
        nullptr, nullptr, hInst, &app);

    if (!app.ctrlHwnd || !app.overlay.create(hInst)) {
        if (app.ctrlHwnd) DestroyWindow(app.ctrlHwnd);
        Gdiplus::GdiplusShutdown(gdiplusToken);
        CloseHandle(mutex);
        return 1;
    }

    app.overlay.setInteractiveMode(app.cfg.interactiveOverlayMode && !app.cfg.paused);
    app.soundEngine.update(app.cfg.enableFireplaceSound, app.cfg.paused, app.cfg.soundVolume);

    nyv::TrayCallbacks callbacks;
    callbacks.onConfigChanged = [&]() {
        if (app.cfg.deleteHotkey != app.registeredDeleteHotkey) {
            registerDeleteHotkey(app.ctrlHwnd, app.cfg.deleteHotkey);
            app.registeredDeleteHotkey = app.cfg.deleteHotkey;
        }
        app.overlay.setInteractiveMode(app.cfg.interactiveOverlayMode && !app.cfg.paused);
        app.soundEngine.update(app.cfg.enableFireplaceSound, app.cfg.paused, app.cfg.soundVolume);
    };
    callbacks.onResetSnow = [&]() {
        triggerResetSnow(app);
    };
    callbacks.onTogglePause = [&]() {
        triggerTogglePause(app);
    };
    callbacks.onToggleInteractive = [&]() {
        triggerToggleInteractive(app);
    };
    callbacks.onSelectPreset = [&](int preset) {
        nyv::applyIntensityPreset(app.cfg, preset);
        const wchar_t* names[] = {L"Лёгкий снежок", L"Уютный вечер", L"Снегопад", L"Метель"};
        int idx = std::clamp(preset, 0, 3);
        app.overlay.showToast(names[idx], 1.5f);
    };
    callbacks.onCheckUpdates = [&]() {
        if (app.updater.isBusy()) return;
        app.tray.setUpdateStatusText(L"Проверка обновлений...", true);
        app.overlay.showToast(L"Проверка обновлений...", 1.5f);
        app.updater.startCheckAsync(app.ctrlHwnd);
    };
    callbacks.onExit = [&]() {
        app.running = false;
        PostQuitMessage(0);
    };

    app.tray.init(hInst, app.ctrlHwnd, &app.cfg, app.configPath, std::move(callbacks));
    registerAllHotkeys(app);

    // Initial desktop snapshot & simulation setup
    nyv::DesktopSnapshot snap = app.collector.collect(app.overlay.hwnd(), app.tray.settingsHwnd(), 0.016f);
    app.sim.init(snap.screenWidth, snap.screenHeight, snap.floorY);
    app.sim.resetSnow(true, &app.cfg);
    app.overlay.setPassthroughRegions(app.tray.settingsHwnd(), snap.floorY);

    if (app.cfg.paused) {
        app.overlay.showToast(L"New Year Vibe на паузе (Ctrl+Shift+P)", 2.0f);
    } else {
        app.overlay.showToast(L"New Year Vibe запущен ❄", 2.0f);
    }

    LARGE_INTEGER freq = {};
    LARGE_INTEGER prevTime = {};
    QueryPerformanceFrequency(&freq);
    QueryPerformanceCounter(&prevTime);
    LARGE_INTEGER nextFrameTime = prevTime;

    bool prevSantaActive = false;
    bool overlayHiddenForPause = false;
    MSG msg = {};
    while (app.running) {
        while (PeekMessageW(&msg, nullptr, 0, 0, PM_REMOVE)) {
            if (msg.message == WM_QUIT) {
                app.running = false;
                break;
            }
            HWND settings = app.tray.settingsHwnd();
            if (settings && IsWindowVisible(settings) && IsDialogMessageW(settings, &msg)) {
                continue;
            }
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
        if (!app.running) break;

        app.soundEngine.poll();

        if (app.cfg.paused) {
            if (app.overlay.hasActiveToast()) {
                LARGE_INTEGER now = {};
                QueryPerformanceCounter(&now);
                LONGLONG toastTicks = std::max<LONGLONG>(1, freq.QuadPart / 60);
                if (now.QuadPart < nextFrameTime.QuadPart) {
                    DWORD waitMs = std::max<DWORD>(1u, static_cast<DWORD>(
                        ((nextFrameTime.QuadPart - now.QuadPart) * 1000LL) / freq.QuadPart));
                    MsgWaitForMultipleObjects(0, nullptr, FALSE, waitMs, QS_ALLINPUT);
                    continue;
                }
                float dt = static_cast<float>(now.QuadPart - prevTime.QuadPart) / static_cast<float>(freq.QuadPart);
                prevTime = now;
                nextFrameTime.QuadPart = now.QuadPart + toastTicks;
                dt = std::clamp(dt, 0.001f, 0.05f);

                app.overlay.renderToastOnly(app.sim.screenWidth(), app.sim.screenHeight(), dt);
                overlayHiddenForPause = false;
            } else {
                if (!overlayHiddenForPause) {
                    app.overlay.clearAndHide();
                    overlayHiddenForPause = true;
                }
                // Sleep cleanly with minimal CPU while paused
                MsgWaitForMultipleObjects(0, nullptr, FALSE, 250, QS_ALLINPUT);
                QueryPerformanceCounter(&prevTime);
                nextFrameTime = prevTime;
            }
            continue;
        }

        overlayHiddenForPause = false;

        LARGE_INTEGER now = {};
        QueryPerformanceCounter(&now);
        const int targetFps = std::clamp(app.cfg.targetFps, 15, 144);
        const LONGLONG frameTicks = std::max<LONGLONG>(1, freq.QuadPart / targetFps);
        if (now.QuadPart < nextFrameTime.QuadPart) {
            DWORD waitMs = std::max<DWORD>(1u, static_cast<DWORD>(
                ((nextFrameTime.QuadPart - now.QuadPart) * 1000LL) / freq.QuadPart));
            MsgWaitForMultipleObjects(0, nullptr, FALSE, waitMs, QS_ALLINPUT);
            continue;
        }

        float dt = static_cast<float>(now.QuadPart - prevTime.QuadPart) / static_cast<float>(freq.QuadPart);
        prevTime = now;
        nextFrameTime.QuadPart = now.QuadPart + frameTicks;
        dt = std::clamp(dt, 0.001f, 0.05f);
        app.timeSec += dt;

        snap = app.collector.collect(app.overlay.hwnd(), app.tray.settingsHwnd(), dt);
        if (snap.screenWidth != app.sim.screenWidth() ||
            snap.screenHeight != app.sim.screenHeight() ||
            snap.floorY != app.sim.floorY()) {
            app.sim.resize(snap.screenWidth, snap.screenHeight, snap.floorY);
        }

        HWND settingsHwnd = app.tray.settingsHwnd();
        app.overlay.setPassthroughRegions(settingsHwnd, snap.floorY);

        // Gate mouse clicks so normal work clicks never erase/sculpt snow unless interactive mode is active
        bool allowClicks = app.cfg.interactiveOverlayMode && snap.cursor.valid && snap.cursor.y < static_cast<float>(snap.floorY);
        if (allowClicks && settingsHwnd && IsWindowVisible(settingsHwnd)) {
            RECT sr{};
            POINT cpt{static_cast<LONG>(snap.cursor.x), static_cast<LONG>(snap.cursor.y)};
            if (GetWindowRect(settingsHwnd, &sr) && PtInRect(&sr, cpt)) {
                allowClicks = false;
            }
        }
        if (!allowClicks) {
            snap.cursor.leftDown = false;
            snap.cursor.rightDown = false;
        }

        app.sim.step(dt, app.cfg, snap.windows, snap.cursor, snap.idleSeconds);
        bool santaActive = app.sim.santa().active;
        if (!prevSantaActive && santaActive && app.cfg.enableSleighBells && !app.cfg.paused) {
            app.soundEngine.playSleighBells(app.cfg.soundVolume);
        }
        prevSantaActive = santaActive;

        app.overlay.render(app.sim, app.cfg, app.timeSec, dt);
    }

    nyv::saveConfigToIni(app.configPath, app.cfg);
    app.updater.shutdown();
    app.soundEngine.shutdown();
    unregisterAllHotkeys(app.ctrlHwnd);
    app.tray.destroy();
    app.overlay.destroy();
    DestroyWindow(app.ctrlHwnd);
    UnregisterClassW(kControllerClass, hInst);

    Gdiplus::GdiplusShutdown(gdiplusToken);
    CloseHandle(mutex);
    return 0;
}
