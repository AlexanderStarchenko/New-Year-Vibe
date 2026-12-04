#pragma once

#include <cstdint>
#include <unordered_map>
#include <vector>

namespace nyv {

struct WindowRect {
    uint64_t id = 0;
    int left = 0;
    int top = 0;
    int right = 0;
    int bottom = 0;
    bool isForeground = false;
    int zOrder = 0;
};

struct WindowDelta {
    uint64_t id = 0;
    int dx = 0;
    int dy = 0;
    bool movedSignificantly = false;
    bool disappeared = false;
    int oldLeft = 0;
    int oldTop = 0;
    int oldRight = 0;
};

struct VisibleLedgeSegment {
    uint64_t windowId = 0;
    int left = 0;
    int right = 0;
    int y = 0;
    bool isForeground = false;
};

class WindowTracker {
public:
    std::vector<WindowDelta> update(const std::vector<WindowRect>& currentWindows, int screenWidth, int screenHeight);
    std::vector<VisibleLedgeSegment> computeVisibleLedges(const std::vector<WindowRect>& currentWindows, int screenWidth, int screenHeight) const;

    void reset();

private:
    std::unordered_map<uint64_t, WindowRect> prevWindows_;
};

} // namespace nyv
