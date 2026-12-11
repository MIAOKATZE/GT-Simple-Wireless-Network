// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.ToIntFunction;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

/**
 * Pure-Java (headless, LWJGL/Minecraft-free) Wave 6B Stream D property proofs for {@link GuiLayoutMath}
 * clamping, scrollbar geometry, scissor/rect clipping, color packing/interpolation, and formatting-safe truncation.
 */
public class Wave6BClientUtilPropertyTest {

    private static final ToIntFunction<String> MONOSPACE_MEASURER = text -> {
        if (text == null || text.isEmpty()) return 0;
        int width = 0;
        for (int i = 0; i < text.length();) {
            if (text.charAt(i) == '§' && i + 1 < text.length()) {
                i += 2;
                continue;
            }
            i = text.offsetByCodePoints(i, 1);
            width += 6;
        }
        return width;
    };

    @Provide
    Arbitrary<Double> anyDoubles() {
        return Arbitraries.oneOf(
            Arbitraries.of(
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                -1e9,
                -1.0,
                -0.0,
                0.0,
                0.5,
                1.0,
                1e9),
            Arbitraries.doubles().between(-1e6, 1e6));
    }

    @Provide
    Arbitrary<String> mcFormattedStrings() {
        Arbitrary<String> token = Arbitraries.of(
            "a",
            "Z",
            "0",
            " ",
            "§a",
            "§l",
            "§r",
            "§",
            "机",
            "⚡",
            "\uD83D\uDE80");
        return token.list()
            .ofMinSize(0)
            .ofMaxSize(32)
            .map(parts -> String.join("", parts));
    }

    @Property(tries = 200)
    void intClampIsBoundedAndIdempotent(@ForAll int value, @ForAll int min, @ForAll int max) {
        int clamped = GuiLayoutMath.clamp(value, min, max);
        int expectedLo = min;
        int expectedHi = Math.max(min, max);
        assertTrue(clamped >= expectedLo && clamped <= expectedHi);
        assertEquals(clamped, GuiLayoutMath.clamp(clamped, min, max));
    }

    @Property(tries = 200)
    void longClampIsBoundedAndIdempotent(@ForAll long value, @ForAll long min, @ForAll long max) {
        long clamped = GuiLayoutMath.clamp(value, min, max);
        long expectedLo = min;
        long expectedHi = Math.max(min, max);
        assertTrue(clamped >= expectedLo && clamped <= expectedHi);
        assertEquals(clamped, GuiLayoutMath.clamp(clamped, min, max));
    }

    @Property(tries = 200)
    void clamp01IsFiniteBoundedAndIdempotent(@ForAll("anyDoubles") double value) {
        double clamped = GuiLayoutMath.clamp01(value);
        assertTrue(Double.isFinite(clamped));
        assertTrue(clamped >= 0.0 && clamped <= 1.0);
        assertEquals(clamped, GuiLayoutMath.clamp01(clamped));
    }

    @Property(tries = 200)
    void intScrollbarThumbAlwaysStaysWithinTrack(
        @ForAll @IntRange(min = -500, max = 500) int trackStart,
        @ForAll @IntRange(min = -50, max = 2000) int trackSize,
        @ForAll @IntRange(min = -20, max = 2000) int visibleCount,
        @ForAll @IntRange(min = -20, max = 5000) int totalCount,
        @ForAll @IntRange(min = -10, max = 200) int minThumb,
        @ForAll @IntRange(min = -500, max = 5000) int scrollOffset,
        @ForAll @IntRange(min = -50, max = 5000) int maxScroll) {

        int thumb = GuiLayoutMath.thumbSize(trackSize, visibleCount, totalCount, minThumb);
        int offset = GuiLayoutMath.thumbOffset(trackStart, trackSize, thumb, scrollOffset, maxScroll);

        assertTrue(thumb >= 0, "thumb size must be non-negative");
        if (trackSize <= 0) {
            assertEquals(0, thumb);
            assertEquals(trackStart, offset);
        } else {
            assertTrue(thumb <= trackSize, "thumb size must not exceed track");
            assertTrue(offset >= trackStart, "thumb start must not precede trackStart");
            assertTrue(offset + thumb <= trackStart + trackSize, "thumb end must not exceed track end");
        }
    }

    @Property(tries = 200)
    void doubleScrollbarThumbIsFiniteAndWithinTrack(
        @ForAll("anyDoubles") double trackStart,
        @ForAll("anyDoubles") double trackSize,
        @ForAll("anyDoubles") double contentSize,
        @ForAll("anyDoubles") double minThumb,
        @ForAll("anyDoubles") double scrollOffset,
        @ForAll("anyDoubles") double maxScroll) {

        double thumb = GuiLayoutMath.thumbSizeDouble(trackSize, contentSize, minThumb);
        double offset = GuiLayoutMath.thumbOffsetDouble(trackStart, trackSize, thumb, scrollOffset, maxScroll);

        assertTrue(Double.isFinite(thumb), "thumb size must be finite");
        assertTrue(Double.isFinite(offset), "thumb offset must be finite");
        assertTrue(thumb >= 0.0, "thumb size must be non-negative");
        if (Double.isFinite(trackStart) && Double.isFinite(trackSize) && trackSize > 0.0) {
            assertTrue(thumb <= trackSize + 1e-9);
            assertTrue(offset >= trackStart - 1e-9);
            assertTrue(offset + thumb <= trackStart + trackSize + 1e-6);
        }
    }

