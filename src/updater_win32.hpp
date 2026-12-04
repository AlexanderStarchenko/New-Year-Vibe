#pragma once

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>

#include <atomic>
#include <mutex>
#include <string>
#include <thread>

#include "updater_core.hpp"

namespace nyv {

class Win32Updater {
public:
    static constexpr int kCurrentVersionCode = 110;
    static constexpr wchar_t kCurrentVersionName[] = L"1.1.0";
    static constexpr UINT kMsgUpdateCheckDone = WM_APP + 210;
    static constexpr UINT kMsgUpdateDownloadDone = WM_APP + 211;

    struct CheckResult {
        bool ok = false;
        bool updateAvailable = false;
        WindowsManifest manifest;
        std::wstring message;
    };

    struct DownloadResult {
        bool ok = false;
        std::wstring stagedExePath;
        std::wstring backupExePath;
        std::wstring message;
    };

    Win32Updater() = default;
    ~Win32Updater();

    Win32Updater(const Win32Updater&) = delete;
    Win32Updater& operator=(const Win32Updater&) = delete;

    void startCheckAsync(HWND notifyHwnd);
    void startDownloadAsync(HWND notifyHwnd, const WindowsReleaseEntry& entry);
    void shutdown();

    bool isBusy() const { return busy_.load(); }

    CheckResult takeLastCheckResult();
    DownloadResult takeLastDownloadResult();

    // Backs up current running exe, spawns a short batch helper that replaces it with stagedExePath,
    // restarts NewYearVibe.exe, and returns true if helper launched cleanly.
    static bool applyStagedUpdateAndRestart(const std::wstring& stagedExePath, std::wstring& outError);

private:
    void joinWorker();

    std::atomic<bool> busy_{false};
    std::atomic<bool> cancel_{false};
    std::thread worker_;
    std::mutex mutex_;
    CheckResult lastCheck_;
    DownloadResult lastDownload_;
};

} // namespace nyv
