// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.gui;

/** One coordinate space for native GuiScreen input, rendering and framebuffer clipping. */
public final class GuiCanvas {

    public final float scale;
    public final int width, height;

    public GuiCanvas(int screenWidth, int screenHeight, int panelWidth, int panelHeight) {
        this(screenWidth, screenHeight, panelWidth, panelHeight, 1f);
    }

    /** Shrink the entire fitted canvas while preserving one coordinate space for all controls. */
    public GuiCanvas(int screenWidth, int screenHeight, int panelWidth, int panelHeight, float sizeFactor) {
        scale = Math.max(
            .01f,
            sizeFactor * Math.min(
                1f,
                Math.min(
                    Math.max(1, screenWidth - 16) / (float) panelWidth,
                    Math.max(1, screenHeight - 16) / (float) panelHeight)));
        width = (int) Math.floor(screenWidth / (double) scale);
        height = (int) Math.floor(screenHeight / (double) scale);
    }

    public int mouse(int screenCoordinate) {
        return (int) Math.floor(screenCoordinate / (double) scale);
    }

    /** Pixel edges round outward, then clamp to the actual framebuffer. */
    public int[] scissor(int x, int y, int w, int h, int guiFactor, int displayWidth, int displayHeight) {
        return GuiLayoutMath.scissorBox(x, y, w, h, guiFactor * (double) scale, displayWidth, displayHeight);
    }
}
