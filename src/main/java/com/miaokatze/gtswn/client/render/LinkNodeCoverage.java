// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client.render;

/** Conservative window-space coverage for small, convex quads in a single-sample framebuffer. */
public final class LinkNodeCoverage {

    private static final double MARGIN = 1 / 16D;

    /** Vertices must follow the perimeter in either winding. Only a definite miss returns false. */
    public boolean mayCover(double ax, double ay, double bx, double by, double cx, double cy, double dx, double dy) {
        double minX = Math.min(Math.min(ax, bx), Math.min(cx, dx));
        double maxX = Math.max(Math.max(ax, bx), Math.max(cx, dx));
        double minY = Math.min(Math.min(ay, by), Math.min(cy, dy));
        double maxY = Math.max(Math.max(ay, by), Math.max(cy, dy));
        // Also fail open on invalid projections or coordinates too large for half-pixel steps.
        if (!(maxX - minX <= 8 && maxY - minY <= 8
            && minX >= Integer.MIN_VALUE
            && maxX <= Integer.MAX_VALUE
            && minY >= Integer.MIN_VALUE
            && maxY <= Integer.MAX_VALUE)) return true;

        double firstX = Math.ceil(minX - .5 - MARGIN) + .5;
        double firstY = Math.ceil(minY - .5 - MARGIN) + .5;
        if (firstX > maxX + MARGIN || firstY > maxY + MARGIN) return false;
        for (double y = firstY; y <= maxY + MARGIN; y++) {
            for (double x = firstX; x <= maxX + MARGIN; x++) {
                int winding = possibleWindings(ax, ay, bx, by, x, y) & possibleWindings(bx, by, cx, cy, x, y)
                    & possibleWindings(cx, cy, dx, dy, x, y)
                    & possibleWindings(dx, dy, ax, ay, x, y);
                if (winding != 0) return true;
            }
        }
        return false;
    }

    /** Each bit admits one winding. Expand every edge by the projection of the square around the pixel center. */
    private static int possibleWindings(double ax, double ay, double bx, double by, double x, double y) {
        double ex = bx - ax, ey = by - ay;
        double cross = ex * (y - ay) - ey * (x - ax);
        double tolerance = MARGIN * (Math.abs(ex) + Math.abs(ey)) + 1e-12;
        return cross > tolerance ? 1 : cross < -tolerance ? 2 : 3;
    }
}
