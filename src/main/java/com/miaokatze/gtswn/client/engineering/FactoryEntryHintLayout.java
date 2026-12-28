// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.client.engineering;

/** Scaled HUD coordinates; reserve the top-right square without querying a minimap implementation. */
public final class FactoryEntryHintLayout {

    private FactoryEntryHintLayout() {}

    public static Bounds topLeft(int screenWidth, int screenHeight, int desiredWidth, Bounds terminal, boolean info) {
        int mapReserve = Math.min(144, screenWidth / 2);
        int width = Math.min(desiredWidth, screenWidth - 16);
        int height = Math.min(34, screenHeight - 16);
        int y = terminal != null && terminal.x < width + 16 ? terminal.bottom() + 6 : 8;
        // GTNH's InGameInfoXML draws its stock text block through scaled row 94 with its location line after the TEXT
        // overlay event.
        if (info) y = Math.max(y, 101);
        if (width + 16 > screenWidth - mapReserve) {
            if (screenWidth - mapReserve >= 128) width = screenWidth - mapReserve - 16;
            else y = Math.max(y, mapReserve + 16);
        }
        return new Bounds(8, Math.min(y, screenHeight - height - 8), width, height);
    }

    public static Bounds place(int screenWidth, int screenHeight, int desiredWidth, Bounds terminal) {
        int margin = 8;
        int mapReserve = Math.min(144, screenWidth / 2);
        int mapLeft = screenWidth - mapReserve - margin;
        int width = Math.max(1, Math.min(desiredWidth, screenWidth - margin * 2));
        int height = Math.min(34, Math.max(1, screenHeight - margin * 2));
        int x = terminal == null ? screenWidth / 2 + margin : terminal.right() + margin;
        int y = 8;
        if (mapLeft - x >= Math.min(112, width)) {
            width = Math.min(width, mapLeft - x);
        } else {
            // Stay below the actual terminal card and left of the reserved map where possible.
            y = terminal == null ? 38 : terminal.bottom() + 6;
            if (mapLeft - margin >= Math.min(112, width)) {
                width = Math.min(width, mapLeft - margin);
                x = margin + Math.max(0, (mapLeft - margin - width) / 2);
            } else {
                x = margin;
                y = Math.max(y, mapReserve + margin * 2);
            }
        }
        x = Math.max(0, Math.min(x, screenWidth - width));
        y = Math.max(0, Math.min(y, screenHeight - height));
        return new Bounds(x, y, width, height);
    }

    public static final class Bounds {

        public final int x, y, width, height;

        public Bounds(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        public int right() {
            return x + width;
        }

        public int bottom() {
            return y + height;
        }
    }
}
