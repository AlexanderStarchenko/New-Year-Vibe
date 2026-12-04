#pragma once

#include <string>
#include <vector>

namespace nyv {

struct WindowsReleaseEntry {
    int versionCode = 0;
    std::string versionName;
    std::string date;
    std::string exeUrl;
    std::string sha256;
    std::string changelog;
};

struct WindowsManifest {
    WindowsReleaseEntry latest;
    std::vector<WindowsReleaseEntry> versions;
};

bool parseWindowsManifest(const std::string& json, WindowsManifest& out);
bool isNewerVersion(int remoteCode, int localCode);
bool verifySha256Hex(const std::string& actualHex, const std::string& expectedHex);

} // namespace nyv
