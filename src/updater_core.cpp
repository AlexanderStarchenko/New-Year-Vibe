#include "updater_core.hpp"

#include <cctype>
#include <cstdlib>

namespace nyv {

namespace {

size_t skipJsonString(const std::string& s, size_t quotePos) {
    size_t i = quotePos + 1;
    while (i < s.size()) {
        if (s[i] == '\\') {
            i += 2;
            continue;
        }
        if (s[i] == '"') {
            return i + 1;
        }
        ++i;
    }
    return s.size();
}

size_t findMatchingDelimiter(const std::string& s, size_t openPos, char openCh, char closeCh) {
    int depth = 0;
    size_t i = openPos;
    while (i < s.size()) {
        if (s[i] == '"') {
            i = skipJsonString(s, i);
            continue;
        }
        if (s[i] == openCh) {
            ++depth;
        } else if (s[i] == closeCh) {
            --depth;
            if (depth == 0) {
                return i;
            }
        }
        ++i;
    }
    return std::string::npos;
}

std::string extractObjectBlock(const std::string& json, const std::string& keyToken) {
    size_t keyPos = json.find(keyToken);
    if (keyPos == std::string::npos) return {};
    size_t braceStart = json.find('{', keyPos + keyToken.size());
    if (braceStart == std::string::npos) return {};
    size_t end = findMatchingDelimiter(json, braceStart, '{', '}');
    if (end == std::string::npos || end <= braceStart) return {};
    return json.substr(braceStart, end - braceStart + 1);
}

std::string extractArrayBlock(const std::string& json, const std::string& keyToken) {
    size_t keyPos = json.find(keyToken);
    if (keyPos == std::string::npos) return {};
    size_t arrStart = json.find('[', keyPos + keyToken.size());
    if (arrStart == std::string::npos) return {};
    size_t end = findMatchingDelimiter(json, arrStart, '[', ']');
    if (end == std::string::npos || end <= arrStart) return {};
    return json.substr(arrStart, end - arrStart + 1);
}

std::vector<std::string> splitTopLevelObjects(const std::string& arrayText) {
    std::vector<std::string> out;
    size_t i = 0;
    while (i < arrayText.size()) {
        if (arrayText[i] == '"') {
            i = skipJsonString(arrayText, i);
            continue;
        }
        if (arrayText[i] == '{') {
            size_t end = findMatchingDelimiter(arrayText, i, '{', '}');
            if (end != std::string::npos && end > i) {
                out.push_back(arrayText.substr(i, end - i + 1));
                i = end + 1;
                continue;
            }
        }
        ++i;
    }
    return out;
}

size_t findJsonKey(const std::string& obj, const std::string& field) {
    size_t i = 0;
    while (i < obj.size()) {
        if (obj[i] == '"') {
            size_t nextIdx = skipJsonString(obj, i);
            size_t j = nextIdx;
            while (j < obj.size() && std::isspace(static_cast<unsigned char>(obj[j]))) ++j;
            if (j < obj.size() && obj[j] == ':') {
                if (nextIdx >= i + 2 && obj.compare(i + 1, nextIdx - i - 2, field) == 0) {
                    return j + 1;
                }
            }
            i = nextIdx;
            continue;
        }
        ++i;
    }
    return std::string::npos;
}

std::string extractStringField(const std::string& obj, const std::string& field) {
    size_t valStart = findJsonKey(obj, field);
    if (valStart == std::string::npos) return {};
    size_t i = valStart;
    while (i < obj.size() && std::isspace(static_cast<unsigned char>(obj[i]))) ++i;
    if (i >= obj.size() || obj[i] != '"') return {};

    std::string out;
    ++i;
    while (i < obj.size()) {
        char c = obj[i];
        if (c == '\\' && i + 1 < obj.size()) {
            char next = obj[i + 1];
            if (next == 'n') out.push_back('\n');
            else if (next == 't') out.push_back('\t');
            else out.push_back(next);
            i += 2;
            continue;
        }
        if (c == '"') break;
        out.push_back(c);
        ++i;
    }
    return out;
}

int extractIntField(const std::string& obj, const std::string& field, int fallback) {
    size_t valStart = findJsonKey(obj, field);
    if (valStart == std::string::npos) return fallback;
    size_t i = valStart;
    while (i < obj.size() && std::isspace(static_cast<unsigned char>(obj[i]))) ++i;
    size_t start = i;
    while (i < obj.size() && (std::isdigit(static_cast<unsigned char>(obj[i])) || obj[i] == '-')) {
        ++i;
    }
    if (i <= start) return fallback;
    return std::atoi(obj.substr(start, i - start).c_str());
}

WindowsReleaseEntry parseEntry(const std::string& obj) {
    WindowsReleaseEntry e;
    e.versionCode = extractIntField(obj, "versionCode", 0);
    e.versionName = extractStringField(obj, "versionName");
    e.date = extractStringField(obj, "date");
    e.exeUrl = extractStringField(obj, "exeUrl");
    e.sha256 = extractStringField(obj, "sha256");
    e.changelog = extractStringField(obj, "changelog");
    return e;
}

std::string trimLower(const std::string& s) {
    size_t a = 0;
    while (a < s.size() && std::isspace(static_cast<unsigned char>(s[a]))) ++a;
    size_t b = s.size();
    while (b > a && std::isspace(static_cast<unsigned char>(s[b - 1]))) --b;
    std::string out;
    out.reserve(b - a);
    for (size_t i = a; i < b; ++i) {
        out.push_back(static_cast<char>(std::tolower(static_cast<unsigned char>(s[i]))));
    }
    return out;
}

} // namespace

bool parseWindowsManifest(const std::string& json, WindowsManifest& out) {
    out = WindowsManifest{};
    if (json.empty()) return false;

    std::string latestObj = extractObjectBlock(json, "\"latest\"");
    if (!latestObj.empty()) {
        out.latest = parseEntry(latestObj);
    }

    std::string versionsArr = extractArrayBlock(json, "\"versions\"");
    if (!versionsArr.empty()) {
        auto objs = splitTopLevelObjects(versionsArr);
        for (const auto& obj : objs) {
            WindowsReleaseEntry entry = parseEntry(obj);
            if (entry.versionCode > 0 && !entry.exeUrl.empty()) {
                out.versions.push_back(entry);
            }
        }
    }

    if (out.latest.versionCode <= 0 && !out.versions.empty()) {
        out.latest = out.versions.front();
    }

    return out.latest.versionCode > 0 && !out.latest.exeUrl.empty();
}

bool isNewerVersion(int remoteCode, int localCode) {
    return remoteCode > localCode;
}

bool verifySha256Hex(const std::string& actualHex, const std::string& expectedHex) {
    std::string exp = trimLower(expectedHex);
    if (exp.empty()) return false;
    std::string act = trimLower(actualHex);
    return !act.empty() && act == exp;
}

} // namespace nyv
