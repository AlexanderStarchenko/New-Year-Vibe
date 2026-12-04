#include "overlay_win32.hpp"

#include <objidl.h>
#include <gdiplus.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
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

struct ThemeColors {
    Gdiplus::Color wireColor;
    Gdiplus::Color topBulbs[5];
    Gdiplus::Color windowBulbs[4];

    Gdiplus::Color snowTop;
    Gdiplus::Color snowBottom;
    Gdiplus::Color snowHighlight;
    Gdiplus::Color snowShadow;

    Gdiplus::Color flakeCore;
    Gdiplus::Color flakeHalo;
    Gdiplus::Color crystalColor;
    Gdiplus::Color sparkleColor;

    Gdiplus::Color frostPrimary;
    Gdiplus::Color frostSecondary;
    Gdiplus::Color frostGlint;
};

ThemeColors getThemeColors(ThemePalette theme) {
    switch (theme) {
        case ThemePalette::NorthernLights:
            return ThemeColors{
                Gdiplus::Color(200, 18, 56, 58),
                {
                    Gdiplus::Color(255, 76, 242, 168),  // emerald
                    Gdiplus::Color(255, 112, 246, 232), // aurora cyan
                    Gdiplus::Color(255, 184, 158, 255), // violet #B89EFF
                    Gdiplus::Color(255, 226, 245, 255), // silver
                    Gdiplus::Color(255, 143, 232, 223), // glacial teal #8FE8DF
                },
                {
                    Gdiplus::Color(255, 76, 242, 168),
                    Gdiplus::Color(255, 143, 232, 223),
                    Gdiplus::Color(255, 184, 158, 255),
                    Gdiplus::Color(255, 226, 245, 255),
                },
                Gdiplus::Color(250, 226, 255, 249), // #E2FFF9
                Gdiplus::Color(240, 143, 232, 223), // #8FE8DF
                Gdiplus::Color(225, 238, 255, 252),
                Gdiplus::Color(60, 18, 48, 58),
                Gdiplus::Color(255, 226, 255, 249), // #E2FFF9
                Gdiplus::Color(255, 143, 232, 223), // #8FE8DF
                Gdiplus::Color(255, 212, 252, 248),
                Gdiplus::Color(255, 184, 158, 255), // #B89EFF
                Gdiplus::Color(255, 143, 232, 223), // #8FE8DF
                Gdiplus::Color(255, 184, 158, 255), // #B89EFF
                Gdiplus::Color(255, 226, 255, 249), // #E2FFF9
            };

        case ThemePalette::GoldenHoliday:
            return ThemeColors{
                Gdiplus::Color(200, 62, 44, 22),
                {
                    Gdiplus::Color(255, 255, 212, 92),  // warm gold
                    Gdiplus::Color(255, 255, 168, 64),  // amber
                    Gdiplus::Color(255, 228, 68, 76),   // crimson
                    Gdiplus::Color(255, 255, 242, 204), // champagne
                    Gdiplus::Color(255, 245, 194, 108), // warm honey
                },
                {
                    Gdiplus::Color(255, 255, 212, 92),
                    Gdiplus::Color(255, 255, 168, 64),
                    Gdiplus::Color(255, 228, 68, 76),
                    Gdiplus::Color(255, 255, 242, 204),
                },
                Gdiplus::Color(250, 255, 253, 245), // #FFFDF5
                Gdiplus::Color(242, 245, 223, 176), // #F5DFB0
                Gdiplus::Color(225, 255, 254, 248),
                Gdiplus::Color(60, 64, 42, 18),
                Gdiplus::Color(255, 255, 253, 245), // #FFFDF5
                Gdiplus::Color(255, 245, 223, 176), // #F5DFB0
                Gdiplus::Color(255, 255, 248, 228),
                Gdiplus::Color(255, 255, 232, 168),
                Gdiplus::Color(255, 255, 242, 206),
                Gdiplus::Color(255, 245, 223, 176), // #F5DFB0
                Gdiplus::Color(255, 255, 253, 245), // #FFFDF5
            };

        case ThemePalette::ClassicWinter:
        default:
            return ThemeColors{
                Gdiplus::Color(200, 22, 58, 34),
                {
                    Gdiplus::Color(255, 255, 92, 92),   // ruby red
                    Gdiplus::Color(255, 255, 214, 78),  // warm gold
                    Gdiplus::Color(255, 90, 228, 138),  // emerald
                    Gdiplus::Color(255, 88, 182, 255),  // classic blue
                    Gdiplus::Color(255, 96, 216, 255),  // ice cyan
                },
                {
                    Gdiplus::Color(255, 255, 214, 78),
                    Gdiplus::Color(255, 255, 102, 96),
                    Gdiplus::Color(255, 88, 182, 255),
                    Gdiplus::Color(255, 90, 228, 138),
                },
                Gdiplus::Color(250, 252, 254, 255),
                Gdiplus::Color(242, 204, 224, 246),
                Gdiplus::Color(225, 255, 255, 255),
                Gdiplus::Color(60, 24, 42, 72),
                Gdiplus::Color(255, 250, 253, 255),
                Gdiplus::Color(255, 228, 244, 255),
                Gdiplus::Color(255, 240, 249, 255),
                Gdiplus::Color(255, 255, 255, 255),
                Gdiplus::Color(255, 220, 242, 255),
                Gdiplus::Color(255, 175, 218, 255),
                Gdiplus::Color(255, 248, 253, 255),
            };
    }
}

