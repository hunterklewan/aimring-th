#include "target_overlay.h"

#include <algorithm>
#include <cstdio>

namespace aimbuddy {

namespace {

/// Darkness of the halo under each outline.
constexpr int kHaloAlpha = 170;

/// Extra width of the halo on each side of the outline, in pixels.
constexpr float kHaloExtra = 1.5f;

/// A locked target is drawn this much thicker than the others.
constexpr float kLockedThicknessScale = 1.6f;

/// The same colour with its alpha scaled by `opacity` (0 to 1).
ImU32 withOpacity(ImU32 color, float opacity) {
    const float alpha = static_cast<float>((color >> IM_COL32_A_SHIFT) & 0xFF) * std::clamp(opacity, 0.0f, 1.0f);
    return (color & ~IM_COL32_A_MASK) | (static_cast<ImU32>(alpha) << IM_COL32_A_SHIFT);
}

ImU32 haloColor(float opacity) { return IM_COL32(0, 0, 0, static_cast<int>(kHaloAlpha * opacity)); }

/// A round/elliptical ring around a target, drawn twice: a wide dark halo, then the coloured ring.
void haloRing(ImDrawList* list, ImVec2 center, ImVec2 radius, ImU32 color, float thickness, float opacity) {
    list->AddEllipse(center, radius, haloColor(opacity), 0.0f, 64, thickness + 2.0f * kHaloExtra);
    list->AddEllipse(center, radius, color, 0.0f, 64, thickness);
}

/// A small diamond marking the aim point, dark underneath so it reads on any background.
void aimMarker(ImDrawList* list, float x, float y, ImU32 color, float radius, float opacity) {
    const ImVec2 outer[4] = {{x, y - radius}, {x + radius, y}, {x, y + radius}, {x - radius, y}};
    list->AddConvexPolyFilled(outer, 4, haloColor(opacity));
    const float inner = radius - 1.5f;
    const ImVec2 filled[4] = {{x, y - inner}, {x + inner, y}, {x, y + inner}, {x - inner, y}};
    list->AddConvexPolyFilled(filled, 4, color);
}

}  // namespace

void TargetOverlay::draw(ImDrawList* list, const TrackView* views, int count, const ModelProfile& profile,
                         const TargetStyle& style) {
    for (int i = 0; i < count; ++i) {
        const TrackView& body = views[i];
        if (profile.roleOf(body.classId) != ClassRole::kBody || body.opacity <= 0.0f) {
            continue;
        }
        const bool locked = body.id == style.lockedTrackId;
        const float thickness = locked ? style.thickness * kLockedThicknessScale : style.thickness;
        const ImU32 color = withOpacity(style.color, body.opacity);
        const float inset = style.gap + thickness * 0.5f;

        // Targets are in display pixels; the overlay window may start a few pixels in from the display corner.
        const float centerX = body.centerX - style.origin.x;
        const float centerY = body.centerY - style.origin.y;
        const ImVec2 radius(body.width * 0.5f + inset, body.height * 0.5f + inset);
        haloRing(list, ImVec2(centerX, centerY), radius, color, thickness, body.opacity);

        if (style.showAimPoint) {
            const AimPoint aim = chooseAimPoint(body, findHeadFor(body, views, count, profile), style.aimZone);
            aimMarker(list, aim.x - style.origin.x, aim.y - style.origin.y, color, locked ? 7.0f : 5.0f, body.opacity);
        }
        if (style.showScore) {
            char label[16];
            std::snprintf(label, sizeof(label), "%d%%", static_cast<int>(body.score * 100.0f + 0.5f));
            const ImVec2 size = ImGui::CalcTextSize(label);
            const ImVec2 position(centerX - size.x * 0.5f, centerY - body.height * 0.5f - inset - size.y - 3.0f);
            list->AddText(ImVec2(position.x + 1.0f, position.y + 1.0f), withOpacity(IM_COL32(0, 0, 0, 220), body.opacity), label);
            list->AddText(position, color, label);
        }
    }
}

}  // namespace aimbuddy
