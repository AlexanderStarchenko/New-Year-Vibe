#include "tray_settings_win32.hpp"
#include "config.hpp"
#include "updater_win32.hpp"

#include <commctrl.h>
#include <shellapi.h>

#include <algorithm>
#include <cmath>
#include <cstdio>

namespace nyv {

namespace {

constexpr wchar_t kSettingsClassName[] = L"NewYearVibeSettingsWindow";
constexpr UINT kTrayIconId = 1;

enum ControlId : int {
    ID_TB_INTENSITY = 1001,
    ID_TB_WIND = 1002,
    ID_TB_FLAKESIZE = 1003,
    ID_TB_MAXPILE = 1004,
    ID_TB_BRUSHRADIUS = 1005,
    ID_TB_IDLETIMEOUT = 1006,
    ID_TB_FROST = 1007,
    ID_TB_SOUND_VOLUME = 1008,

    ID_CHK_IDLE_PROTECTION = 1010,
    ID_CHK_CURSOR_INTERACTION = 1011,
    ID_CHK_INTERACTIVE_MODE = 1012,
    ID_CHK_GARLANDS = 1013,
    ID_CHK_WIN_GARLANDS = 1014,
    ID_CHK_SANTA = 1015,
    ID_CHK_WIND_GUSTS = 1016,
    ID_CHK_SPARKLES = 1017,
    ID_CHK_FROST_CORNERS = 1018,
    ID_CHK_FIREPLACE_SOUND = 1019,
    ID_CHK_SLEIGH_BELLS = 1020,

    ID_CMB_DELETE_HOTKEY = 1030,
    ID_CMB_THEME = 1031,
    ID_BTN_RESET_NOW = 1040,
    ID_BTN_SAVE_CLOSE = 1041,
    ID_BTN_CHECK_UPDATES = 1042,
};

enum MenuCmd : UINT {
    IDM_PRESET_LIGHT = 2001,
    IDM_PRESET_COZY = 2002,
    IDM_PRESET_HEAVY = 2003,
    IDM_PRESET_BLIZZARD = 2004,

    IDM_THEME_CLASSIC = 2005,
    IDM_THEME_AURORA = 2006,
    IDM_THEME_GOLDEN = 2007,

    IDM_BRUSH_SWEEP = 2010,
    IDM_BRUSH_CLEAR = 2011,
    IDM_BRUSH_PILE = 2012,
    IDM_TOGGLE_CURSOR_INTERACTION = 2013,
    IDM_TOGGLE_INTERACTIVE_MODE = 2014,

    IDM_TOGGLE_GARLANDS = 2020,
    IDM_TOGGLE_WIN_GARLANDS = 2021,
    IDM_TOGGLE_SANTA = 2022,
    IDM_TOGGLE_WIND_GUSTS = 2023,
    IDM_TOGGLE_SPARKLES = 2024,
    IDM_TOGGLE_FROST_CORNERS = 2025,

    IDM_TOGGLE_FIREPLACE_SOUND = 2026,
    IDM_TOGGLE_SLEIGH_BELLS = 2027,