uint32_t nextRand(uint32_t& state) {
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return state;
}

float rand01(uint32_t& state) {
    return static_cast<float>(nextRand(state) & 0x00FFFFFFu) / static_cast<float>(0x01000000u);
}

void drawFrostCrystalStar(Gdiplus::Graphics& g, float cx, float cy, float radius,
                          float angleOffset, BYTE alpha, const Gdiplus::Color& col) {
    if (alpha < 4 || radius < 1.5f) return;
    Gdiplus::Pen pen(Gdiplus::Color(alpha, col.GetR(), col.GetG(), col.GetB()),
                     std::max(0.75f, radius * 0.14f));
    pen.SetStartCap(Gdiplus::LineCapRound);
    pen.SetEndCap(Gdiplus::LineCapRound);

    for (int i = 0; i < 6; ++i) {
        const float theta = angleOffset + static_cast<float>(i) * (kPi / 3.0f);
        const float cs = std::cos(theta);
        const float sn = std::sin(theta);
        g.DrawLine(&pen, cx, cy, cx + cs * radius, cy + sn * radius);

        if (radius >= 4.0f) {
            const float mx = cx + cs * (radius * 0.58f);
            const float my = cy + sn * (radius * 0.58f);
            const float twig = radius * 0.34f;
            g.DrawLine(&pen, mx, my, mx + std::cos(theta + 0.58f) * twig, my + std::sin(theta + 0.58f) * twig);
            g.DrawLine(&pen, mx, my, mx + std::cos(theta - 0.58f) * twig, my + std::sin(theta - 0.58f) * twig);
        }
    }
}

