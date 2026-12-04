#include "overlay_win32.hpp"

#include <objidl.h>
#include <gdiplus.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <vector>

namespace nyv {

namespace {

constexpr wchar_t kOverlayClassName[] = L"NewYearVibeOverlayClass";
constexpr float kPi = 3.14159265358979323846f;

BYTE clampByte(float v) {
    if (v <= 0.0f) return 0;
    if (v >= 255.0f) return 255;
    return static_cast<BYTE>(v + 0.5f);
}

void drawTopGarland(Gdiplus::Graphics& g, int width, float timeSec) {
    if (width <= 0) return;

    const int swags = std::max(3, width / 320);
    const float swagWidth = static_cast<float>(width) / static_cast<float>(swags);

    Gdiplus::Pen wirePen(Gdiplus::Color(200, 22, 58, 34), 2.0f);
    wirePen.SetLineJoin(Gdiplus::LineJoinRound);

    const Gdiplus::Color palette[] = {
        Gdiplus::Color(255, 255, 92, 92),   // ruby red
        Gdiplus::Color(255, 255, 214, 78),  // warm gold
        Gdiplus::Color(255, 90, 228, 138),  // emerald
        Gdiplus::Color(255, 96, 206, 255),  // ice cyan
        Gdiplus::Color(255, 232, 128, 255), // festive magenta
    };
    constexpr int paletteCount = static_cast<int>(sizeof(palette) / sizeof(palette[0]));

    int bulbIdx = 0;
    for (int s = 0; s < swags; ++s) {
        const float x0 = static_cast<float>(s) * swagWidth;
        const float x1 = x0 + swagWidth;
        const float xm = (x0 + x1) * 0.5f;
        const float dipY = 28.0f + ((s % 2 == 0) ? 4.0f : -2.0f);

        Gdiplus::PointF curvePts[5] = {
            {x0, 2.0f},
            {x0 + swagWidth * 0.25f, dipY * 0.68f},
            {xm, dipY},
            {x0 + swagWidth * 0.75f, dipY * 0.68f},
            {x1, 2.0f},
        };
        g.DrawCurve(&wirePen, curvePts, 5, 0.55f);

        const int bulbsPerSwag = std::max(5, static_cast<int>(swagWidth / 44.0f));
        for (int b = 1; b < bulbsPerSwag; ++b) {
            const float t = static_cast<float>(b) / static_cast<float>(bulbsPerSwag);
            const float bx = x0 + t * swagWidth;
            // Parabolic catenary approximation: 4 * t * (1 - t)
            const float by = 2.0f + (dipY - 2.0f) * (4.0f * t * (1.0f - t));

            const float pulse = 0.68f + 0.32f * std::sin(timeSec * 2.5f + static_cast<float>(bulbIdx) * 0.85f);
            const Gdiplus::Color base = palette[bulbIdx % paletteCount];

            // Outer soft glow
            Gdiplus::SolidBrush glowBrush(Gdiplus::Color(
                clampByte(70.0f * pulse), base.GetR(), base.GetG(), base.GetB()));
            g.FillEllipse(&glowBrush, bx - 9.0f, by + 1.0f - 9.0f, 18.0f, 18.0f);

            // Mid glow
            Gdiplus::SolidBrush midBrush(Gdiplus::Color(
                clampByte(130.0f * pulse), base.GetR(), base.GetG(), base.GetB()));
            g.FillEllipse(&midBrush, bx - 5.2f, by + 2.5f - 5.2f, 10.4f, 10.4f);

            // Bulb socket
            Gdiplus::SolidBrush socketBrush(Gdiplus::Color(220, 34, 42, 38));
            g.FillRectangle(&socketBrush, bx - 1.5f, by - 1.0f, 3.0f, 3.0f);

            // Bulb core
            Gdiplus::SolidBrush coreBrush(Gdiplus::Color(
                clampByte(205.0f + 50.0f * pulse), base.GetR(), base.GetG(), base.GetB()));
            g.FillEllipse(&coreBrush, bx - 3.0f, by + 1.5f, 6.0f, 7.2f);

            // Specular highlight
            Gdiplus::SolidBrush specBrush(Gdiplus::Color(clampByte(210.0f * pulse), 255, 255, 255));
            g.FillEllipse(&specBrush, bx - 1.3f, by + 2.6f, 2.2f, 2.2f);

            ++bulbIdx;
        }
    }
}

void drawWindowGarlands(Gdiplus::Graphics& g, const SnowSim& sim, float timeSec) {
    const auto& views = sim.windowSnowViews();
    for (const auto& view : views) {
        if (!view.isForeground || !view.heights || view.heights->empty()) continue;

        const float width = static_cast<float>(view.heights->size()) * static_cast<float>(view.binWidth);
        if (width < 120.0f) continue;

        const float x0 = static_cast<float>(view.left) + 8.0f;
        const float x1 = static_cast<float>(view.left) + width - 8.0f;
        const float span = x1 - x0;
        if (span < 80.0f) continue;

        const float yBase = static_cast<float>(view.y) + 2.0f;
        Gdiplus::Pen wirePen(Gdiplus::Color(170, 30, 62, 40), 1.4f);
        g.DrawLine(&wirePen, x0, yBase, x1, yBase);

        const int count = std::max(4, static_cast<int>(span / 36.0f));
        const Gdiplus::Color warmColors[] = {
            Gdiplus::Color(255, 255, 232, 165),
            Gdiplus::Color(255, 255, 130, 115),
            Gdiplus::Color(255, 135, 235, 255),
            Gdiplus::Color(255, 145, 240, 165),
        };

        for (int i = 0; i <= count; ++i) {
            const float t = static_cast<float>(i) / static_cast<float>(count);
            const float bx = x0 + t * span;
            const float by = yBase + 3.0f * std::sin(t * kPi * static_cast<float>(std::max(2, count / 3)));
            const float pulse = 0.60f + 0.40f * std::sin(timeSec * 3.1f + static_cast<float>(i) * 1.1f);
            const Gdiplus::Color c = warmColors[i % 4];

            Gdiplus::SolidBrush glow(Gdiplus::Color(clampByte(75.0f * pulse), c.GetR(), c.GetG(), c.GetB()));
            g.FillEllipse(&glow, bx - 5.5f, by - 5.5f, 11.0f, 11.0f);

            Gdiplus::SolidBrush bulb(Gdiplus::Color(clampByte(230.0f * pulse), c.GetR(), c.GetG(), c.GetB()));
            g.FillEllipse(&bulb, bx - 2.2f, by - 2.2f, 4.4f, 4.4f);
        }
        break;
    }
}

void drawSantaSleigh(Gdiplus::Graphics& g, const SantaState& santa, float timeSec) {
    if (!santa.active) return;

    const float bobY = std::sin(timeSec * 3.8f) * 3.5f;
    const float dir = santa.movingRight ? 1.0f : -1.0f;

    // Golden stardust trail behind the sleigh
    for (int i = 0; i < 16; ++i) {
        const float fi = static_cast<float>(i);
        const float dist = 16.0f + fi * 10.5f;
        const float sx = santa.x - dir * dist;
        const float sy = santa.y + bobY + 4.0f + std::sin(timeSec * 5.0f + fi * 0.9f) * (2.5f + fi * 0.35f);
        const float fade = std::max(0.0f, 1.0f - fi / 16.0f);
        const float r = 1.4f + fade * 2.1f;

        Gdiplus::SolidBrush dustBrush(Gdiplus::Color(clampByte(190.0f * fade), 255, 225, 118));
        g.FillEllipse(&dustBrush, sx - r, sy - r, r * 2.0f, r * 2.0f);
    }

    Gdiplus::GraphicsState state = g.Save();
    g.TranslateTransform(santa.x, santa.y + bobY);
    if (!santa.movingRight) {
        g.ScaleTransform(-1.0f, 1.0f);
    }

    // Sleigh runners (golden)
    Gdiplus::Pen runnerPen(Gdiplus::Color(240, 235, 185, 78), 2.2f);
    Gdiplus::PointF runnerPts[4] = {{-22.0f, 12.0f}, {-8.0f, 14.0f}, {14.0f, 14.0f}, {22.0f, 8.0f}};
    g.DrawCurve(&runnerPen, runnerPts, 4, 0.5f);

    // Sleigh body (deep festive red)
    Gdiplus::SolidBrush sleighBrush(Gdiplus::Color(245, 178, 28, 36));
    Gdiplus::PointF sleighBody[6] = {
        {-18.0f, 2.0f}, {-14.0f, 11.0f}, {12.0f, 11.0f}, {17.0f, 3.0f}, {8.0f, 3.0f}, {-8.0f, -3.0f}
    };
    g.FillPolygon(&sleighBrush, sleighBody, 6);

    // Gold trim
    Gdiplus::Pen trimPen(Gdiplus::Color(240, 250, 210, 95), 1.4f);
    g.DrawLine(&trimPen, -14.0f, 11.0f, 12.0f, 11.0f);

    // Santa silhouette & hat
    Gdiplus::SolidBrush coatBrush(Gdiplus::Color(245, 200, 36, 42));
    g.FillEllipse(&coatBrush, -9.0f, -9.0f, 11.0f, 12.0f);
    Gdiplus::SolidBrush beardBrush(Gdiplus::Color(245, 245, 248, 255));
    g.FillEllipse(&beardBrush, -4.0f, -12.0f, 6.0f, 6.0f);
    Gdiplus::PointF hatPts[3] = {{-6.0f, -11.0f}, {0.0f, -11.0f}, {-5.0f, -17.0f}};
    g.FillPolygon(&coatBrush, hatPts, 3);
    g.FillEllipse(&beardBrush, -6.5f, -18.5f, 3.2f, 3.2f);

    // Reins
    Gdiplus::Pen reinPen(Gdiplus::Color(190, 245, 215, 130), 1.0f);
    g.DrawLine(&reinPen, 12.0f, 4.0f, 68.0f, 2.0f);

    // Two reindeer silhouettes
    const float deerOffsets[2] = {36.0f, 62.0f};
    for (int d = 0; d < 2; ++d) {
        const float dx = deerOffsets[d];
        const float gallop = std::sin(timeSec * 8.0f + static_cast<float>(d) * 1.4f) * 2.5f;
        Gdiplus::SolidBrush deerBrush(Gdiplus::Color(240, 98, 62, 42));

        // Body
        g.FillEllipse(&deerBrush, dx - 8.0f, 0.0f + gallop * 0.3f, 15.0f, 7.5f);
        // Neck & head
        Gdiplus::PointF neckPts[4] = {
            {dx + 3.0f, 2.0f}, {dx + 8.0f, -6.0f}, {dx + 13.0f, -6.0f}, {dx + 6.0f, 4.0f}
        };
        g.FillPolygon(&deerBrush, neckPts, 4);

        // Legs
        Gdiplus::Pen legPen(Gdiplus::Color(240, 88, 55, 36), 1.6f);
        g.DrawLine(&legPen, dx - 5.0f, 6.0f, dx - 8.0f - gallop, 12.0f);
        g.DrawLine(&legPen, dx + 4.0f, 6.0f, dx + 7.0f + gallop, 12.0f);

        // Antlers
        Gdiplus::Pen antlerPen(Gdiplus::Color(220, 140, 98, 64), 1.1f);
        g.DrawLine(&antlerPen, dx + 8.0f, -6.0f, dx + 6.0f, -12.0f);
        g.DrawLine(&antlerPen, dx + 6.0f, -9.0f, dx + 9.0f, -11.0f);

        // Lead reindeer glowing red nose
        if (d == 1) {
            Gdiplus::SolidBrush noseGlow(Gdiplus::Color(110, 255, 65, 65));
            g.FillEllipse(&noseGlow, dx + 10.5f, -7.5f, 7.0f, 7.0f);
            Gdiplus::SolidBrush noseCore(Gdiplus::Color(255, 255, 50, 50));
            g.FillEllipse(&noseCore, dx + 12.5f, -5.5f, 3.0f, 3.0f);
        }
    }

    g.Restore(state);
}

void drawWindowSnow(Gdiplus::Graphics& g, const SnowSim& sim) {
    const auto& views = sim.windowSnowViews();
    for (const auto& view : views) {
        if (!view.heights || view.heights->empty() || view.binWidth <= 0) continue;

        const auto& h = *view.heights;
        const size_t n = h.size();
        const float baseY = static_cast<float>(view.y);
        const float bw = static_cast<float>(view.binWidth);

        size_t i = 0;
        while (i < n) {
            if (h[i] <= 0.45f) {
                ++i;
                continue;
            }
            size_t start = i;
            while (i < n && h[i] > 0.45f) {
                ++i;
            }
            size_t end = i; // exclusive

            std::vector<Gdiplus::PointF> pts;
            pts.reserve((end - start) + 4);

            const float startX = static_cast<float>(view.left) + static_cast<float>(start) * bw;
            const float endX = static_cast<float>(view.left) + static_cast<float>(end) * bw;

            float maxH = 1.0f;
            pts.emplace_back(startX, baseY + 1.0f);
            for (size_t k = start; k < end; ++k) {
                const float px = static_cast<float>(view.left) + (static_cast<float>(k) + 0.5f) * bw;
                const float py = baseY - h[k];
                maxH = std::max(maxH, h[k]);
                pts.emplace_back(px, py);
            }
            pts.emplace_back(endX, baseY + 1.0f);

            Gdiplus::GraphicsPath path;
            path.AddLines(pts.data(), static_cast<INT>(pts.size()));
            path.CloseFigure();

            Gdiplus::LinearGradientBrush fillBrush(
                Gdiplus::PointF(startX, baseY - maxH - 1.0f),
                Gdiplus::PointF(startX, baseY + 1.5f),
                Gdiplus::Color(246, 252, 255, 255),
                Gdiplus::Color(232, 214, 232, 248));
            g.FillPath(&fillBrush, &path);

            // Subtle drop-shadow under the snow cap so it reads well on bright windows
            Gdiplus::Pen shadowPen(Gdiplus::Color(60, 24, 42, 72), 1.4f);
            g.DrawLine(&shadowPen, startX, baseY + 1.2f, endX, baseY + 1.2f);
        }
    }
}

void drawBottomPile(Gdiplus::Graphics& g, const SnowSim& sim, const Config& cfg, float timeSec) {
    const auto& pile = sim.bottomPile();
    if (pile.empty() || sim.binWidth() <= 0) return;

    float maxH = 0.0f;
    for (float v : pile) {
        if (v > maxH) maxH = v;
    }
    if (maxH <= 0.3f) return;

    const float floorY = static_cast<float>(sim.floorY());
    const float bw = static_cast<float>(sim.binWidth());
    const size_t n = pile.size();

    std::vector<Gdiplus::PointF> ridge;
    ridge.reserve(n + 2);
    ridge.emplace_back(0.0f, floorY - pile.front());
    for (size_t i = 0; i < n; ++i) {
        const float px = (static_cast<float>(i) + 0.5f) * bw;
        ridge.emplace_back(px, floorY - pile[i]);
    }
    ridge.emplace_back(static_cast<float>(sim.screenWidth()), floorY - pile.back());

    Gdiplus::GraphicsPath path;
    path.AddLines(ridge.data(), static_cast<INT>(ridge.size()));
    path.AddLine(static_cast<float>(sim.screenWidth()), floorY - pile.back(),
                 static_cast<float>(sim.screenWidth()), floorY + 2.0f);
    path.AddLine(static_cast<float>(sim.screenWidth()), floorY + 2.0f, 0.0f, floorY + 2.0f);
    path.CloseFigure();

    Gdiplus::LinearGradientBrush pileBrush(
        Gdiplus::PointF(0.0f, floorY - maxH - 2.0f),
        Gdiplus::PointF(0.0f, floorY + 2.0f),
        Gdiplus::Color(250, 252, 254, 255),
        Gdiplus::Color(242, 204, 224, 246));
    g.FillPath(&pileBrush, &path);

    // Crisp top snow highlight
    Gdiplus::Pen highlightPen(Gdiplus::Color(225, 255, 255, 255), 2.0f);
    highlightPen.SetLineJoin(Gdiplus::LineJoinRound);
    g.DrawLines(&highlightPen, ridge.data(), static_cast<INT>(ridge.size()));

    // Subtle sparkle dots along snow ridge
    if (cfg.enableSparkles) {
        for (size_t i = 2; i < n; i += 7) {
            if (pile[i] < 4.0f) continue;
            const float twinkle = std::sin(timeSec * 3.4f + static_cast<float>(i) * 1.73f);
            if (twinkle <= 0.55f) continue;

            const float sx = (static_cast<float>(i) + 0.5f) * bw;
            const float sy = floorY - pile[i] * 0.65f;
            const float alpha = (twinkle - 0.55f) / 0.45f;

            Gdiplus::Pen spPen(Gdiplus::Color(clampByte(210.0f * alpha), 255, 255, 255), 1.2f);
            g.DrawLine(&spPen, sx - 2.5f, sy, sx + 2.5f, sy);
            g.DrawLine(&spPen, sx, sy - 2.5f, sx, sy + 2.5f);
        }
    }
}

void drawSnowflakes(Gdiplus::Graphics& g, const SnowSim& sim, const Config& cfg, float timeSec) {
    for (const auto& f : sim.flakes()) {
        const BYTE a = clampByte(f.alpha * 255.0f);
        if (a < 4) continue;

        if (f.isCrystal && f.radius >= 2.8f) {
            const float angle = f.phase * 0.6f + timeSec * 0.45f;
            const float r = f.radius * 1.35f;

            Gdiplus::Pen crystalPen(Gdiplus::Color(a, 240, 249, 255), std::max(1.0f, r * 0.22f));
            crystalPen.SetStartCap(Gdiplus::LineCapRound);
            crystalPen.SetEndCap(Gdiplus::LineCapRound);

            for (int b = 0; b < 6; ++b) {
                const float theta = angle + static_cast<float>(b) * (kPi / 3.0f);
                const float cs = std::cos(theta);
                const float sn = std::sin(theta);

                const float ex = f.x + cs * r;
                const float ey = f.y + sn * r;
                g.DrawLine(&crystalPen, f.x, f.y, ex, ey);

                // Small side twigs at 60% along branch
                if (r >= 4.2f) {
                    const float mx = f.x + cs * (r * 0.60f);
                    const float my = f.y + sn * (r * 0.60f);
                    const float twigLen = r * 0.34f;
                    const float t1 = theta + 0.55f;
                    const float t2 = theta - 0.55f;
                    g.DrawLine(&crystalPen, mx, my, mx + std::cos(t1) * twigLen, my + std::sin(t1) * twigLen);
                    g.DrawLine(&crystalPen, mx, my, mx + std::cos(t2) * twigLen, my + std::sin(t2) * twigLen);
                }
            }
        } else {
            // Soft outer halo
            const float haloR = f.radius * 1.55f;
            Gdiplus::SolidBrush haloBrush(Gdiplus::Color(clampByte(static_cast<float>(a) * 0.32f), 228, 244, 255));
            g.FillEllipse(&haloBrush, f.x - haloR, f.y - haloR, haloR * 2.0f, haloR * 2.0f);

            // Inner flake
            Gdiplus::SolidBrush coreBrush(Gdiplus::Color(a, 250, 253, 255));
            g.FillEllipse(&coreBrush, f.x - f.radius, f.y - f.radius, f.radius * 2.0f, f.radius * 2.0f);
        }

        if (cfg.enableSparkles && f.sparkle > 0.72f) {
            const float glint = 0.5f + 0.5f * std::sin(timeSec * 6.0f + f.phase * 4.0f);
            if (glint > 0.65f) {
                const float gl = f.radius * 1.4f;
                Gdiplus::Pen glintPen(Gdiplus::Color(clampByte(180.0f * glint), 255, 255, 255), 1.0f);
                g.DrawLine(&glintPen, f.x - gl, f.y, f.x + gl, f.y);
                g.DrawLine(&glintPen, f.x, f.y - gl, f.x, f.y + gl);
            }
        }
    }
}

void drawBrushIndicator(Gdiplus::Graphics& g, const Config& cfg) {
    if (!cfg.interactiveOverlayMode) return;

    POINT pt{};
    if (!GetCursorPos(&pt)) return;

    const float cx = static_cast<float>(pt.x);
    const float cy = static_cast<float>(pt.y);
    const float r = static_cast<float>(std::max(10, cfg.brushRadiusPx));

    Gdiplus::Color ringColor(195, 165, 228, 255);
    if (cfg.brushMode == BrushToolMode::ClearSnow) {
        ringColor = Gdiplus::Color(195, 255, 175, 150);
    } else if (cfg.brushMode == BrushToolMode::PileUp) {
        ringColor = Gdiplus::Color(195, 160, 255, 195);
    }

    Gdiplus::SolidBrush fillBrush(Gdiplus::Color(24, ringColor.GetR(), ringColor.GetG(), ringColor.GetB()));
    g.FillEllipse(&fillBrush, cx - r, cy - r, r * 2.0f, r * 2.0f);

    Gdiplus::Pen dashPen(ringColor, 1.8f);
    dashPen.SetDashStyle(Gdiplus::DashStyleDash);
    g.DrawEllipse(&dashPen, cx - r, cy - r, r * 2.0f, r * 2.0f);

    Gdiplus::SolidBrush dotBrush(ringColor);
    g.FillEllipse(&dotBrush, cx - 2.5f, cy - 2.5f, 5.0f, 5.0f);
}

void drawToast(Gdiplus::Graphics& g, int width, const std::wstring& msg, float timer, float duration) {
    if (timer <= 0.0f || msg.empty() || width <= 0) return;

    float alpha = 1.0f;
    if (timer < 0.35f) {
        alpha = timer / 0.35f;
    } else if (duration - timer < 0.15f) {
        alpha = std::max(0.0f, (duration - timer) / 0.15f);
    }
    alpha = std::max(0.0f, std::min(1.0f, alpha));

    Gdiplus::FontFamily fontFamily(L"Segoe UI");
    Gdiplus::Font font(&fontFamily, 14.0f, Gdiplus::FontStyleRegular, Gdiplus::UnitPixel);
    Gdiplus::StringFormat fmt;
    fmt.SetAlignment(Gdiplus::StringAlignmentCenter);
    fmt.SetLineAlignment(Gdiplus::StringAlignmentCenter);

    Gdiplus::RectF layoutRect(0.0f, 0.0f, static_cast<float>(width) * 0.7f, 60.0f);
    Gdiplus::RectF boundRect;
    g.MeasureString(msg.c_str(), static_cast<INT>(msg.length()), &font, layoutRect, &fmt, &boundRect);

    const float pillW = std::max(140.0f, boundRect.Width + 36.0f);
    const float pillH = std::max(34.0f, boundRect.Height + 16.0f);
    const float pillX = (static_cast<float>(width) - pillW) * 0.5f;
    const float pillY = 48.0f;
    const float rad = pillH * 0.5f;

    Gdiplus::GraphicsPath pill;
    pill.AddArc(pillX, pillY, rad * 2.0f, pillH, 90.0f, 180.0f);
    pill.AddArc(pillX + pillW - rad * 2.0f, pillY, rad * 2.0f, pillH, 270.0f, 180.0f);
    pill.CloseFigure();

    Gdiplus::SolidBrush bgBrush(Gdiplus::Color(clampByte(205.0f * alpha), 18, 28, 44));
    g.FillPath(&bgBrush, &pill);

    Gdiplus::Pen borderPen(Gdiplus::Color(clampByte(170.0f * alpha), 145, 210, 255), 1.2f);
    g.DrawPath(&borderPen, &pill);

    Gdiplus::SolidBrush textBrush(Gdiplus::Color(clampByte(250.0f * alpha), 245, 250, 255));
    Gdiplus::RectF textRect(pillX, pillY, pillW, pillH);
    g.DrawString(msg.c_str(), static_cast<INT>(msg.length()), &font, textRect, &fmt, &textBrush);
}

} // namespace

OverlayWin32::~OverlayWin32() {
    destroy();
}

LRESULT CALLBACK OverlayWin32::wndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    auto* self = reinterpret_cast<OverlayWin32*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    if (msg == WM_NCCREATE) {
        auto* cs = reinterpret_cast<CREATESTRUCTW*>(lParam);
        self = reinterpret_cast<OverlayWin32*>(cs->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        return TRUE;
    }

    switch (msg) {
        case WM_ERASEBKGND:
            return 1;
        case WM_NCHITTEST:
            if (self && self->interactive_) {
                return HTCLIENT;
            }
            return HTTRANSPARENT;
        case WM_SETCURSOR:
            if (self && self->interactive_) {
                SetCursor(LoadCursorW(nullptr, IDC_CROSS));
                return TRUE;
            }
            break;
        case WM_MOUSEACTIVATE:
            return MA_NOACTIVATE;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam);
}

bool OverlayWin32::create(HINSTANCE hInst) {
    hInst_ = hInst;

    WNDCLASSEXW wc{};
    wc.cbSize = sizeof(wc);
    wc.lpfnWndProc = wndProc;
    wc.hInstance = hInst;
    wc.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    wc.lpszClassName = kOverlayClassName;

    if (!RegisterClassExW(&wc)) {
        if (GetLastError() != ERROR_CLASS_ALREADY_EXISTS) {
            return false;
        }
    }

    const int screenW = std::max(1, GetSystemMetrics(SM_CXSCREEN));
    const int screenH = std::max(1, GetSystemMetrics(SM_CYSCREEN));

    const DWORD exStyle = WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE;
    hwnd_ = CreateWindowExW(
        exStyle,
        kOverlayClassName,
        L"NewYearVibeOverlay",
        WS_POPUP,
        0, 0, screenW, screenH,
        nullptr, nullptr, hInst, this);

    if (!hwnd_) {
        return false;
    }

    if (!ensureBackBuffer(screenW, screenH)) {
        destroy();
        return false;
    }

    ShowWindow(hwnd_, SW_SHOWNA);
    return true;
}

void OverlayWin32::destroy() {
    releaseBackBuffer();
    if (hwnd_) {
        DestroyWindow(hwnd_);
        hwnd_ = nullptr;
    }
}

void OverlayWin32::setInteractiveMode(bool interactive) {
    interactive_ = interactive;
    if (!hwnd_) return;

    LONG_PTR ex = GetWindowLongPtrW(hwnd_, GWL_EXSTYLE);
    if (interactive) {
        ex &= ~WS_EX_TRANSPARENT;
    } else {
        ex |= WS_EX_TRANSPARENT;
    }
    SetWindowLongPtrW(hwnd_, GWL_EXSTYLE, ex);
    SetWindowPos(hwnd_, HWND_TOPMOST, 0, 0, 0, 0,
                 SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_FRAMECHANGED);
}

void OverlayWin32::showToast(const std::wstring& message, float durationSec) {
    toastMessage_ = message;
    toastDuration_ = std::max(0.4f, durationSec);
    toastTimer_ = toastDuration_;
}

bool OverlayWin32::ensureBackBuffer(int width, int height) {
    if (width <= 0 || height <= 0) return false;
    if (width == width_ && height == height_ && memDc_ && dibBitmap_ && dibBits_) {
        return true;
    }

    releaseBackBuffer();

    HDC screenDc = GetDC(nullptr);
    if (!screenDc) return false;

    memDc_ = CreateCompatibleDC(screenDc);
    if (!memDc_) {
        ReleaseDC(nullptr, screenDc);
        return false;
    }

    BITMAPINFO bmi{};
    bmi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    bmi.bmiHeader.biWidth = width;
    bmi.bmiHeader.biHeight = -height; // top-down DIB
    bmi.bmiHeader.biPlanes = 1;
    bmi.bmiHeader.biBitCount = 32;
    bmi.bmiHeader.biCompression = BI_RGB;

    dibBitmap_ = CreateDIBSection(screenDc, &bmi, DIB_RGB_COLORS, &dibBits_, nullptr, 0);
    ReleaseDC(nullptr, screenDc);

    if (!dibBitmap_ || !dibBits_) {
        releaseBackBuffer();
        return false;
    }

    oldBitmap_ = SelectObject(memDc_, dibBitmap_);
    width_ = width;
    height_ = height;
    return true;
}

void OverlayWin32::releaseBackBuffer() {
    if (memDc_ && oldBitmap_) {
        SelectObject(memDc_, oldBitmap_);
        oldBitmap_ = nullptr;
    }
    if (dibBitmap_) {
        DeleteObject(dibBitmap_);
        dibBitmap_ = nullptr;
    }
    if (memDc_) {
        DeleteDC(memDc_);
        memDc_ = nullptr;
    }
    dibBits_ = nullptr;
    width_ = 0;
    height_ = 0;
}

void OverlayWin32::render(const SnowSim& sim, const Config& cfg, float timeSec, float dt) {
    if (!hwnd_) return;

    const int targetW = std::max(1, sim.screenWidth());
    const int targetH = std::max(1, sim.screenHeight());
    if (targetW != width_ || targetH != height_) {
        if (!ensureBackBuffer(targetW, targetH)) return;
        SetWindowPos(hwnd_, HWND_TOPMOST, 0, 0, targetW, targetH, SWP_NOACTIVATE);
    }

    if (toastTimer_ > 0.0f) {
        toastTimer_ = std::max(0.0f, toastTimer_ - std::max(0.0f, dt));
    }

    std::memset(dibBits_, 0, static_cast<size_t>(width_) * static_cast<size_t>(height_) * 4);

    {
        Gdiplus::Bitmap frameBmp(width_, height_, width_ * 4, PixelFormat32bppPARGB,
                                 static_cast<BYTE*>(dibBits_));
        Gdiplus::Graphics g(&frameBmp);
        g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
        g.SetTextRenderingHint(Gdiplus::TextRenderingHintAntiAliasGridFit);

        if (cfg.enableGarlands) {
            drawTopGarland(g, width_, timeSec);
        }
        if (cfg.enableWindowGarlands) {
            drawWindowGarlands(g, sim, timeSec);
        }
        if (cfg.enableSantaSleigh) {
            drawSantaSleigh(g, sim.santa(), timeSec);
        }

        drawWindowSnow(g, sim);
        drawBottomPile(g, sim, cfg, timeSec);
        drawSnowflakes(g, sim, cfg, timeSec);
        drawBrushIndicator(g, cfg);
        drawToast(g, width_, toastMessage_, toastTimer_, toastDuration_);
    }

    HDC screenDc = GetDC(nullptr);
    if (!screenDc) return;

    POINT ptDst{0, 0};
    POINT ptSrc{0, 0};
    SIZE sz{width_, height_};
    BLENDFUNCTION blend{};
    blend.BlendOp = AC_SRC_OVER;
    blend.BlendFlags = 0;
    blend.SourceConstantAlpha = 255;
    blend.AlphaFormat = AC_SRC_ALPHA;

    UpdateLayeredWindow(hwnd_, screenDc, &ptDst, &sz, memDc_, &ptSrc, 0, &blend, ULW_ALPHA);
    ReleaseDC(nullptr, screenDc);
}

} // namespace nyv
