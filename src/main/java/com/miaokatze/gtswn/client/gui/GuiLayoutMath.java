// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

import java.util.function.ToIntFunction;

/**
 * Pure-Java (headless, LWJGL/Minecraft-free) GUI layout, scrollbar, clipping, color, and text-truncation math helpers.
 */
public final class GuiLayoutMath {

    private GuiLayoutMath() {}

    public static int clamp(int value, int min, int max) {
        if (min >= max) return min;
        return Math.max(min, Math.min(max, value));
    }

    public static long clamp(long value, long min, long max) {
        if (min >= max) return min;
        return Math.max(min, Math.min(max, value));
    }

    public static double clamp01(double value) {
        if (!Double.isFinite(value) || value <= 0.0) return 0.0;
        if (value >= 1.0) return 1.0;
        return value;
    }

    /** Integer scrollbar thumb length, always in {@code [0, max(0, trackSize)]}. */
    public static int thumbSize(int trackSize, int visibleCount, int totalCount, int minThumb) {
        if (trackSize <= 0) return 0;
        int safeTotal = Math.max(1, totalCount);
        int safeVisible = Math.max(0, Math.min(safeTotal, visibleCount));
        int floor = clamp(minThumb, 0, trackSize);
        long proportional = (long) trackSize * (long) safeVisible / (long) safeTotal;
        return (int) clamp(proportional, floor, trackSize);
    }

    /** Integer scrollbar thumb start coordinate, always keeping {@code [offset, offset + thumbSize]} inside track. */
    public static int thumbOffset(int trackStart, int trackSize, int thumbSize, int scrollOffset, int maxScroll) {
        if (trackSize <= 0) return trackStart;
        int safeThumb = clamp(thumbSize, 0, trackSize);
        int travel = trackSize - safeThumb;
        if (travel <= 0 || maxScroll <= 0) return trackStart;
        int clampedScroll = clamp(scrollOffset, 0, maxScroll);
        long delta = (long) travel * (long) clampedScroll / (long) maxScroll;
        return trackStart + (int) clamp(delta, 0L, travel);
    }

    /** Double-precision scrollbar thumb length, finite and always in {@code [0, max(0, trackSize)]}. */
    public static double thumbSizeDouble(double trackSize, double contentSize, double minThumb) {
        if (!Double.isFinite(trackSize) || trackSize <= 0.0) return 0.0;
        double safeContent = (!Double.isFinite(contentSize) || contentSize <= 0.0) ? trackSize
            : Math.max(trackSize, contentSize);
        double safeMin = (!Double.isFinite(minThumb) || minThumb <= 0.0) ? 0.0 : Math.min(trackSize, minThumb);
        double proportional = trackSize * (trackSize / safeContent);
        if (!Double.isFinite(proportional)) return trackSize;
        return Math.min(trackSize, Math.max(safeMin, proportional));
    }

    /**
     * Double-precision scrollbar thumb start coordinate, finite and always within
     * {@code [trackStart, trackStart + travel]}.
     */
    public static double thumbOffsetDouble(double trackStart, double trackSize, double thumbSize, double scrollOffset,
        double maxScroll) {
        if (!Double.isFinite(trackStart)) return 0.0;
        if (!Double.isFinite(trackSize) || trackSize <= 0.0) return trackStart;
        double safeThumb = (!Double.isFinite(thumbSize) || thumbSize <= 0.0) ? 0.0 : Math.min(trackSize, thumbSize);
        double travel = trackSize - safeThumb;
        if (travel <= 0.0 || !Double.isFinite(maxScroll) || maxScroll <= 0.0) return trackStart;
        double ratio = (!Double.isFinite(scrollOffset)) ? 0.0 : clamp01(scrollOffset / maxScroll);
        return trackStart + travel * ratio;
    }