    @Property(tries = 200)
    void scissorBoxNeverNegativeAndClampedToDisplay(
        @ForAll @IntRange(min = -1000, max = 3000) int x,
        @ForAll @IntRange(min = -1000, max = 3000) int y,
        @ForAll @IntRange(min = -200, max = 3000) int w,
        @ForAll @IntRange(min = -200, max = 3000) int h,
        @ForAll("anyDoubles") double scaleFactor,
        @ForAll @IntRange(min = -50, max = 4096) int displayWidth,
        @ForAll @IntRange(min = -50, max = 2160) int displayHeight) {

        int[] box = GuiLayoutMath.scissorBox(x, y, w, h, scaleFactor, displayWidth, displayHeight);
        assertEquals(4, box.length);
        int safeW = Math.max(0, displayWidth);
        int safeH = Math.max(0, displayHeight);
        assertTrue(box[0] >= 0 && box[1] >= 0);
        assertTrue(box[2] >= 0 && box[3] >= 0);
        assertTrue(box[0] + box[2] <= safeW);
        assertTrue(box[1] + box[3] <= safeH);
    }

    @Property(tries = 200)
    void intersectRectIsCommutativeIdempotentAndNonNegative(
        @ForAll @IntRange(min = -500, max = 500) int ax,
        @ForAll @IntRange(min = -500, max = 500) int ay,
        @ForAll @IntRange(min = -100, max = 500) int aw,
        @ForAll @IntRange(min = -100, max = 500) int ah,
        @ForAll @IntRange(min = -500, max = 500) int bx,
        @ForAll @IntRange(min = -500, max = 500) int by,
        @ForAll @IntRange(min = -100, max = 500) int bw,
        @ForAll @IntRange(min = -100, max = 500) int bh) {

        int[] ab = GuiLayoutMath.intersectRect(ax, ay, aw, ah, bx, by, bw, bh);
        int[] ba = GuiLayoutMath.intersectRect(bx, by, bw, bh, ax, ay, aw, ah);
        assertEquals(ab[0], ba[0]);
        assertEquals(ab[1], ba[1]);
        assertEquals(ab[2], ba[2]);
        assertEquals(ab[3], ba[3]);
        assertTrue(ab[2] >= 0 && ab[3] >= 0);

        int[] idem = GuiLayoutMath.intersectRect(ab[0], ab[1], ab[2], ab[3], bx, by, bw, bh);
        assertEquals(ab[0], idem[0]);
        assertEquals(ab[1], idem[1]);
        assertEquals(ab[2], idem[2]);
        assertEquals(ab[3], idem[3]);
    }

    @Property(tries = 200)
    void colorPackingAndInterpolationPreserveInvariants(
        @ForAll int c1,
        @ForAll int c2,
        @ForAll("anyDoubles") double fraction) {

        int repacked = GuiLayoutMath.packArgb(
            GuiLayoutMath.alpha(c1),
            GuiLayoutMath.red(c1),
            GuiLayoutMath.green(c1),
            GuiLayoutMath.blue(c1));
        assertEquals(c1, repacked);

        int mixed = GuiLayoutMath.mixRgb(c1, c2, fraction);
        assertEquals(255, GuiLayoutMath.alpha(mixed));
        assertEquals(0xFF000000 | (c1 & 0x00FFFFFF), GuiLayoutMath.mixRgb(c1, c2, 0.0));
        assertEquals(0xFF000000 | (c2 & 0x00FFFFFF), GuiLayoutMath.mixRgb(c1, c2, 1.0));

        double lum = GuiLayoutMath.luminance(c1);
        assertTrue(Double.isFinite(lum) && lum >= 0.0 && lum <= 255.0001);

        int withAlpha = GuiLayoutMath.withAlpha(c1, fraction);
        assertEquals(c1 & 0x00FFFFFF, withAlpha & 0x00FFFFFF);
        assertTrue(GuiLayoutMath.alpha(withAlpha) >= 0 && GuiLayoutMath.alpha(withAlpha) <= 255);
    }

    @Property(tries = 200)
    void ellipsisRespectsMaxWidthAndPreservesValidUtf16(
        @ForAll("mcFormattedStrings") String text,
        @ForAll @IntRange(min = -10, max = 160) int maxWidth) {

        String result = GuiLayoutMath.ellipsis(text, maxWidth, "...", MONOSPACE_MEASURER);
        if (maxWidth <= 0 || text.isEmpty()) {
            assertEquals("", result);
            return;
        }
        assertTrue(
            MONOSPACE_MEASURER.applyAsInt(result) <= maxWidth,
            "truncated width must not exceed maxWidth");
        if (MONOSPACE_MEASURER.applyAsInt(text) <= maxWidth) {
            assertEquals(text, result);
        }
        // Verify no broken surrogate pairs were created.
        for (int i = 0; i < result.length(); i++) {
            char ch = result.charAt(i);
            if (Character.isHighSurrogate(ch)) {
                assertTrue(i + 1 < result.length() && Character.isLowSurrogate(result.charAt(i + 1)));
                i++;
            } else {
                assertFalse(Character.isLowSurrogate(ch));
            }
        }
    }
}
