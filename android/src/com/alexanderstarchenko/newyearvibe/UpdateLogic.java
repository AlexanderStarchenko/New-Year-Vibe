package com.alexanderstarchenko.newyearvibe;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

public final class UpdateLogic {
    private UpdateLogic() {
    }

    public static final class ReleaseEntry {
        public int versionCode;
        public String versionName = "";
        public String date = "";
        public String apkUrl = "";
        public String sha256 = "";
        public String changelog = "";
    }

    public static final class ManifestInfo {
        public ReleaseEntry latest;
        public final List<ReleaseEntry> versions = new ArrayList<>();
    }

    public static boolean isNewer(int remoteCode, int localCode) {
        return remoteCode > localCode;
    }

    public static boolean isOlder(int remoteCode, int localCode) {
        return remoteCode < localCode;
    }

    public static String sha256Hex(byte[] data) {
        if (data == null) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(data);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                int v = b & 0xFF;
                if (v < 16) sb.append('0');
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return "";
        }
    }

    public static boolean verifySha256(String actualHex, String expectedHex) {
        if (expectedHex == null || expectedHex.trim().isEmpty()) {
            return false;
        }
        if (actualHex == null) return false;
        return actualHex.trim().equalsIgnoreCase(expectedHex.trim());
    }

    public static ManifestInfo parseManifest(String json) {
        ManifestInfo info = new ManifestInfo();
        if (json == null || json.trim().isEmpty()) {
            return info;
        }

        String latestObj = extractObjectBlock(json, "\"latest\"");
        if (latestObj != null) {
            info.latest = parseReleaseEntry(latestObj);
        }

        String versionsArr = extractArrayBlock(json, "\"versions\"");
        if (versionsArr != null) {
            List<String> items = splitTopLevelObjects(versionsArr);
            for (String obj : items) {
                ReleaseEntry entry = parseReleaseEntry(obj);
                if (entry.versionCode > 0 && !entry.apkUrl.isEmpty()) {
                    info.versions.add(entry);
                }
            }
        }

        if (info.latest == null && !info.versions.isEmpty()) {
            info.latest = info.versions.get(0);
        }
        return info;
    }

    private static ReleaseEntry parseReleaseEntry(String obj) {
        ReleaseEntry e = new ReleaseEntry();
        e.versionCode = extractIntField(obj, "versionCode", 0);
        e.versionName = extractStringField(obj, "versionName");
        e.date = extractStringField(obj, "date");
        e.apkUrl = extractStringField(obj, "apkUrl");
        e.sha256 = extractStringField(obj, "sha256");
        e.changelog = extractStringField(obj, "changelog");
        return e;
    }

    private static String extractObjectBlock(String json, String keyToken) {
        int keyPos = json.indexOf(keyToken);
        if (keyPos < 0) return null;
        int braceStart = json.indexOf('{', keyPos + keyToken.length());
        if (braceStart < 0) return null;
        int end = findMatchingDelimiter(json, braceStart, '{', '}');
        return (end > braceStart) ? json.substring(braceStart, end + 1) : null;
    }

    private static String extractArrayBlock(String json, String keyToken) {
        int keyPos = json.indexOf(keyToken);
        if (keyPos < 0) return null;
        int arrStart = json.indexOf('[', keyPos + keyToken.length());
        if (arrStart < 0) return null;
        int end = findMatchingDelimiter(json, arrStart, '[', ']');
        return (end > arrStart) ? json.substring(arrStart, end + 1) : null;
    }

    private static List<String> splitTopLevelObjects(String arrayText) {
        List<String> list = new ArrayList<>();
        int i = 0;
        int len = arrayText.length();
        while (i < len) {
            char c = arrayText.charAt(i);
            if (c == '"') {
                i = skipJsonString(arrayText, i);
                continue;
            }
            if (c == '{') {
                int end = findMatchingDelimiter(arrayText, i, '{', '}');
                if (end > i) {
                    list.add(arrayText.substring(i, end + 1));
                    i = end + 1;
                    continue;
                }
            }
            i++;
        }
        return list;
    }

    private static int findMatchingDelimiter(String s, int openIdx, char openCh, char closeCh) {
        int depth = 0;
        int i = openIdx;
        int len = s.length();
        while (i < len) {
            char c = s.charAt(i);
            if (c == '"') {
                i = skipJsonString(s, i);
                continue;
            }
            if (c == openCh) {
                depth++;
            } else if (c == closeCh) {
                depth--;
                if (depth == 0) return i;
            }
            i++;
        }
        return -1;
    }

    private static int skipJsonString(String s, int quoteIdx) {
        int i = quoteIdx + 1;
        int len = s.length();
        while (i < len) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == '"') {
                return i + 1;
            }
            i++;
        }
        return len;
    }

    private static int findJsonKey(String obj, String field) {
        int len = obj.length();
        int i = 0;
        while (i < len) {
            char c = obj.charAt(i);
            if (c == '"') {
                int nextIdx = skipJsonString(obj, i);
                int j = nextIdx;
                while (j < len && Character.isWhitespace(obj.charAt(j))) j++;
                if (j < len && obj.charAt(j) == ':') {
                    String inner = obj.substring(i + 1, Math.max(i + 1, nextIdx - 1));
                    if (field.equals(inner)) {
                        return j + 1;
                    }
                }
                i = nextIdx;
                continue;
            }
            i++;
        }
        return -1;
    }

    private static String extractStringField(String obj, String field) {
        int valStart = findJsonKey(obj, field);
        if (valStart < 0) return "";
        int i = valStart;
        while (i < obj.length() && Character.isWhitespace(obj.charAt(i))) i++;
        if (i >= obj.length() || obj.charAt(i) != '"') return "";

        StringBuilder sb = new StringBuilder();
        i++;
        while (i < obj.length()) {
            char c = obj.charAt(i);
            if (c == '\\' && i + 1 < obj.length()) {
                char next = obj.charAt(i + 1);
                if (next == 'n') sb.append('\n');
                else if (next == 't') sb.append('\t');
                else sb.append(next);
                i += 2;
                continue;
            }
            if (c == '"') break;
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static int extractIntField(String obj, String field, int fallback) {
        int valStart = findJsonKey(obj, field);
        if (valStart < 0) return fallback;
        int i = valStart;
        while (i < obj.length() && Character.isWhitespace(obj.charAt(i))) i++;
        int start = i;
        while (i < obj.length() && (Character.isDigit(obj.charAt(i)) || obj.charAt(i) == '-')) i++;
        if (i <= start) return fallback;
        try {
            return Integer.parseInt(obj.substring(start, i));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