    /**
     * Converts a logical GUI rect into OpenGL framebuffer scissor coordinates {@code [x, y, width, height]},
     * rounding outward and clamping strictly within {@code [0, displayWidth] x [0, displayHeight]}.
     */
    public static int[] scissorBox(int x, int y, int w, int h, double scaleFactor, int displayWidth,
        int displayHeight) {
        int safeDisplayW = Math.max(0, displayWidth);
        int safeDisplayH = Math.max(0, displayHeight);
        if (!Double.isFinite(scaleFactor) || scaleFactor <= 0.0 || w <= 0 || h <= 0) {
            return new int[] { 0, 0, 0, 0 };
        }
        int x0 = clamp((int) Math.floor(x * scaleFactor), 0, safeDisplayW);
        int x1 = clamp((int) Math.ceil(((long) x + (long) w) * scaleFactor), 0, safeDisplayW);
        int y0 = clamp(safeDisplayH - (int) Math.ceil(((long) y + (long) h) * scaleFactor), 0, safeDisplayH);
        int y1 = clamp(safeDisplayH - (int) Math.floor(y * scaleFactor), 0, safeDisplayH);
        return new int[] { x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0) };
    }

    /** Intersects two integer rectangles, returning {@code [x, y, width, height]} with non-negative size. */
    public static int[] intersectRect(int ax, int ay, int aw, int ah, int bx, int by, int bw, int bh) {
        if (aw <= 0 || ah <= 0 || bw <= 0 || bh <= 0) return new int[] { 0, 0, 0, 0 };
        long left = Math.max((long) ax, (long) bx);
        long top = Math.max((long) ay, (long) by);
        long right = Math.min((long) ax + (long) aw, (long) bx + (long) bw);
        long bottom = Math.min((long) ay + (long) ah, (long) by + (long) bh);
        if (right <= left || bottom <= top) return new int[] { 0, 0, 0, 0 };
        return new int[] { (int) left, (int) top, (int) (right - left), (int) (bottom - top) };
    }

    public static int alpha(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    public static int red(int color) {
        return (color >> 16) & 0xFF;
    }

    public static int green(int color) {
        return (color >> 8) & 0xFF;
    }

    public static int blue(int color) {
        return color & 0xFF;
    }

    public static int packArgb(int a, int r, int g, int b) {
        return (clamp(a, 0, 255) << 24) | (clamp(r, 0, 255) << 16) | (clamp(g, 0, 255) << 8) | clamp(b, 0, 255);
    }

    public static int withAlpha(int rgb, double alpha01) {
        int a = (int) Math.round(clamp01(alpha01) * 255.0);
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    /** Linear RGB interpolation producing an opaque ARGB color, clamping fraction into {@code [0, 1]}. */
    public static int mixRgb(int from, int to, double fraction) {
        double t = clamp01(fraction);
        int r = (int) Math.round(red(from) * (1.0 - t) + red(to) * t);
        int g = (int) Math.round(green(from) * (1.0 - t) + green(to) * t);
        int b = (int) Math.round(blue(from) * (1.0 - t) + blue(to) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** Rec. 709 perceived luminance in {@code [0, 255]}. */
    public static double luminance(int rgb) {
        return 0.2126 * red(rgb) + 0.7152 * green(rgb) + 0.0722 * blue(rgb);
    }

    /**
     * Truncates text to fit within {@code maxWidth} using {@code suffix}, preserving leading and inline
     * Minecraft {@code §} formatting code pairs and never splitting UTF-16 surrogate pairs.
     */
    public static String ellipsis(String text, int maxWidth, String suffix, ToIntFunction<String> widthMeasurer) {
        if (text == null || text.isEmpty() || maxWidth <= 0 || widthMeasurer == null) return "";
        if (widthMeasurer.applyAsInt(text) <= maxWidth) return text;
        String safeSuffix = suffix == null ? "" : suffix;
        int leadingEnd = 0;
        while (leadingEnd + 1 < text.length() && text.charAt(leadingEnd) == '§') {
            leadingEnd = text.offsetByCodePoints(leadingEnd + 1, 1);
        }
        String initial = text.substring(0, leadingEnd) + safeSuffix;
        String best = widthMeasurer.applyAsInt(initial) <= maxWidth ? initial : "";
        StringBuilder prefix = new StringBuilder();
        for (int index = 0; index < text.length();) {
            int next;
            if (text.charAt(index) == '§') {
                if (index + 1 == text.length()) break;
                next = text.offsetByCodePoints(index + 1, 1);
            } else {
                next = text.offsetByCodePoints(index, 1);
            }
            prefix.append(text, index, next);
            String visible = prefix.toString();
            if (widthMeasurer.applyAsInt(visible) > maxWidth) break;
            String candidate = visible + safeSuffix;
            if (widthMeasurer.applyAsInt(candidate) <= maxWidth) best = candidate;
            index = next;
        }
        return best;
    }
}
