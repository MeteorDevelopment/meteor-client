/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.gui.screens.extra;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Anti-aliased 2D primitives. Coordinates are in GUI units, rasterization happens in window pixels
 * so that curves stay smooth at every GUI scale.
 */
final class GlassShapes {
    private GlassShapes() {
    }

    static void roundedRect(GuiGraphicsExtractor graphics, float x, float y, float width, float height, float radius, int color) {
        float scale = begin(graphics);

        int left = Math.round(x * scale);
        int top = Math.round(y * scale);
        int w = Math.round(width * scale);
        int h = Math.round(height * scale);
        float r = Math.min(radius * scale, Math.min(w, h) / 2f);
        int corner = (int) Math.ceil(r);

        for (int row = 0; row < h; row++) {
            if (row == corner && h - corner > corner) {
                // The straight middle section needs only one fill
                graphics.fill(left, top + corner, left + w, top + h - corner, color);
                row = h - corner - 1;
                continue;
            }

            float inset = inset(row, h, r);
            span(graphics, left + inset, left + w - inset, top + row, color);
        }

        end(graphics);
    }

    static void roundedBorder(GuiGraphicsExtractor graphics, float x, float y, float width, float height, float radius, float thickness, int color) {
        float scale = begin(graphics);

        int left = Math.round(x * scale);
        int top = Math.round(y * scale);
        int w = Math.round(width * scale);
        int h = Math.round(height * scale);
        int t = Math.max(1, Math.round(thickness * scale));
        float r = Math.min(radius * scale, Math.min(w, h) / 2f);

        for (int row = 0; row < h; row++) {
            float outer = inset(row, h, r);

            if (row < t || row >= h - t) {
                span(graphics, left + outer, left + w - outer, top + row, color);
                continue;
            }

            float inner = t + inset(row - t, h - 2 * t, Math.max(0, r - t));
            span(graphics, left + outer, left + inner, top + row, color);
            span(graphics, left + w - inner, left + w - outer, top + row, color);
        }

        end(graphics);
    }

    static void circle(GuiGraphicsExtractor graphics, float centerX, float centerY, float radius, int color) {
        roundedRect(graphics, centerX - radius, centerY - radius, radius * 2, radius * 2, radius, color);
    }

    /** A disc with a second, offset disc cut out of it. */
    static void crescent(GuiGraphicsExtractor graphics, float centerX, float centerY, float radius, float cutOffsetX, float cutOffsetY, float cutRadius, int color) {
        float scale = begin(graphics);

        float cx = centerX * scale;
        float cy = centerY * scale;
        float r = radius * scale;
        float cut = cutRadius * scale;

        for (int row = (int) Math.floor(cy - r); row < Math.ceil(cy + r); row++) {
            float dy = row + 0.5f - cy;
            if (Math.abs(dy) >= r) continue;

            float half = (float) Math.sqrt(r * r - dy * dy);
            float cutDy = dy - cutOffsetY * scale;

            if (Math.abs(cutDy) >= cut) {
                span(graphics, cx - half, cx + half, row, color);
                continue;
            }

            float cutHalf = (float) Math.sqrt(cut * cut - cutDy * cutDy);
            float cutX = cx + cutOffsetX * scale;
            span(graphics, cx - half, Math.min(cx + half, cutX - cutHalf), row, color);
            span(graphics, Math.max(cx - half, cutX + cutHalf), cx + half, row, color);
        }

        end(graphics);
    }

    static int withAlpha(int color, float alpha) {
        int a = Math.round((color >>> 24) * Math.clamp(alpha, 0, 1));
        return a << 24 | color & 0xFFFFFF;
    }

    static int mix(int from, int to, float progress) {
        int result = 0;

        for (int shift = 0; shift < 32; shift += 8) {
            int a = from >>> shift & 0xFF;
            int b = to >>> shift & 0xFF;
            result |= Math.round(a + (b - a) * progress) << shift;
        }

        return result;
    }

    private static float begin(GuiGraphicsExtractor graphics) {
        float scale = mc.getWindow().getGuiScale();

        graphics.pose().pushMatrix();
        graphics.pose().scale(1 / scale, 1 / scale);

        return scale;
    }

    private static void end(GuiGraphicsExtractor graphics) {
        graphics.pose().popMatrix();
    }

    private static float inset(int row, int height, float radius) {
        float distance = Math.min(row, height - 1 - row) + 0.5f;
        if (distance >= radius) return 0;

        float dy = radius - distance;
        return radius - (float) Math.sqrt(radius * radius - dy * dy);
    }

    /** Fills one pixel row between two fractional edges, fading the partially covered pixels. */
    private static void span(GuiGraphicsExtractor graphics, float x0, float x1, int row, int color) {
        if (x1 <= x0) return;

        int left = (int) Math.ceil(x0);
        int right = (int) Math.floor(x1);

        if (left > right) {
            graphics.fill(right, row, right + 1, row + 1, withAlpha(color, x1 - x0));
            return;
        }

        if (right > left) graphics.fill(left, row, right, row + 1, color);
        if (left - x0 > 0.05f) graphics.fill(left - 1, row, left, row + 1, withAlpha(color, left - x0));
        if (x1 - right > 0.05f) graphics.fill(right, row, right + 1, row + 1, withAlpha(color, x1 - right));
    }
}
