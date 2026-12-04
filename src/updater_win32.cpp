#include "updater_win32.hpp"

#include <bcrypt.h>
#include <shlobj.h>
#include <winhttp.h>

#include <algorithm>
#include <cstdio>
#include <vector>

#ifndef WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY
#define WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY 4
#endif

namespace nyv {

namespace {

constexpr wchar_t kManifestHost[] = L"raw.githubusercontent.com";
constexpr wchar_t kManifestPath[] = L"/AlexanderStarchenko/New-Year-Vibe/main/version.json";

std::wstring utf8ToWide(const std::string& s) {
    if (s.empty()) return {};
    int len = MultiByteToWideChar(CP_UTF8, 0, s.c_str(), static_cast<int>(s.size()), nullptr, 0);
    if (len <= 0) return {};
    std::wstring out(static_cast<size_t>(len), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, s.c_str(), static_cast<int>(s.size()), out.data(), len);
    return out;
}

HINTERNET openWinHttpSession() {
    HINTERNET hSession = WinHttpOpen(
        L"NewYearVibe-Updater/1.1.0",
        WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
        WINHTTP_NO_PROXY_NAME,
        WINHTTP_NO_PROXY_BYPASS,
        0);
    if (!hSession) {
        hSession = WinHttpOpen(
            L"NewYearVibe-Updater/1.1.0",
            WINHTTP_ACCESS_TYPE_DEFAULT_PROXY,
            WINHTTP_NO_PROXY_NAME,
            WINHTTP_NO_PROXY_BYPASS,
            0);
    }
    if (hSession) {
        WinHttpSetTimeouts(hSession, 10000, 10000, 15000, 20000);
    }
    return hSession;
}

bool httpGetBytes(const std::wstring& host, INTERNET_PORT port, const std::wstring& path, bool useTls,
                  std::vector<unsigned char>& outData, DWORD& outStatus, std::atomic<bool>& cancelFlag) {
    outData.clear();
    outStatus = 0;

    HINTERNET hSession = openWinHttpSession();
    if (!hSession) return false;

    HINTERNET hConnect = WinHttpConnect(hSession, host.c_str(), port, 0);
    if (!hConnect) {
        WinHttpCloseHandle(hSession);
        return false;
    }

    DWORD flags = useTls ? WINHTTP_FLAG_SECURE : 0;
    HINTERNET hRequest = WinHttpOpenRequest(
        hConnect, L"GET", path.c_str(), nullptr,
        WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
    if (!hRequest) {
        WinHttpCloseHandle(hConnect);
        WinHttpCloseHandle(hSession);
        return false;
    }

    DWORD redirectPolicy = WINHTTP_OPTION_REDIRECT_POLICY_ALWAYS;
    WinHttpSetOption(hRequest, WINHTTP_OPTION_REDIRECT_POLICY, &redirectPolicy, sizeof(redirectPolicy));

    bool ok = false;
    if (WinHttpSendRequest(hRequest, L"Cache-Control: no-cache\r\n", -1L,
                           WINHTTP_NO_REQUEST_DATA, 0, 0, 0) &&
        WinHttpReceiveResponse(hRequest, nullptr)) {
        DWORD statusSize = sizeof(outStatus);
        WinHttpQueryHeaders(hRequest,
                            WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                            WINHTTP_HEADER_NAME_BY_INDEX,
                            &outStatus, &statusSize, WINHTTP_NO_HEADER_INDEX);

        if (outStatus >= 200 && outStatus < 300) {
            constexpr size_t kMaxBytes = 64u * 1024u * 1024u;
            ok = true;
            DWORD avail = 0;
            while (!cancelFlag.load()) {
                if (!WinHttpQueryDataAvailable(hRequest, &avail)) {
                    ok = false;
                    break;
                }
                if (avail == 0) {
                    break;
                }
                if (outData.size() + avail > kMaxBytes) {
                    ok = false;
                    break;
                }
                std::vector<unsigned char> chunk(avail);
                DWORD readBytes = 0;
                if (!WinHttpReadData(hRequest, chunk.data(), avail, &readBytes)) {
                    ok = false;
                    break;
                }
                if (readBytes == 0) {
                    break;
                }
                outData.insert(outData.end(), chunk.begin(), chunk.begin() + readBytes);
            }
            if (cancelFlag.load()) ok = false;
        }
    }

    WinHttpCloseHandle(hRequest);
    WinHttpCloseHandle(hConnect);
    WinHttpCloseHandle(hSession);
    return ok;
}

bool httpGetUrl(const std::string& urlUtf8, std::vector<unsigned char>& outData,
                DWORD& outStatus, std::atomic<bool>& cancelFlag) {
    std::wstring wurl = utf8ToWide(urlUtf8);
    if (wurl.empty()) return false;

    URL_COMPONENTSW uc{};
    uc.dwStructSize = sizeof(uc);
    wchar_t hostBuf[256] = {};
    wchar_t pathBuf[2048] = {};
    wchar_t extraBuf[1024] = {};
    uc.lpszHostName = hostBuf;
    uc.dwHostNameLength = static_cast<DWORD>(std::size(hostBuf));
    uc.lpszUrlPath = pathBuf;
    uc.dwUrlPathLength = static_cast<DWORD>(std::size(pathBuf));
    uc.lpszExtraInfo = extraBuf;
    uc.dwExtraInfoLength = static_cast<DWORD>(std::size(extraBuf));

    if (!WinHttpCrackUrl(wurl.c_str(), 0, 0, &uc)) {
        return false;
    }
    std::wstring fullPath = pathBuf;
    if (uc.dwExtraInfoLength > 0 && extraBuf[0] != L'\0') {
        fullPath += extraBuf;
    }
    const bool useTls = (uc.nScheme == INTERNET_SCHEME_HTTPS);
    return httpGetBytes(hostBuf, uc.nPort, fullPath, useTls, outData, outStatus, cancelFlag);
}

std::string computeSha256Hex(const std::vector<unsigned char>& data) {
    BCRYPT_ALG_HANDLE hAlg = nullptr;
    BCRYPT_HASH_HANDLE hHash = nullptr;
    if (BCryptOpenAlgorithmProvider(&hAlg, BCRYPT_SHA256_ALGORITHM, nullptr, 0) != 0) {
        return {};
    }

    DWORD hashObjLen = 0;
    DWORD cbData = 0;
    if (BCryptGetProperty(hAlg, BCRYPT_OBJECT_LENGTH,
                          reinterpret_cast<PUCHAR>(&hashObjLen), sizeof(DWORD), &cbData, 0) != 0) {
        BCryptCloseAlgorithmProvider(hAlg, 0);
        return {};
    }

    std::vector<unsigned char> hashObj(hashObjLen);
    std::vector<unsigned char> digest(32);
    std::string hex;

    if (BCryptCreateHash(hAlg, &hHash, hashObj.data(), hashObjLen, nullptr, 0, 0) == 0) {
        if (!data.empty()) {
            BCryptHashData(hHash, const_cast<PUCHAR>(data.data()),
                           static_cast<ULONG>(data.size()), 0);
        }
        if (BCryptFinishHash(hHash, digest.data(), static_cast<ULONG>(digest.size()), 0) == 0) {
            static constexpr char kHex[] = "0123456789abcdef";
            hex.reserve(64);
            for (unsigned char b : digest) {
                hex.push_back(kHex[(b >> 4) & 0xF]);
                hex.push_back(kHex[b & 0xF]);
            }
        }
        BCryptDestroyHash(hHash);
    }

    BCryptCloseAlgorithmProvider(hAlg, 0);
    return hex;
}

std::wstring getCurrentExePath() {
    wchar_t buf[MAX_PATH] = {};
    DWORD len = GetModuleFileNameW(nullptr, buf, MAX_PATH);
    return (len > 0) ? std::wstring(buf, len) : L"NewYearVibe.exe";
}

std::wstring getBackupDir() {
    wchar_t appData[MAX_PATH] = {};
    if (SUCCEEDED(SHGetFolderPathW(nullptr, CSIDL_APPDATA, nullptr, SHGFP_TYPE_CURRENT, appData))) {
        std::wstring base = std::wstring(appData) + L"\\NewYearVibe";
        CreateDirectoryW(base.c_str(), nullptr);
        std::wstring dir = base + L"\\backups";
        CreateDirectoryW(dir.c_str(), nullptr);
        return dir;
    }
    return L".";
}

bool writeBytesToFile(const std::wstring& path, const std::vector<unsigned char>& bytes) {
    HANDLE hFile = CreateFileW(path.c_str(), GENERIC_WRITE, 0, nullptr,
                               CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, nullptr);
    if (hFile == INVALID_HANDLE_VALUE) return false;

    size_t offset = 0;
    bool ok = true;
    while (offset < bytes.size()) {
        DWORD chunk = static_cast<DWORD>(std::min<size_t>(bytes.size() - offset, 1u << 20));
        DWORD written = 0;
        if (!WriteFile(hFile, bytes.data() + offset, chunk, &written, nullptr) || written == 0) {
            ok = false;
            break;
        }
        offset += written;
    }
    CloseHandle(hFile);
    return ok;
}

} // namespace

Win32Updater::~Win32Updater() {
    shutdown();
}

void Win32Updater::joinWorker() {
    if (worker_.joinable()) {
        worker_.join();
    }
}

void Win32Updater::shutdown() {
    cancel_.store(true);
    joinWorker();
    busy_.store(false);
}

void Win32Updater::startCheckAsync(HWND notifyHwnd) {
    if (busy_.load()) return;
    joinWorker();
    cancel_.store(false);
    busy_.store(true);

    worker_ = std::thread([this, notifyHwnd]() {
        CheckResult res;
        std::vector<unsigned char> data;
        DWORD status = 0;
        if (!httpGetBytes(kManifestHost, INTERNET_DEFAULT_HTTPS_PORT, kManifestPath, true,
                          data, status, cancel_)) {
            res.ok = false;
            res.message = (status > 0)
                ? (L"Сервер вернул код " + std::to_wstring(status))
                : L"Не удалось подключиться к GitHub для проверки обновлений.";
        } else {
            std::string json(data.begin(), data.end());
            WindowsManifest mf;
            if (!parseWindowsManifest(json, mf)) {
                res.ok = false;
                res.message = L"Не удалось разобрать информацию о версии.";
            } else {
                res.ok = true;
                res.manifest = mf;
                res.updateAvailable = isNewerVersion(mf.latest.versionCode, kCurrentVersionCode);
                if (res.updateAvailable) {
                    std::wstring ver = utf8ToWide(mf.latest.versionName);
                    std::wstring notes = utf8ToWide(mf.latest.changelog);
                    res.message = L"Доступна новая версия v" + ver + L"!";
                    if (!notes.empty()) {
                        res.message += L"\n" + notes;
                    }
                } else {
                    res.message = L"У вас установлена актуальная версия v" + std::wstring(kCurrentVersionName) + L".";
                }
            }
        }

        {
            std::lock_guard<std::mutex> lk(mutex_);
            lastCheck_ = std::move(res);
        }
        busy_.store(false);
        if (!cancel_.load() && notifyHwnd && IsWindow(notifyHwnd)) {
            PostMessageW(notifyHwnd, kMsgUpdateCheckDone, 0, 0);
        }
    });
}

void Win32Updater::startDownloadAsync(HWND notifyHwnd, const WindowsReleaseEntry& entry) {
    if (busy_.load()) return;
    joinWorker();
    cancel_.store(false);
    busy_.store(true);

    worker_ = std::thread([this, notifyHwnd, entry]() {
        DownloadResult res;
        std::vector<unsigned char> exeBytes;
        DWORD status = 0;

        if (!httpGetUrl(entry.exeUrl, exeBytes, status, cancel_) || exeBytes.size() < 65536) {
            res.ok = false;
            res.message = (status > 0)
                ? (L"Ошибка загрузки обновления (HTTP " + std::to_wstring(status) + L").")
                : L"Не удалось скачать новую версию NewYearVibe.exe.";
        } else {
            std::string actualSha = computeSha256Hex(exeBytes);
            if (!verifySha256Hex(actualSha, entry.sha256)) {
                res.ok = false;
                res.message = L"Ошибка проверки контрольной суммы SHA-256.";
            } else {
                // Save backup of current exe into %APPDATA%\NewYearVibe\backups
                std::wstring currentExe = getCurrentExePath();
                std::wstring backupDir = getBackupDir();
                std::wstring backupPath = backupDir + L"\\NewYearVibe-v" +
                    std::wstring(kCurrentVersionName) + L"-backup.exe";
                if (CopyFileW(currentExe.c_str(), backupPath.c_str(), FALSE)) {
                    res.backupExePath = backupPath;
                }

                wchar_t tempDir[MAX_PATH] = {};
                GetTempPathW(MAX_PATH, tempDir);
                std::wstring stagedPath = std::wstring(tempDir) + L"NewYearVibe_update.exe";
                if (!writeBytesToFile(stagedPath, exeBytes)) {
                    res.ok = false;
                    res.message = L"Не удалось сохранить файл обновления во временную папку.";
                } else {
                    res.ok = true;
                    res.stagedExePath = stagedPath;
                    res.message = L"Обновление скачано и проверено (SHA-256 OK).";
                }
            }
        }

        {
            std::lock_guard<std::mutex> lk(mutex_);
            lastDownload_ = std::move(res);
        }
        busy_.store(false);
        if (!cancel_.load() && notifyHwnd && IsWindow(notifyHwnd)) {
            PostMessageW(notifyHwnd, kMsgUpdateDownloadDone, 0, 0);
        }
    });
}

Win32Updater::CheckResult Win32Updater::takeLastCheckResult() {
    std::lock_guard<std::mutex> lk(mutex_);
    return lastCheck_;
}

Win32Updater::DownloadResult Win32Updater::takeLastDownloadResult() {
    std::lock_guard<std::mutex> lk(mutex_);
    return lastDownload_;
}

bool Win32Updater::applyStagedUpdateAndRestart(const std::wstring& stagedExePath, std::wstring& outError) {
    if (stagedExePath.empty()) {
        outError = L"Файл обновления не найден.";
        return false;
    }

    std::wstring targetExe = getCurrentExePath();
    wchar_t tempDir[MAX_PATH] = {};
    if (GetTempPathW(MAX_PATH, tempDir) == 0) {
        outError = L"Не удалось получить временную папку.";
        return false;
    }

    std::wstring batPath = std::wstring(tempDir) + L"nyv_apply_update.cmd";
    // Build a UTF-8/ASCII-safe cmd script; chcp 65001 supports Cyrillic user paths cleanly
    std::string stagedUtf8;
    std::string targetUtf8;
    auto toUtf8 = [](const std::wstring& w) {
        if (w.empty()) return std::string();
        int n = WideCharToMultiByte(CP_UTF8, 0, w.c_str(), static_cast<int>(w.size()), nullptr, 0, nullptr, nullptr);
        std::string r(static_cast<size_t>(n), '\0');
        WideCharToMultiByte(CP_UTF8, 0, w.c_str(), static_cast<int>(w.size()), r.data(), n, nullptr, nullptr);
        return r;
    };
    auto escapePercent = [](const std::string& s) {
        std::string out;
        out.reserve(s.size() + 8);
        for (char c : s) {
            if (c == '%') out += "%%";
            else out += c;
        }
        return out;
    };
    stagedUtf8 = escapePercent(toUtf8(stagedExePath));
    targetUtf8 = escapePercent(toUtf8(targetExe));

    std::string cmdText =
        "@echo off\r\n"
        "chcp 65001 >nul\r\n"
        "set \"SRC=" + stagedUtf8 + "\"\r\n"
        "set \"DST=" + targetUtf8 + "\"\r\n"
        "for /L %%i in (1,1,10) do (\r\n"
        "  ping 127.0.0.1 -n 2 >nul\r\n"
        "  move /y \"%SRC%\" \"%DST%\" >nul 2>&1\r\n"
        "  if not errorlevel 1 goto :run_new\r\n"
        ")\r\n"
        ":run_new\r\n"
        "start \"\" \"%DST%\"\r\n"
        "del \"%~f0\" >nul 2>&1\r\n";

    std::vector<unsigned char> cmdBytes(cmdText.begin(), cmdText.end());
    if (!writeBytesToFile(batPath, cmdBytes)) {
        outError = L"Не удалось создать скрипт обновления.";
        return false;
    }

    std::wstring cmdLine = L"cmd.exe /c \"" + batPath + L"\"";
    STARTUPINFOW si{};
    si.cb = sizeof(si);
    si.dwFlags = STARTF_USESHOWWINDOW;
    si.wShowWindow = SW_HIDE;
    PROCESS_INFORMATION pi{};

    std::vector<wchar_t> mutCmd(cmdLine.begin(), cmdLine.end());
    mutCmd.push_back(L'\0');

    if (!CreateProcessW(nullptr, mutCmd.data(), nullptr, nullptr, FALSE,
                        CREATE_NO_WINDOW | DETACHED_PROCESS, nullptr, nullptr, &si, &pi)) {
        outError = L"Не удалось запустить установщик обновления.";
        return false;
    }
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return true;
}

} // namespace nyv
