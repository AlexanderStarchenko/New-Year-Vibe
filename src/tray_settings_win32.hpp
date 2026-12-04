#pragma once

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>

#include <functional>
#include <string>

namespace nyv {
struct Config;
}

namespace nyv {

struct TrayCallbacks {
    std::function<void()> onConfigChanged;
    std::function<void()> onResetSnow;
    std::function<void()> onTogglePause;
    std::function<void()> onToggleInteractive;
    std::function<void(int)> onSelectPreset;
    std::function<void()> onCheckUpdates;
    std::function<void()> onExit;
};

class TraySettingsWin32 {
public:
    TraySettingsWin32() = default;
    ~TraySettingsWin32();

    TraySettingsWin32(const TraySettingsWin32&) = delete;
    TraySettingsWin32& operator=(const TraySettingsWin32&) = delete;

    bool init(HINSTANCE hInst, HWND mainHwnd, nyv::Config* cfg,
              const std::string& configPath, TrayCallbacks callbacks);
    void destroy();

    bool handleTrayMessage(WPARAM wParam, LPARAM lParam);
    void recreateTrayIcon();
    void showSettingsWindow();
    void syncUiFromConfig();
    void setUpdateStatusText(const std::wstring& status, bool busy = false);
    HWND settingsHwnd() const { return settingsHwnd_; }

    static constexpr UINT kTrayCallbackMsg = WM_APP + 101;

private:
    static LRESULT CALLBACK SettingsWndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam);
    LRESULT handleSettingsMsg(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam);

    void showTrayContextMenu();
    void createSettingsWindow();
    void updateValueLabels();
    void applyTrackbarsToConfig();
    void applyCheckboxesToConfig();
    void saveConfigNow();
    HFONT getUiFont() const { return uiFont_; }
    int s(int px) const;

    HINSTANCE hInst_ = nullptr;
    HWND mainHwnd_ = nullptr;
    HWND settingsHwnd_ = nullptr;
    nyv::Config* cfg_ = nullptr;
    std::string configPath_;
    TrayCallbacks callbacks_;

    bool trayAdded_ = false;
    bool updatingUi_ = false;
    int dpi_ = 96;
    HFONT uiFont_ = nullptr;

    // Trackbars
    HWND tbIntensity_ = nullptr;
    HWND tbWind_ = nullptr;
    HWND tbFlakeSize_ = nullptr;
    HWND tbMaxPile_ = nullptr;
    HWND tbBrushRadius_ = nullptr;
    HWND tbIdleTimeout_ = nullptr;
    HWND tbFrostIntensity_ = nullptr;
    HWND tbSoundVolume_ = nullptr;

    // Live value labels
    HWND lblIntensity_ = nullptr;
    HWND lblWind_ = nullptr;
    HWND lblFlakeSize_ = nullptr;
    HWND lblMaxPile_ = nullptr;
    HWND lblBrushRadius_ = nullptr;
    HWND lblIdleTimeout_ = nullptr;
    HWND lblFrostIntensity_ = nullptr;
    HWND lblSoundVolume_ = nullptr;

    // Checkboxes
    HWND chkIdleProtection_ = nullptr;
    HWND chkCursorInteraction_ = nullptr;
    HWND chkInteractiveMode_ = nullptr;
    HWND chkGarlands_ = nullptr;
    HWND chkWindowGarlands_ = nullptr;
    HWND chkSanta_ = nullptr;
    HWND chkWindGusts_ = nullptr;
    HWND chkSparkles_ = nullptr;
    HWND chkFrostCorners_ = nullptr;
    HWND chkFireplaceSound_ = nullptr;
    HWND chkSleighBells_ = nullptr;

    // Comboboxes & buttons
    HWND cmbTheme_ = nullptr;
    HWND cmbDeleteHotkey_ = nullptr;
    HWND btnResetNow_ = nullptr;
    HWND btnSaveClose_ = nullptr;
    HWND lblUpdateStatus_ = nullptr;
    HWND btnCheckUpdates_ = nullptr;
};

} // namespace nyv