void drawCornerFrost(Gdiplus::Graphics& g, float cornerW, float cornerH, uint32_t seed,
                     float intensity, const ThemeColors& tc) {
    uint32_t rng = seed;
    const float maxRadius = std::min(cornerW, cornerH);

    // Outer soft radial frost haze in the corner
    Gdiplus::GraphicsPath hazePath;
    hazePath.AddEllipse(-cornerW, -cornerH, cornerW * 2.0f, cornerH * 2.0f);
    Gdiplus::PathGradientBrush hazeBrush(&hazePath);
    hazeBrush.SetCenterPoint(Gdiplus::PointF(0.0f, 0.0f));
    hazeBrush.SetCenterColor(Gdiplus::Color(
        clampByte(115.0f * intensity),
        tc.frostPrimary.GetR(), tc.frostPrimary.GetG(), tc.frostPrimary.GetB()));
    Gdiplus::Color surround(0, tc.frostSecondary.GetR(), tc.frostSecondary.GetG(), tc.frostSecondary.GetB());
    INT surroundCount = 1;
    hazeBrush.SetSurroundColors(&surround, &surroundCount);
    g.FillRectangle(&hazeBrush, 0.0f, 0.0f, cornerW, cornerH);

    // Tighter, denser icy rime core right at the corner apex
    Gdiplus::GraphicsPath corePath;
    corePath.AddEllipse(-cornerW * 0.58f, -cornerH * 0.58f, cornerW * 1.16f, cornerH * 1.16f);
    Gdiplus::PathGradientBrush coreBrush(&corePath);
    coreBrush.SetCenterPoint(Gdiplus::PointF(0.0f, 0.0f));
    coreBrush.SetCenterColor(Gdiplus::Color(
        clampByte(145.0f * intensity),
        tc.frostGlint.GetR(), tc.frostGlint.GetG(), tc.frostGlint.GetB()));
    Gdiplus::Color coreSurround(0, tc.frostPrimary.GetR(), tc.frostPrimary.GetG(), tc.frostPrimary.GetB());
    INT coreSurroundCount = 1;
    coreBrush.SetSurroundColors(&coreSurround, &coreSurroundCount);
    g.FillRectangle(&coreBrush, 0.0f, 0.0f, cornerW * 0.65f, cornerH * 0.65f);

    // Frosted glass edge rim gradients creeping along both corner edges
    const float edgeSpanX = cornerW * 1.12f;
    const float edgeSpanY = cornerH * 1.12f;
    const float rimThick = 18.0f;
    {
        Gdiplus::LinearGradientBrush topRimBrush(
            Gdiplus::PointF(0.0f, 0.0f),
            Gdiplus::PointF(0.0f, rimThick),
            Gdiplus::Color(clampByte(92.0f * intensity),
                           tc.frostGlint.GetR(), tc.frostGlint.GetG(), tc.frostGlint.GetB()),
            Gdiplus::Color(0, tc.frostPrimary.GetR(), tc.frostPrimary.GetG(), tc.frostPrimary.GetB()));
        const int segs = 12;
        const float segW = edgeSpanX / static_cast<float>(segs);
        for (int i = 0; i < segs; ++i) {
            float t = static_cast<float>(i) / static_cast<float>(segs);
            float fade = std::pow(1.0f - t, 1.35f);
            Gdiplus::LinearGradientBrush segBrush(
                Gdiplus::PointF(0.0f, 0.0f),
                Gdiplus::PointF(0.0f, rimThick * (0.4f + 0.6f * fade)),
                Gdiplus::Color(clampByte(95.0f * fade * intensity),
                               tc.frostGlint.GetR(), tc.frostGlint.GetG(), tc.frostGlint.GetB()),
                Gdiplus::Color(0, tc.frostPrimary.GetR(), tc.frostPrimary.GetG(), tc.frostPrimary.GetB()));
            g.FillRectangle(&segBrush, static_cast<float>(i) * segW, 0.0f,
                            segW + 1.0f, rimThick * (0.4f + 0.6f * fade));
        }
        (void)topRimBrush;
    }
    {
        const int segs = 12;
        const float segH = edgeSpanY / static_cast<float>(segs);
        for (int i = 0; i < segs; ++i) {
            float t = static_cast<float>(i) / static_cast<float>(segs);
            float fade = std::pow(1.0f - t, 1.35f);
            Gdiplus::LinearGradientBrush segBrush(
                Gdiplus::PointF(0.0f, 0.0f),
                Gdiplus::PointF(rimThick * (0.4f + 0.6f * fade), 0.0f),
                Gdiplus::Color(clampByte(95.0f * fade * intensity),
                               tc.frostGlint.GetR(), tc.frostGlint.GetG(), tc.frostGlint.GetB()),
                Gdiplus::Color(0, tc.frostPrimary.GetR(), tc.frostPrimary.GetG(), tc.frostPrimary.GetB()));
            g.FillRectangle(&segBrush, 0.0f, static_cast<float>(i) * segH,
                            rimThick * (0.4f + 0.6f * fade), segH + 1.0f);
        }
    }

    // Procedural frost fern fronds radiating from the corner
    const int frondCount = 15;
    for (int f = 0; f < frondCount; ++f) {
        const float baseFrac = (static_cast<float>(f) + 0.35f) / static_cast<float>(frondCount);
        const float angle = (0.04f + baseFrac * 0.92f) * (kPi * 0.5f) + (rand01(rng) - 0.5f) * 0.07f;
        const float edgeOffset = rand01(rng) * 14.0f;
        const float ox = (f % 2 == 0) ? edgeOffset : 0.0f;
        const float oy = (f % 2 == 1) ? edgeOffset : 0.0f;

        const float dirX = std::cos(angle);
        const float dirY = std::sin(angle);
        const float dirLimit = std::min(
            (dirX > 0.05f) ? (cornerW / dirX) : cornerW,
            (dirY > 0.05f) ? (cornerH / dirY) : cornerH);
        const float frondLen = std::min(dirLimit * 0.94f, maxRadius * (0.62f + rand01(rng) * 0.42f));

        const int steps = 8;
        float prevX = ox;
        float prevY = oy;
        const float curveSign = (rand01(rng) > 0.5f) ? 1.0f : -1.0f;
        const float curveAmt = (0.08f + rand01(rng) * 0.14f) * curveSign;

        for (int s = 1; s <= steps; ++s) {
            const float t = static_cast<float>(s) / static_cast<float>(steps);
            const float curAngle = angle + curveAmt * t;
            const float nx = ox + std::cos(curAngle) * (frondLen * t);
            const float ny = oy + std::sin(curAngle) * (frondLen * t);

            const float falloff = std::pow(std::max(0.0f, 1.0f - t * 0.90f), 1.25f);
            const Gdiplus::Color& spineCol = (f % 3 == 0) ? tc.frostSecondary : tc.frostPrimary;
            const BYTE spineAlpha = clampByte((205.0f * falloff + 24.0f) * intensity);

            Gdiplus::Pen spinePen(
                Gdiplus::Color(spineAlpha, spineCol.GetR(), spineCol.GetG(), spineCol.GetB()),
                std::max(0.85f, 2.5f * (1.0f - 0.50f * t)));
            spinePen.SetStartCap(Gdiplus::LineCapRound);
            spinePen.SetEndCap(Gdiplus::LineCapRound);
            g.DrawLine(&spinePen, prevX, prevY, nx, ny);

            // Feathery side pinnae
            if (s >= 1 && s < steps) {
                const float pinnaBaseLen = frondLen * 0.28f * (1.0f - t * 0.68f) * (0.75f + 0.45f * rand01(rng));
                for (int side = -1; side <= 1; side += 2) {
                    const float pAngle = curAngle + static_cast<float>(side) * (0.72f + (rand01(rng) - 0.5f) * 0.14f);
                    const float px = nx + std::cos(pAngle) * pinnaBaseLen;
                    const float py = ny + std::sin(pAngle) * pinnaBaseLen;
                    const BYTE pAlpha = clampByte(static_cast<float>(spineAlpha) * 0.92f);

                    Gdiplus::Pen pinnaPen(
                        Gdiplus::Color(pAlpha, tc.frostGlint.GetR(), tc.frostGlint.GetG(), tc.frostGlint.GetB()),
                        std::max(0.75f, 1.4f * (1.0f - 0.45f * t)));
                    pinnaPen.SetStartCap(Gdiplus::LineCapRound);
                    pinnaPen.SetEndCap(Gdiplus::LineCapRound);
                    g.DrawLine(&pinnaPen, nx, ny, px, py);

                    // Secondary micro-twigs on inner pinnae
                    if (pinnaBaseLen > 8.0f && s <= 6) {
                        const float mx = (nx + px) * 0.55f;
                        const float my = (ny + py) * 0.55f;
                        const float subLen = pinnaBaseLen * 0.42f;
                        const float sAngle = pAngle + static_cast<float>(side) * 0.55f;
                        Gdiplus::Pen subPen(
                            Gdiplus::Color(clampByte(static_cast<float>(pAlpha) * 0.78f),
                                           tc.frostPrimary.GetR(), tc.frostPrimary.GetG(), tc.frostPrimary.GetB()),
                            0.8f);
                        g.DrawLine(&subPen, mx, my, mx + std::cos(sAngle) * subLen, my + std::sin(sAngle) * subLen);
                    }
                }
            }

            prevX = nx;
            prevY = ny;
        }

        // Delicate crystal star near frond tip
        drawFrostCrystalStar(
            g, prevX, prevY, 4.2f + rand01(rng) * 3.8f, rand01(rng) * kPi,
            clampByte(145.0f * intensity), tc.frostGlint);
    }

    // Scattered micro ice crystals and frost dust inside corner region
    for (int i = 0; i < 32; ++i) {
        const float u = 0.08f + rand01(rng) * 0.78f;
        const float v = 0.08f + rand01(rng) * 0.78f;
        const float dist = std::sqrt(u * u + v * v);
        if (dist > 0.95f) continue;

        const float falloff = std::pow(std::max(0.0f, 1.0f - dist), 1.3f);
        const float cx = u * cornerW;
        const float cy = v * cornerH;
        const BYTE alpha = clampByte(175.0f * falloff * intensity);

        if (i % 2 == 0) {
            drawFrostCrystalStar(g, cx, cy, 3.4f + rand01(rng) * 4.8f, rand01(rng) * kPi, alpha, tc.frostGlint);
        } else {
            const float r = 1.1f + rand01(rng) * 1.8f;
            Gdiplus::SolidBrush dotBrush(Gdiplus::Color(
                alpha, tc.frostPrimary.GetR(), tc.frostPrimary.GetG(), tc.frostPrimary.GetB()));
            g.FillEllipse(&dotBrush, cx - r, cy - r, r * 2.0f, r * 2.0f);
        }
    }
}