    IDM_RESET_SNOW = 2030,
    IDM_TOGGLE_PAUSE = 2031,
    IDM_OPEN_SETTINGS = 2032,
    IDM_CHECK_UPDATES = 2033,
    IDM_EXIT = 2034,
};

int getWindowDpiSafe(HWND hwnd) {
    using GetDpiForWindowFn = UINT(WINAPI*)(HWND);
    static auto fn = reinterpret_cast<GetDpiForWindowFn>(
        reinterpret_cast<void*>(GetProcAddress(GetModuleHandleW(L"user32.dll"), "GetDpiForWindow")));
    if (fn && hwnd) {
        UINT d = fn(hwnd);
        if (d >= 72 && d <= 480) return static_cast<int>(d);
    }
    HDC hdc = GetDC(hwnd);
    int d = hdc ? GetDeviceCaps(hdc, LOGPIXELSY) : 96;
    if (hdc) ReleaseDC(hwnd, hdc);
    return (d >= 72 && d <= 480) ? d : 96;
}

HICON loadAppIcon(HINSTANCE hInst) {
    HICON icon = static_cast<HICON>(LoadImageW(
        hInst, MAKEINTRESOURCEW(101), IMAGE_ICON,
        GetSystemMetrics(SM_CXSMICON), GetSystemMetrics(SM_CYSMICON), LR_SHARED));
    if (!icon) {
        icon = LoadIconW(hInst, MAKEINTRESOURCEW(101));
    }
    if (!icon) {
        icon = LoadIconW(nullptr, IDI_APPLICATION);
    }
    return icon;
}

} // namespace

TraySettingsWin32::~TraySettingsWin32() {
    destroy();
}

int TraySettingsWin32::s(int px) const {
    return MulDiv(px, dpi_, 96);
}

bool TraySettingsWin32::init(HINSTANCE hInst, HWND mainHwnd, nyv::Config* cfg,
                             const std::string& configPath, TrayCallbacks callbacks) {
    hInst_ = hInst;
    mainHwnd_ = mainHwnd;
    cfg_ = cfg;
    configPath_ = configPath;
    callbacks_ = std::move(callbacks);

    if (!mainHwnd_ || !cfg_) return false;

    recreateTrayIcon();

    // Register settings window class
    WNDCLASSEXW wc = {};
    wc.cbSize = sizeof(WNDCLASSEXW);
    wc.lpfnWndProc = &TraySettingsWin32::SettingsWndProc;
    wc.hInstance = hInst_;
    wc.hIcon = LoadIconW(hInst_, MAKEINTRESOURCEW(101));
    wc.hIconSm = loadAppIcon(hInst_);
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.hbrBackground = reinterpret_cast<HBRUSH>(static_cast<INT_PTR>(COLOR_BTNFACE + 1));
    wc.lpszClassName = kSettingsClassName;
    RegisterClassExW(&wc);

    return trayAdded_;
}

void TraySettingsWin32::recreateTrayIcon() {
    if (!mainHwnd_ || !hInst_) return;

    NOTIFYICONDATAW nid = {};
    nid.cbSize = sizeof(NOTIFYICONDATAW);
    nid.hWnd = mainHwnd_;
    nid.uID = kTrayIconId;
    nid.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    nid.uCallbackMessage = kTrayCallbackMsg;
    nid.hIcon = loadAppIcon(hInst_);
    wcsncpy_s(nid.szTip, L"New Year Vibe — Новогодний снег", _TRUNCATE);

    trayAdded_ = (Shell_NotifyIconW(NIM_ADD, &nid) == TRUE);
}

void TraySettingsWin32::destroy() {
    if (settingsHwnd_) {
        DestroyWindow(settingsHwnd_);
        settingsHwnd_ = nullptr;
    }
    if (uiFont_) {
        DeleteObject(uiFont_);
        uiFont_ = nullptr;
    }
    if (trayAdded_ && mainHwnd_) {
        NOTIFYICONDATAW nid = {};
        nid.cbSize = sizeof(NOTIFYICONDATAW);
        nid.hWnd = mainHwnd_;
        nid.uID = kTrayIconId;
        Shell_NotifyIconW(NIM_DELETE, &nid);
        trayAdded_ = false;
    }
    if (hInst_) {
        UnregisterClassW(kSettingsClassName, hInst_);
    }
}

bool TraySettingsWin32::handleTrayMessage(WPARAM wParam, LPARAM lParam) {
    if (wParam != kTrayIconId) return false;

    UINT evt = LOWORD(lParam);
    if (evt == WM_RBUTTONUP || evt == WM_CONTEXTMENU) {
        showTrayContextMenu();
        return true;
    }
    if (evt == WM_LBUTTONDBLCLK) {
        showSettingsWindow();
        return true;
    }
    return false;
}

void TraySettingsWin32::showTrayContextMenu() {
    if (!cfg_ || !mainHwnd_) return;

    HMENU root = CreatePopupMenu();
    HMENU intensityMenu = CreatePopupMenu();
    HMENU themeMenu = CreatePopupMenu();
    HMENU interactMenu = CreatePopupMenu();
    HMENU featuresMenu = CreatePopupMenu();
    HMENU soundMenu = CreatePopupMenu();

    // Intensity presets
    auto checkPreset = [&](int idx) -> UINT {
        float target = 0.55f;
        if (idx == 0) target = 0.25f;
        else if (idx == 1) target = 0.55f;
        else if (idx == 2) target = 0.80f;
        else if (idx == 3) target = 1.00f;
        return (std::fabs(cfg_->intensity - target) < 0.08f) ? MF_CHECKED : MF_UNCHECKED;
    };
    AppendMenuW(intensityMenu, MF_STRING | checkPreset(0), IDM_PRESET_LIGHT, L"Лёгкий снежок");
    AppendMenuW(intensityMenu, MF_STRING | checkPreset(1), IDM_PRESET_COZY, L"Уютный вечер");
    AppendMenuW(intensityMenu, MF_STRING | checkPreset(2), IDM_PRESET_HEAVY, L"Снегопад");
    AppendMenuW(intensityMenu, MF_STRING | checkPreset(3), IDM_PRESET_BLIZZARD, L"Метель");

    // Theme / Palette
    AppendMenuW(themeMenu, MF_STRING, IDM_THEME_CLASSIC, L"Классическая зима");
    AppendMenuW(themeMenu, MF_STRING, IDM_THEME_AURORA, L"Северное сияние");
    AppendMenuW(themeMenu, MF_STRING, IDM_THEME_GOLDEN, L"Золотой праздник");
    int themeIdx = std::clamp(static_cast<int>(cfg_->theme), 0, 2);
    CheckMenuRadioItem(themeMenu, 0, 2, static_cast<UINT>(themeIdx), MF_BYPOSITION);

    // Interaction mode
    AppendMenuW(interactMenu,
                MF_STRING | (cfg_->brushMode == BrushToolMode::SweepAndPile ? MF_CHECKED : MF_UNCHECKED),
                IDM_BRUSH_SWEEP, L"Взмах курсором (сбивать в кучу)");
    AppendMenuW(interactMenu,
                MF_STRING | (cfg_->brushMode == BrushToolMode::ClearSnow ? MF_CHECKED : MF_UNCHECKED),
                IDM_BRUSH_CLEAR, L"Убирать снег");
    AppendMenuW(interactMenu,
                MF_STRING | (cfg_->brushMode == BrushToolMode::PileUp ? MF_CHECKED : MF_UNCHECKED),
                IDM_BRUSH_PILE, L"Нагребать в кучу");
    AppendMenuW(interactMenu, MF_SEPARATOR, 0, nullptr);
    AppendMenuW(interactMenu,
                MF_STRING | (cfg_->cursorInteraction ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_CURSOR_INTERACTION, L"Взаимодействие курсором");
    AppendMenuW(interactMenu,
                MF_STRING | (cfg_->interactiveOverlayMode ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_INTERACTIVE_MODE, L"Режим лепки мышкой (Ctrl+Shift+B)");

    // Features ("Фишки")
    AppendMenuW(featuresMenu,
                MF_STRING | (cfg_->enableGarlands ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_GARLANDS, L"Новогодняя гирлянда");
    AppendMenuW(featuresMenu,
                MF_STRING | (cfg_->enableWindowGarlands ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_WIN_GARLANDS, L"Гирлянда на активном окне");
    AppendMenuW(featuresMenu,
                MF_STRING | (cfg_->enableFrostCorners ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_FROST_CORNERS, L"Морозные узоры по углам");
    AppendMenuW(featuresMenu,
                MF_STRING | (cfg_->enableSantaSleigh ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_SANTA, L"Пролёт Санты");
    AppendMenuW(featuresMenu,
                MF_STRING | (cfg_->enableWindGusts ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_WIND_GUSTS, L"Порывы ветра");
    AppendMenuW(featuresMenu,
                MF_STRING | (cfg_->enableSparkles ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_SPARKLES, L"Блеск снежинок");

    // Cozy sound ("Уютный звук")
    AppendMenuW(soundMenu,
                MF_STRING | (cfg_->enableFireplaceSound ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_FIREPLACE_SOUND, L"Треск камина (фон)");
    AppendMenuW(soundMenu,
                MF_STRING | (cfg_->enableSleighBells ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_SLEIGH_BELLS, L"Звон бубенчиков Санты");

    // Root menu
    AppendMenuW(root, MF_POPUP, reinterpret_cast<UINT_PTR>(intensityMenu), L"Интенсивность");
    AppendMenuW(root, MF_POPUP, reinterpret_cast<UINT_PTR>(themeMenu), L"Тема / Палитра");
    AppendMenuW(root, MF_POPUP, reinterpret_cast<UINT_PTR>(interactMenu), L"Режим взаимодействия");
    AppendMenuW(root, MF_POPUP, reinterpret_cast<UINT_PTR>(featuresMenu), L"Фишки");
    AppendMenuW(root, MF_POPUP, reinterpret_cast<UINT_PTR>(soundMenu), L"Уютный звук");
    AppendMenuW(root, MF_SEPARATOR, 0, nullptr);

    const wchar_t* resetLabel = (cfg_->deleteHotkey == DeleteHotkeyMode::AltDelete)
        ? L"Сбросить снег (Alt+Delete)"
        : L"Сбросить снег (Ctrl+Shift+Delete)";
    AppendMenuW(root, MF_STRING, IDM_RESET_SNOW, resetLabel);

    const wchar_t* pauseLabel = cfg_->paused
        ? L"Режим работы — продолжить (Ctrl+Shift+P)"
        : L"Пауза (Ctrl+Shift+P)";
    AppendMenuW(root, MF_STRING | (cfg_->paused ? MF_CHECKED : MF_UNCHECKED),
                IDM_TOGGLE_PAUSE, pauseLabel);

    AppendMenuW(root, MF_STRING, IDM_OPEN_SETTINGS, L"Настройки...");
    AppendMenuW(root, MF_STRING, IDM_CHECK_UPDATES, L"Проверить обновления...");
    AppendMenuW(root, MF_SEPARATOR, 0, nullptr);
    AppendMenuW(root, MF_STRING, IDM_EXIT, L"Выход");

    POINT pt = {};
    GetCursorPos(&pt);
    SetForegroundWindow(mainHwnd_);
    UINT cmd = TrackPopupMenu(root, TPM_RETURNCMD | TPM_RIGHTBUTTON | TPM_NONOTIFY,
                              pt.x, pt.y, 0, mainHwnd_, nullptr);
    PostMessageW(mainHwnd_, WM_NULL, 0, 0);
    DestroyMenu(root);

    if (cmd == 0) return;

    switch (cmd) {
    case IDM_PRESET_LIGHT:
    case IDM_PRESET_COZY:
    case IDM_PRESET_HEAVY:
    case IDM_PRESET_BLIZZARD: {
        int preset = static_cast<int>(cmd - IDM_PRESET_LIGHT);
        if (callbacks_.onSelectPreset) {
            callbacks_.onSelectPreset(preset);
        } else {
            applyIntensityPreset(*cfg_, preset);
            if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        }
        syncUiFromConfig();
        saveConfigNow();
        break;
    }
    case IDM_THEME_CLASSIC:
        cfg_->theme = ThemePalette::ClassicWinter;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_THEME_AURORA:
        cfg_->theme = ThemePalette::NorthernLights;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_THEME_GOLDEN:
        cfg_->theme = ThemePalette::GoldenHoliday;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_BRUSH_SWEEP:
        cfg_->brushMode = BrushToolMode::SweepAndPile;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_BRUSH_CLEAR:
        cfg_->brushMode = BrushToolMode::ClearSnow;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_BRUSH_PILE:
        cfg_->brushMode = BrushToolMode::PileUp;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_CURSOR_INTERACTION:
        cfg_->cursorInteraction = !cfg_->cursorInteraction;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_INTERACTIVE_MODE:
        if (callbacks_.onToggleInteractive) {
            callbacks_.onToggleInteractive();
        } else {
            cfg_->interactiveOverlayMode = !cfg_->interactiveOverlayMode;
            if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        }
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_GARLANDS:
        cfg_->enableGarlands = !cfg_->enableGarlands;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_WIN_GARLANDS:
        cfg_->enableWindowGarlands = !cfg_->enableWindowGarlands;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_FROST_CORNERS:
        cfg_->enableFrostCorners = !cfg_->enableFrostCorners;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_SANTA:
        cfg_->enableSantaSleigh = !cfg_->enableSantaSleigh;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_WIND_GUSTS:
        cfg_->enableWindGusts = !cfg_->enableWindGusts;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_SPARKLES:
        cfg_->enableSparkles = !cfg_->enableSparkles;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_FIREPLACE_SOUND:
        cfg_->enableFireplaceSound = !cfg_->enableFireplaceSound;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_TOGGLE_SLEIGH_BELLS:
        cfg_->enableSleighBells = !cfg_->enableSleighBells;
        if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_RESET_SNOW:
        if (callbacks_.onResetSnow) callbacks_.onResetSnow();
        break;
    case IDM_TOGGLE_PAUSE:
        if (callbacks_.onTogglePause) {
            callbacks_.onTogglePause();
        } else {
            cfg_->paused = !cfg_->paused;
            if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
        }
        syncUiFromConfig();
        saveConfigNow();
        break;
    case IDM_OPEN_SETTINGS:
        showSettingsWindow();
        break;
    case IDM_CHECK_UPDATES:
        if (callbacks_.onCheckUpdates) callbacks_.onCheckUpdates();
        break;
    case IDM_EXIT:
        if (callbacks_.onExit) callbacks_.onExit();
        break;
    default:
        break;
    }
}

void TraySettingsWin32::showSettingsWindow() {
    if (!settingsHwnd_) {
        createSettingsWindow();
    }
    if (!settingsHwnd_) return;

    syncUiFromConfig();
    ShowWindow(settingsHwnd_, SW_SHOWNORMAL);
    SetForegroundWindow(settingsHwnd_);
}

void TraySettingsWin32::setUpdateStatusText(const std::wstring& status, bool busy) {
    if (lblUpdateStatus_) {
        SetWindowTextW(lblUpdateStatus_, status.c_str());
    }
    if (btnCheckUpdates_) {
        EnableWindow(btnCheckUpdates_, busy ? FALSE : TRUE);
    }
}

void TraySettingsWin32::createSettingsWindow() {
    if (settingsHwnd_) return;

    dpi_ = getWindowDpiSafe(mainHwnd_);

    if (!uiFont_) {
        uiFont_ = CreateFontW(
            -s(14), 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE,
            DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS,
            CLEARTYPE_QUALITY, DEFAULT_PITCH | FF_DONTCARE, L"Segoe UI");
    }

    const int clientW = s(560);
    const int clientH = s(606);
    DWORD style = WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX;
    DWORD exStyle = WS_EX_TOPMOST;
    RECT rc = {0, 0, clientW, clientH};
    AdjustWindowRectEx(&rc, style, FALSE, exStyle);

    int winW = rc.right - rc.left;
    int winH = rc.bottom - rc.top;
    RECT wa = {0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN)};
    SystemParametersInfoW(SPI_GETWORKAREA, 0, &wa, 0);
    int waW = std::max(1, static_cast<int>(wa.right - wa.left));
    int waH = std::max(1, static_cast<int>(wa.bottom - wa.top));
    int posX = std::max<int>(wa.left, wa.left + (waW - winW) / 2);
    int posY = std::max<int>(wa.top, wa.top + (waH - winH) / 2);

    settingsHwnd_ = CreateWindowExW(
        exStyle, kSettingsClassName, L"New Year Vibe — Настройки",
        style, posX, posY, winW, winH,
        nullptr, nullptr, hInst_, this);

    if (!settingsHwnd_) return;

    auto setFont = [&](HWND h) {
        if (h && uiFont_) {
            SendMessageW(h, WM_SETFONT, reinterpret_cast<WPARAM>(uiFont_), TRUE);
        }
    };

    auto addSliderRow = [&](int y, const wchar_t* labelText, int tbId,
                            int minVal, int maxVal, int ticFreq,
                            HWND& outTb, HWND& outValLbl) {
        HWND lbl = CreateWindowExW(
            0, L"STATIC", labelText,
            WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
            s(16), s(y), s(210), s(26),
            settingsHwnd_, nullptr, hInst_, nullptr);
        setFont(lbl);

        outTb = CreateWindowExW(
            0, TRACKBAR_CLASSW, L"",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | TBS_HORZ | TBS_AUTOTICKS,
            s(232), s(y), s(236), s(28),
            settingsHwnd_, reinterpret_cast<HMENU>(static_cast<INT_PTR>(tbId)),
            hInst_, nullptr);
        SendMessageW(outTb, TBM_SETRANGEMIN, FALSE, minVal);
        SendMessageW(outTb, TBM_SETRANGEMAX, TRUE, maxVal);
        SendMessageW(outTb, TBM_SETTICFREQ, ticFreq, 0);

        outValLbl = CreateWindowExW(
            0, L"STATIC", L"",
            WS_CHILD | WS_VISIBLE | SS_RIGHT | SS_CENTERIMAGE,
            s(474), s(y), s(70), s(26),
            settingsHwnd_, nullptr, hInst_, nullptr);
        setFont(outValLbl);
    };

    int y = 16;
    const int sliderStep = 34;
    addSliderRow(y, L"Интенсивность снегопада:", ID_TB_INTENSITY, 5, 100, 15, tbIntensity_, lblIntensity_);
    y += sliderStep;
    addSliderRow(y, L"Сила ветра:", ID_TB_WIND, -100, 100, 25, tbWind_, lblWind_);
    y += sliderStep;
    addSliderRow(y, L"Размер снежинок:", ID_TB_FLAKESIZE, 50, 200, 25, tbFlakeSize_, lblFlakeSize_);
    y += sliderStep;
    addSliderRow(y, L"Макс. высота сугроба внизу:", ID_TB_MAXPILE, 30, 240, 30, tbMaxPile_, lblMaxPile_);
    y += sliderStep;
    addSliderRow(y, L"Радиус кисти курсора:", ID_TB_BRUSHRADIUS, 15, 100, 15, tbBrushRadius_, lblBrushRadius_);
    y += sliderStep;
    addSliderRow(y, L"Таймаут защиты от простоя:", ID_TB_IDLETIMEOUT, 10, 300, 30, tbIdleTimeout_, lblIdleTimeout_);
    y += sliderStep;
    addSliderRow(y, L"Морозные узоры (%):", ID_TB_FROST, 0, 100, 20, tbFrostIntensity_, lblFrostIntensity_);
    y += sliderStep;
    addSliderRow(y, L"Громкость звука (%):", ID_TB_SOUND_VOLUME, 0, 100, 20, tbSoundVolume_, lblSoundVolume_);
    y += sliderStep + 6;

    auto addCheckboxAt = [&](int cx, int cy, int cw, const wchar_t* text, int id, HWND& outChk) {
        outChk = CreateWindowExW(
            0, L"BUTTON", text,
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_AUTOCHECKBOX,
            s(cx), s(cy), s(cw), s(22),
            settingsHwnd_, reinterpret_cast<HMENU>(static_cast<INT_PTR>(id)),
            hInst_, nullptr);
        setFont(outChk);
    };

    const int chkStep = 24;
    const int col0X = 16;
    const int col0W = 264;
    const int col1X = 288;
    const int col1W = 258;

    addCheckboxAt(col0X, y, col0W, L"Защита от переполнения при простое", ID_CHK_IDLE_PROTECTION, chkIdleProtection_);
    addCheckboxAt(col1X, y, col1W, L"Взаимодействие курсором", ID_CHK_CURSOR_INTERACTION, chkCursorInteraction_);
    y += chkStep;

    addCheckboxAt(col0X, y, col0W, L"Режим лепки мышкой (Ctrl+Shift+B)", ID_CHK_INTERACTIVE_MODE, chkInteractiveMode_);
    addCheckboxAt(col1X, y, col1W, L"Новогодняя гирлянда сверху", ID_CHK_GARLANDS, chkGarlands_);
    y += chkStep;

    addCheckboxAt(col0X, y, col0W, L"Гирлянда на активном окне", ID_CHK_WIN_GARLANDS, chkWindowGarlands_);
    addCheckboxAt(col1X, y, col1W, L"Морозные узоры по углам", ID_CHK_FROST_CORNERS, chkFrostCorners_);
    y += chkStep;

    addCheckboxAt(col0X, y, col0W, L"Пролёт Санты с оленями", ID_CHK_SANTA, chkSanta_);
    addCheckboxAt(col1X, y, col1W, L"Порывы ветра", ID_CHK_WIND_GUSTS, chkWindGusts_);
    y += chkStep;

    addCheckboxAt(col0X, y, col0W, L"Блеск снежинок", ID_CHK_SPARKLES, chkSparkles_);
    addCheckboxAt(col1X, y, col1W, L"Треск камина (фоновый звук)", ID_CHK_FIREPLACE_SOUND, chkFireplaceSound_);
    y += chkStep;

    addCheckboxAt(col0X, y, col0W, L"Звон бубенчиков Санты", ID_CHK_SLEIGH_BELLS, chkSleighBells_);
    y += chkStep + 10;

    HWND lblTheme = CreateWindowExW(
        0, L"STATIC", L"Тема оформления:",
        WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
        s(16), s(y), s(210), s(26),
        settingsHwnd_, nullptr, hInst_, nullptr);
    setFont(lblTheme);

    cmbTheme_ = CreateWindowExW(
        0, L"COMBOBOX", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
        s(232), s(y), s(312), s(140),
        settingsHwnd_, reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_CMB_THEME)),
        hInst_, nullptr);
    setFont(cmbTheme_);
    SendMessageW(cmbTheme_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(L"Классическая зима"));
    SendMessageW(cmbTheme_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(L"Северное сияние"));
    SendMessageW(cmbTheme_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(L"Золотой праздник"));

    y += 32;
    HWND lblHotkey = CreateWindowExW(
        0, L"STATIC", L"Горячая клавиша сброса:",
        WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
        s(16), s(y), s(210), s(26),
        settingsHwnd_, nullptr, hInst_, nullptr);
    setFont(lblHotkey);

    cmbDeleteHotkey_ = CreateWindowExW(
        0, L"COMBOBOX", L"",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | CBS_DROPDOWNLIST | WS_VSCROLL,
        s(232), s(y), s(312), s(120),
        settingsHwnd_, reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_CMB_DELETE_HOTKEY)),
        hInst_, nullptr);
    setFont(cmbDeleteHotkey_);
    SendMessageW(cmbDeleteHotkey_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(L"Ctrl + Shift + Delete"));
    SendMessageW(cmbDeleteHotkey_, CB_ADDSTRING, 0, reinterpret_cast<LPARAM>(L"Alt + Delete"));

    y += 40;
    btnResetNow_ = CreateWindowExW(
        0, L"BUTTON", L"Сбросить снег сейчас",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
        s(16), s(y), s(225), s(34),
        settingsHwnd_, reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_BTN_RESET_NOW)),
        hInst_, nullptr);
    setFont(btnResetNow_);

    btnSaveClose_ = CreateWindowExW(
        0, L"BUTTON", L"Сохранить и закрыть",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_DEFPUSHBUTTON,
        s(319), s(y), s(225), s(34),
        settingsHwnd_, reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_BTN_SAVE_CLOSE)),
        hInst_, nullptr);
    setFont(btnSaveClose_);

    y += 42;
    lblUpdateStatus_ = CreateWindowExW(
        0, L"STATIC",
        (std::wstring(L"Версия: v") + nyv::Win32Updater::kCurrentVersionName).c_str(),
        WS_CHILD | WS_VISIBLE | SS_LEFT | SS_CENTERIMAGE,
        s(16), s(y), s(300), s(28),
        settingsHwnd_, nullptr, hInst_, nullptr);
    setFont(lblUpdateStatus_);

    btnCheckUpdates_ = CreateWindowExW(
        0, L"BUTTON", L"Проверить обновления",
        WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
        s(319), s(y), s(225), s(28),
        settingsHwnd_, reinterpret_cast<HMENU>(static_cast<INT_PTR>(ID_BTN_CHECK_UPDATES)),
        hInst_, nullptr);
    setFont(btnCheckUpdates_);

    syncUiFromConfig();
}

void TraySettingsWin32::syncUiFromConfig() {
    if (!settingsHwnd_ || !cfg_) return;
    updatingUi_ = true;

    int intensityPct = std::clamp(static_cast<int>(std::lround(cfg_->intensity * 100.0f)), 5, 100);
    int windPct = std::clamp(static_cast<int>(std::lround(cfg_->windStrength * 100.0f)), -100, 100);
    int flakePct = std::clamp(static_cast<int>(std::lround(cfg_->flakeSize * 100.0f)), 50, 200);
    int maxPile = std::clamp(cfg_->maxBottomPilePx, 30, 240);
    int brushRad = std::clamp(cfg_->brushRadiusPx, 15, 100);
    int idleSec = std::clamp(cfg_->idleTimeoutSec, 10, 300);
    int frostPct = std::clamp(static_cast<int>(std::lround(cfg_->frostIntensity * 100.0f)), 0, 100);
    int soundVol = std::clamp(cfg_->soundVolume, 0, 100);

    SendMessageW(tbIntensity_, TBM_SETPOS, TRUE, intensityPct);
    SendMessageW(tbWind_, TBM_SETPOS, TRUE, windPct);
    SendMessageW(tbFlakeSize_, TBM_SETPOS, TRUE, flakePct);
    SendMessageW(tbMaxPile_, TBM_SETPOS, TRUE, maxPile);
    SendMessageW(tbBrushRadius_, TBM_SETPOS, TRUE, brushRad);
    SendMessageW(tbIdleTimeout_, TBM_SETPOS, TRUE, idleSec);
    SendMessageW(tbFrostIntensity_, TBM_SETPOS, TRUE, frostPct);
    SendMessageW(tbSoundVolume_, TBM_SETPOS, TRUE, soundVol);

    SendMessageW(chkIdleProtection_, BM_SETCHECK, cfg_->idleProtection ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkCursorInteraction_, BM_SETCHECK, cfg_->cursorInteraction ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkInteractiveMode_, BM_SETCHECK, cfg_->interactiveOverlayMode ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkGarlands_, BM_SETCHECK, cfg_->enableGarlands ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkWindowGarlands_, BM_SETCHECK, cfg_->enableWindowGarlands ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkSanta_, BM_SETCHECK, cfg_->enableSantaSleigh ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkWindGusts_, BM_SETCHECK, cfg_->enableWindGusts ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkSparkles_, BM_SETCHECK, cfg_->enableSparkles ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkFrostCorners_, BM_SETCHECK, cfg_->enableFrostCorners ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkFireplaceSound_, BM_SETCHECK, cfg_->enableFireplaceSound ? BST_CHECKED : BST_UNCHECKED, 0);
    SendMessageW(chkSleighBells_, BM_SETCHECK, cfg_->enableSleighBells ? BST_CHECKED : BST_UNCHECKED, 0);

    int themeIdx = std::clamp(static_cast<int>(cfg_->theme), 0, 2);
    SendMessageW(cmbTheme_, CB_SETCURSEL, themeIdx, 0);

    int hotkeyIdx = (cfg_->deleteHotkey == DeleteHotkeyMode::AltDelete) ? 1 : 0;
    SendMessageW(cmbDeleteHotkey_, CB_SETCURSEL, hotkeyIdx, 0);

    updateValueLabels();
    updatingUi_ = false;
}

void TraySettingsWin32::updateValueLabels() {
    if (!cfg_) return;
    wchar_t buf[64];

    int intensityPct = static_cast<int>(SendMessageW(tbIntensity_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, L"%d%%", intensityPct);
    SetWindowTextW(lblIntensity_, buf);

    int windPct = static_cast<int>(SendMessageW(tbWind_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, windPct > 0 ? L"+%d%%" : L"%d%%", windPct);
    SetWindowTextW(lblWind_, buf);

    int flakePct = static_cast<int>(SendMessageW(tbFlakeSize_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, L"%d%%", flakePct);
    SetWindowTextW(lblFlakeSize_, buf);

    int maxPile = static_cast<int>(SendMessageW(tbMaxPile_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, L"%d px", maxPile);
    SetWindowTextW(lblMaxPile_, buf);

    int brushRad = static_cast<int>(SendMessageW(tbBrushRadius_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, L"%d px", brushRad);
    SetWindowTextW(lblBrushRadius_, buf);

    int idleSec = static_cast<int>(SendMessageW(tbIdleTimeout_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, L"%d сек", idleSec);
    SetWindowTextW(lblIdleTimeout_, buf);

    int frostPct = static_cast<int>(SendMessageW(tbFrostIntensity_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, L"%d%%", frostPct);
    SetWindowTextW(lblFrostIntensity_, buf);

    int soundVol = static_cast<int>(SendMessageW(tbSoundVolume_, TBM_GETPOS, 0, 0));
    swprintf(buf, 64, L"%d%%", soundVol);
    SetWindowTextW(lblSoundVolume_, buf);
}

void TraySettingsWin32::applyTrackbarsToConfig() {
    if (!cfg_ || updatingUi_) return;
    cfg_->intensity = static_cast<float>(SendMessageW(tbIntensity_, TBM_GETPOS, 0, 0)) / 100.0f;
    cfg_->windStrength = static_cast<float>(SendMessageW(tbWind_, TBM_GETPOS, 0, 0)) / 100.0f;
    cfg_->flakeSize = static_cast<float>(SendMessageW(tbFlakeSize_, TBM_GETPOS, 0, 0)) / 100.0f;
    cfg_->maxBottomPilePx = static_cast<int>(SendMessageW(tbMaxPile_, TBM_GETPOS, 0, 0));
    cfg_->brushRadiusPx = static_cast<int>(SendMessageW(tbBrushRadius_, TBM_GETPOS, 0, 0));
    cfg_->idleTimeoutSec = static_cast<int>(SendMessageW(tbIdleTimeout_, TBM_GETPOS, 0, 0));
    cfg_->frostIntensity = static_cast<float>(SendMessageW(tbFrostIntensity_, TBM_GETPOS, 0, 0)) / 100.0f;
    cfg_->soundVolume = static_cast<int>(SendMessageW(tbSoundVolume_, TBM_GETPOS, 0, 0));
    updateValueLabels();
    if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
}

void TraySettingsWin32::applyCheckboxesToConfig() {
    if (!cfg_ || updatingUi_) return;
    cfg_->idleProtection = (SendMessageW(chkIdleProtection_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->cursorInteraction = (SendMessageW(chkCursorInteraction_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    bool newInteractive = (SendMessageW(chkInteractiveMode_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    bool interactiveChanged = (newInteractive != cfg_->interactiveOverlayMode);
    cfg_->interactiveOverlayMode = newInteractive;
    cfg_->enableGarlands = (SendMessageW(chkGarlands_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->enableWindowGarlands = (SendMessageW(chkWindowGarlands_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->enableSantaSleigh = (SendMessageW(chkSanta_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->enableWindGusts = (SendMessageW(chkWindGusts_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->enableSparkles = (SendMessageW(chkSparkles_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->enableFrostCorners = (SendMessageW(chkFrostCorners_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->enableFireplaceSound = (SendMessageW(chkFireplaceSound_, BM_GETCHECK, 0, 0) == BST_CHECKED);
    cfg_->enableSleighBells = (SendMessageW(chkSleighBells_, BM_GETCHECK, 0, 0) == BST_CHECKED);

    if (interactiveChanged && callbacks_.onToggleInteractive) {
        // Flip back and let callback toggle consistently (with toast & overlay WS_EX_TRANSPARENT)
        cfg_->interactiveOverlayMode = !newInteractive;
        callbacks_.onToggleInteractive();
    } else if (callbacks_.onConfigChanged) {
        callbacks_.onConfigChanged();
    }
    saveConfigNow();
}

void TraySettingsWin32::saveConfigNow() {
    if (cfg_ && !configPath_.empty()) {
        saveConfigToIni(configPath_, *cfg_);
    }
}

LRESULT CALLBACK TraySettingsWin32::SettingsWndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    TraySettingsWin32* self = nullptr;
    if (msg == WM_NCCREATE) {
        auto* cs = reinterpret_cast<CREATESTRUCTW*>(lParam);
        self = reinterpret_cast<TraySettingsWin32*>(cs->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
    } else {
        self = reinterpret_cast<TraySettingsWin32*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    }
    if (self) {
        return self->handleSettingsMsg(hwnd, msg, wParam, lParam);
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

LRESULT TraySettingsWin32::handleSettingsMsg(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
    case WM_CTLCOLORSTATIC: {
        HDC hdc = reinterpret_cast<HDC>(wParam);
        SetBkMode(hdc, TRANSPARENT);
        return reinterpret_cast<LRESULT>(GetSysColorBrush(COLOR_BTNFACE));
    }
    case WM_HSCROLL: {
        applyTrackbarsToConfig();
        UINT scrollCode = LOWORD(wParam);
        if (scrollCode == TB_ENDTRACK || scrollCode == TB_THUMBPOSITION) {
            saveConfigNow();
        }
        return 0;
    }
    case WM_COMMAND: {
        int id = LOWORD(wParam);
        int code = HIWORD(wParam);
        if (id >= ID_CHK_IDLE_PROTECTION && id <= ID_CHK_SLEIGH_BELLS && code == BN_CLICKED) {
            applyCheckboxesToConfig();
            return 0;
        }
        if (id == ID_CMB_THEME && code == CBN_SELCHANGE && !updatingUi_ && cfg_) {
            int sel = static_cast<int>(SendMessageW(cmbTheme_, CB_GETCURSEL, 0, 0));
            sel = std::clamp(sel, 0, 2);
            cfg_->theme = static_cast<ThemePalette>(sel);
            if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
            saveConfigNow();
            return 0;
        }
        if (id == ID_CMB_DELETE_HOTKEY && code == CBN_SELCHANGE && !updatingUi_ && cfg_) {
            int sel = static_cast<int>(SendMessageW(cmbDeleteHotkey_, CB_GETCURSEL, 0, 0));
            cfg_->deleteHotkey = (sel == 1) ? DeleteHotkeyMode::AltDelete : DeleteHotkeyMode::CtrlShiftDelete;
            if (callbacks_.onConfigChanged) callbacks_.onConfigChanged();
            saveConfigNow();
            return 0;
        }
        if (id == ID_BTN_RESET_NOW && code == BN_CLICKED) {
            if (callbacks_.onResetSnow) callbacks_.onResetSnow();
            return 0;
        }
        if (id == ID_BTN_SAVE_CLOSE && code == BN_CLICKED) {
            saveConfigNow();
            ShowWindow(hwnd, SW_HIDE);
            return 0;
        }
        if (id == ID_BTN_CHECK_UPDATES && code == BN_CLICKED) {
            if (callbacks_.onCheckUpdates) callbacks_.onCheckUpdates();
            return 0;
        }
        break;
    }
    case WM_CLOSE:
        saveConfigNow();
        ShowWindow(hwnd, SW_HIDE);
        return 0;
    default:
        break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

} // namespace nyv
