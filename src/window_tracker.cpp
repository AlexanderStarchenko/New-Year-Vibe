#include "window_tracker.hpp"

#include <algorithm>
#include <cstdlib>
#include <unordered_set>
#include <utility>

namespace nyv {

namespace {

bool isValidWindowSize(const WindowRect& w) {
    return (w.right - w.left) >= 80 && (w.bottom - w.top) >= 30;
}

} // namespace

void WindowTracker::reset() {
    prevWindows_.clear();
}

std::vector<WindowDelta> WindowTracker::update(
    const std::vector<WindowRect>& currentWindows,
    int /*screenWidth*/,
    int /*screenHeight*/) {
    std::vector<WindowDelta> deltas;
    std::unordered_map<uint64_t, WindowRect> nextWindows;
    nextWindows.reserve(currentWindows.size());

    for (const auto& w : currentWindows) {
        if (!isValidWindowSize(w)) {
            continue;
        }
        // Keep the first occurrence if duplicate IDs appear
        if (nextWindows.find(w.id) != nextWindows.end()) {
            continue;
        }
        nextWindows[w.id] = w;

        auto it = prevWindows_.find(w.id);
        if (it != prevWindows_.end()) {
            const WindowRect& old = it->second;
            int dx = w.left - old.left;
            int dy = w.top - old.top;
            int dRight = w.right - old.right;
            bool significant = (std::abs(dx) >= 3 || std::abs(dy) >= 3 || std::abs(dRight) >= 6);
            if (dx != 0 || dy != 0 || significant) {
                WindowDelta delta;
                delta.id = w.id;
                delta.dx = dx;
                delta.dy = dy;
                delta.movedSignificantly = significant;
                delta.disappeared = false;
                delta.oldLeft = old.left;
                delta.oldTop = old.top;
                delta.oldRight = old.right;
                deltas.push_back(delta);
            }
        }
    }

    for (const auto& kv : prevWindows_) {
        if (nextWindows.find(kv.first) == nextWindows.end()) {
            const WindowRect& old = kv.second;
            WindowDelta delta;
            delta.id = old.id;
            delta.dx = 0;
            delta.dy = 0;
            delta.movedSignificantly = false;
            delta.disappeared = true;
            delta.oldLeft = old.left;
            delta.oldTop = old.top;
            delta.oldRight = old.right;
            deltas.push_back(delta);
        }
    }

    prevWindows_ = std::move(nextWindows);
    return deltas;
}

std::vector<VisibleLedgeSegment> WindowTracker::computeVisibleLedges(
    const std::vector<WindowRect>& currentWindows,
    int screenWidth,
    int screenHeight) const {
    std::vector<VisibleLedgeSegment> result;
    if (screenWidth <= 0 || screenHeight <= 0) {
        return result;
    }

    // Filter valid windows and sort by zOrder ascending (lower zOrder = higher / closer to viewer)
    std::vector<WindowRect> sorted;
    sorted.reserve(currentWindows.size());
    for (const auto& w : currentWindows) {
        if (isValidWindowSize(w)) {
            sorted.push_back(w);
        }
    }
    std::stable_sort(sorted.begin(), sorted.end(), [](const WindowRect& a, const WindowRect& b) {
        return a.zOrder < b.zOrder;
    });

    for (size_t i = 0; i < sorted.size(); ++i) {
        const WindowRect& w = sorted[i];

        // Ignore offscreen top edges
        if (w.top <= 2 || w.top >= screenHeight - 20) {
            continue;
        }

        int clippedLeft = std::max(0, w.left);
        int clippedRight = std::min(screenWidth, w.right);
        if (clippedRight - clippedLeft < 12) {
            continue;
        }

        std::vector<std::pair<int, int>> segments;
        segments.emplace_back(clippedLeft, clippedRight);

        // Subtract any higher-Z window that covers (x, w.top)
        for (size_t j = 0; j < i; ++j) {
            const WindowRect& occ = sorted[j];
            if (occ.top <= w.top && occ.bottom > w.top) {
                int occLeft = occ.left;
                int occRight = occ.right;
                if (occRight <= occLeft) {
                    continue;
                }

                std::vector<std::pair<int, int>> nextSegments;
                nextSegments.reserve(segments.size() + 1);
                for (const auto& seg : segments) {
                    if (occRight <= seg.first || occLeft >= seg.second) {
                        // No overlap
                        nextSegments.push_back(seg);
                    } else {
                        if (occLeft > seg.first) {
                            nextSegments.emplace_back(seg.first, occLeft);
                        }
                        if (occRight < seg.second) {
                            nextSegments.emplace_back(occRight, seg.second);
                        }
                    }
                }
                segments = std::move(nextSegments);
                if (segments.empty()) {
                    break;
                }
            }
        }

        for (const auto& seg : segments) {
            if (seg.second - seg.first >= 8) {
                VisibleLedgeSegment ledge;
                ledge.windowId = w.id;
                ledge.left = seg.first;
                ledge.right = seg.second;
                ledge.y = w.top;
                ledge.isForeground = w.isForeground;
                result.push_back(ledge);
            }
        }
    }

    return result;
}

} // namespace nyv