void drawTopGarland(Gdiplus::Graphics& g, int width, float timeSec, const ThemeColors& tc) {
    if (width <= 0) return;

    const int swags = std::max(3, width / 320);
    const float swagWidth = static_cast<float>(width) / static_cast<float>(swags);

    Gdiplus::Pen wirePen(tc.wireColor, 2.0f);
    wirePen.SetLineJoin(Gdiplus::LineJoinRound);

    constexpr int paletteCount = 5;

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
            const Gdiplus::Color base = tc.topBulbs[bulbIdx % paletteCount];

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

void drawWindowGarlands(Gdiplus::Graphics& g, const SnowSim& sim, float timeSec, const ThemeColors& tc) {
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
        Gdiplus::Pen wirePen(tc.wireColor, 1.4f);
        g.DrawLine(&wirePen, x0, yBase, x1, yBase);

        const int count = std::max(4, static_cast<int>(span / 36.0f));

        for (int i = 0; i <= count; ++i) {
            const float t = static_cast<float>(i) / static_cast<float>(count);
            const float bx = x0 + t * span;
            const float by = yBase + 3.0f * std::sin(t * kPi * static_cast<float>(std::max(2, count / 3)));
            const float pulse = 0.60f + 0.40f * std::sin(timeSec * 3.1f + static_cast<float>(i) * 1.1f);
            const Gdiplus::Color c = tc.windowBulbs[i % 4];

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

void drawWindowSnow(Gdiplus::Graphics& g, const SnowSim& sim, const ThemeColors& tc) {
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
                Gdiplus::Color(246, tc.snowTop.GetR(), tc.snowTop.GetG(), tc.snowTop.GetB()),
                Gdiplus::Color(232, tc.snowBottom.GetR(), tc.snowBottom.GetG(), tc.snowBottom.GetB()));
            g.FillPath(&fillBrush, &path);

            // Subtle drop-shadow under the snow cap so it reads well on bright windows
            Gdiplus::Pen shadowPen(tc.snowShadow, 1.4f);
            g.DrawLine(&shadowPen, startX, baseY + 1.2f, endX, baseY + 1.2f);
        }
    }
}

void drawBottomPile(Gdiplus::Graphics& g, const SnowSim& sim, const Config& cfg, float timeSec,
                    const ThemeColors& tc) {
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
        tc.snowTop,
        tc.snowBottom);
    g.FillPath(&pileBrush, &path);

    // Crisp top snow highlight
    Gdiplus::Pen highlightPen(tc.snowHighlight, 2.0f);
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

            Gdiplus::Pen spPen(
                Gdiplus::Color(clampByte(210.0f * alpha),
                               tc.sparkleColor.GetR(), tc.sparkleColor.GetG(), tc.sparkleColor.GetB()),
                1.2f);
            g.DrawLine(&spPen, sx - 2.5f, sy, sx + 2.5f, sy);
            g.DrawLine(&spPen, sx, sy - 2.5f, sx, sy + 2.5f);
        }
    }
}

void drawSnowflakes(Gdiplus::Graphics& g, const SnowSim& sim, const Config& cfg, float timeSec,
                    const ThemeColors& tc) {
    for (const auto& f : sim.flakes()) {
        const BYTE a = clampByte(f.alpha * 255.0f);
        if (a < 4) continue;

        if (f.isCrystal && f.radius >= 2.8f) {
            const float angle = f.phase * 0.6f + timeSec * 0.45f;
            const float r = f.radius * 1.35f;

            Gdiplus::Pen crystalPen(
                Gdiplus::Color(a, tc.crystalColor.GetR(), tc.crystalColor.GetG(), tc.crystalColor.GetB()),
                std::max(1.0f, r * 0.22f));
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
            Gdiplus::SolidBrush haloBrush(Gdiplus::Color(
                clampByte(static_cast<float>(a) * 0.32f),
                tc.flakeHalo.GetR(), tc.flakeHalo.GetG(), tc.flakeHalo.GetB()));
            g.FillEllipse(&haloBrush, f.x - haloR, f.y - haloR, haloR * 2.0f, haloR * 2.0f);

            // Inner flake
            Gdiplus::SolidBrush coreBrush(Gdiplus::Color(
                a, tc.flakeCore.GetR(), tc.flakeCore.GetG(), tc.flakeCore.GetB()));
            g.FillEllipse(&coreBrush, f.x - f.radius, f.y - f.radius, f.radius * 2.0f, f.radius * 2.0f);
        }

        if (cfg.enableSparkles && f.sparkle > 0.72f) {
            const float glint = 0.5f + 0.5f * std::sin(timeSec * 6.0f + f.phase * 4.0f);
            if (glint > 0.65f) {
                const float gl = f.radius * 1.4f;
                Gdiplus::Pen glintPen(
                    Gdiplus::Color(clampByte(180.0f * glint),
                                   tc.sparkleColor.GetR(), tc.sparkleColor.GetG(), tc.sparkleColor.GetB()),
                    1.0f);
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

    Gdiplus::FontFamily segoeFamily(L"Segoe UI");
    const Gdiplus::FontFamily* activeFamily = segoeFamily.IsAvailable()
        ? &segoeFamily
        : Gdiplus::FontFamily::GenericSansSerif();
    Gdiplus::Font font(activeFamily, 14.0f, Gdiplus::FontStyleRegular, Gdiplus::UnitPixel);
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
        case WM_NCHITTEST: {
            if (!self || !self->interactive_) {
                return HTTRANSPARENT;
            }
            POINT pt{
                static_cast<SHORT>(LOWORD(lParam)),
                static_cast<SHORT>(HIWORD(lParam))
            };
            if (self->floorY_ > 0 && pt.y >= self->floorY_) {
                return HTTRANSPARENT;
            }
            if (self->settingsHwnd_ && IsWindowVisible(self->settingsHwnd_)) {
                RECT sr{};
                if (GetWindowRect(self->settingsHwnd_, &sr) && PtInRect(&sr, pt)) {
                    return HTTRANSPARENT;
                }
            }
            return HTCLIENT;
        }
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

void OverlayWin32::setPassthroughRegions(HWND settingsHwnd, int floorY) {
    settingsHwnd_ = settingsHwnd;
    floorY_ = floorY;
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

void OverlayWin32::releaseFrostCache() {
    if (frostCache_) {
        delete frostCache_;
        frostCache_ = nullptr;
    }
    frostCacheW_ = 0;
    frostCacheH_ = 0;
    frostCacheIntensity_ = -1.0f;
}

void OverlayWin32::ensureFrostCache(int width, int height, ThemePalette theme, float intensity) {
    const float clampedIntensity = std::max(0.0f, std::min(1.0f, intensity));
    if (frostCache_ &&
        frostCacheW_ == width &&
        frostCacheH_ == height &&
        frostCacheTheme_ == theme &&
        std::abs(frostCacheIntensity_ - clampedIntensity) <= 0.005f) {
        return;
    }

    releaseFrostCache();
    if (width <= 0 || height <= 0 || clampedIntensity <= 0.01f) return;

    auto* bmp = new Gdiplus::Bitmap(width, height, PixelFormat32bppPARGB);
    if (!bmp || bmp->GetLastStatus() != Gdiplus::Ok) {
        delete bmp;
        return;
    }

    {
        Gdiplus::Graphics fg(bmp);
        fg.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
        fg.Clear(Gdiplus::Color(0, 0, 0, 0));

        const ThemeColors tc = getThemeColors(theme);
        const float sizeScale = 0.72f + 0.58f * clampedIntensity;
        const float cornerW = std::max(120.0f, std::min(420.0f, static_cast<float>(width) * 0.20f * sizeScale));
        const float cornerH = std::max(115.0f, std::min(360.0f, static_cast<float>(height) * 0.22f * sizeScale));

        const struct {
            float tx;
            float ty;
            float sx;
            float sy;
            uint32_t seed;
        } corners[4] = {
            {0.0f, 0.0f, 1.0f, 1.0f, 0xA1B2C3D1u},
            {static_cast<float>(width), 0.0f, -1.0f, 1.0f, 0xB2C3D4E2u},
            {0.0f, static_cast<float>(height), 1.0f, -1.0f, 0xC3D4E5F3u},
            {static_cast<float>(width), static_cast<float>(height), -1.0f, -1.0f, 0xD4E5F604u},
        };

        for (const auto& c : corners) {
            Gdiplus::GraphicsState st = fg.Save();
            fg.TranslateTransform(c.tx, c.ty);
            fg.ScaleTransform(c.sx, c.sy);
            drawCornerFrost(fg, cornerW, cornerH, c.seed, clampedIntensity, tc);
            fg.Restore(st);
        }
    }

    frostCache_ = bmp;
    frostCacheW_ = width;
    frostCacheH_ = height;
    frostCacheTheme_ = theme;
    frostCacheIntensity_ = clampedIntensity;
}

void OverlayWin32::releaseBackBuffer() {
    releaseFrostCache();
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
    if (!IsWindowVisible(hwnd_)) {
        ShowWindow(hwnd_, SW_SHOWNA);
    }

    if (toastTimer_ > 0.0f) {
        toastTimer_ = std::max(0.0f, toastTimer_ - std::max(0.0f, dt));
    }

    std::memset(dibBits_, 0, static_cast<size_t>(width_) * static_cast<size_t>(height_) * 4);

    const ThemeColors tc = getThemeColors(cfg.theme);

    if (cfg.enableFrostCorners && cfg.frostIntensity > 0.01f) {
        ensureFrostCache(width_, height_, cfg.theme, cfg.frostIntensity);
    } else if (frostCache_) {
        releaseFrostCache();
    }

    {
        Gdiplus::Bitmap frameBmp(width_, height_, width_ * 4, PixelFormat32bppPARGB,
                                 static_cast<BYTE*>(dibBits_));
        Gdiplus::Graphics g(&frameBmp);
        g.SetSmoothingMode(Gdiplus::SmoothingModeAntiAlias);
        g.SetTextRenderingHint(Gdiplus::TextRenderingHintAntiAliasGridFit);

        if (cfg.enableFrostCorners && cfg.frostIntensity > 0.01f && frostCache_) {
            g.DrawImage(frostCache_, 0, 0);
        }
        if (cfg.enableGarlands) {
            drawTopGarland(g, width_, timeSec, tc);
        }
        if (cfg.enableWindowGarlands) {
            drawWindowGarlands(g, sim, timeSec, tc);
        }
        if (cfg.enableSantaSleigh) {
            drawSantaSleigh(g, sim.santa(), timeSec);
        }

        drawWindowSnow(g, sim, tc);
        drawBottomPile(g, sim, cfg, timeSec, tc);
        drawSnowflakes(g, sim, cfg, timeSec, tc);
        drawBrushIndicator(g, cfg);
        drawToast(g, width_, toastMessage_, toastTimer_, toastDuration_);
    }

    GdiFlush();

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

void OverlayWin32::renderToastOnly(int width, int height, float dt) {
    if (!hwnd_) return;

    const int targetW = std::max(1, width);
    const int targetH = std::max(1, height);
    if (targetW != width_ || targetH != height_) {
        if (!ensureBackBuffer(targetW, targetH)) return;
        SetWindowPos(hwnd_, HWND_TOPMOST, 0, 0, targetW, targetH, SWP_NOACTIVATE);
    }
    if (!IsWindowVisible(hwnd_)) {
        ShowWindow(hwnd_, SW_SHOWNA);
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
        drawToast(g, width_, toastMessage_, toastTimer_, toastDuration_);
    }

    GdiFlush();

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

void OverlayWin32::clearAndHide() {
    if (!hwnd_) return;
    if (dibBits_ && memDc_ && width_ > 0 && height_ > 0) {
        std::memset(dibBits_, 0, static_cast<size_t>(width_) * static_cast<size_t>(height_) * 4);
        GdiFlush();
        HDC screenDc = GetDC(nullptr);
        if (screenDc) {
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
    }
    if (IsWindowVisible(hwnd_)) {
        ShowWindow(hwnd_, SW_HIDE);
    }
}

} // namespace nyv
