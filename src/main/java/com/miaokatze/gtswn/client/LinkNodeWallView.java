// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import com.miaokatze.gtswn.client.render.LinkNodeCoverage;

/** A filtered mesh only belongs to this exact single-sample view. Moving views always use all six walls. */
final class LinkNodeWallView {

    private final FloatBuffer values = BufferUtils.createFloatBuffer(16);
    private final IntBuffer integers = BufferUtils.createIntBuffer(16);
    private final float[] model = new float[16], projection = new float[16];
    private final double[] transform = new double[16], sx = new double[14], sy = new double[14];
    private final LinkNodeCoverage coverage = new LinkNodeCoverage();
    private int width, height, stable;
    private double minW;

    boolean singleSampleFill() {
        if (GL11.glGetInteger(GL13.GL_SAMPLE_BUFFERS) != 0 || GL11.glIsEnabled(GL11.GL_POLYGON_SMOOTH)) {
            return false;
        }
        integers.clear();
        GL11.glGetInteger(GL11.GL_POLYGON_MODE, integers);
        return integers.get(0) == GL11.GL_FILL && integers.get(1) == GL11.GL_FILL;
    }

    boolean settled(boolean singleSampleFill) {
        if (!singleSampleFill) {
            stable = 0;
            return false;
        }
        integers.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, integers);
        // Integer viewport offsets translate the sampling grid by whole pixels.
        return observe(
            integers.get(2),
            integers.get(3),
            read(GL11.GL_MODELVIEW_MATRIX, model) | read(GL11.GL_PROJECTION_MATRIX, projection));
    }

    private boolean read(int key, float[] target) {
        values.clear();
        GL11.glGetFloat(key, values);
        boolean changed = false;
        for (int i = 0; i < 16; i++) {
            float value = values.get(i);
            changed |= value != target[i];
            target[i] = value;
        }
        return changed;
    }

    private boolean observe(int w, int h, boolean changed) {
        if (changed || w != width || h != height) {
            width = w;
            height = h;
            stable = 0;
        }
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192) return false;
        if (stable < 24) {
            if (++stable < 24) return false;
            if (GL11.glGetInteger(GL11.GL_SUBPIXEL_BITS) < 5) {
                stable = 0;
                return false;
            }
            DeviceTerminalLabelLayout.combine(model, projection, transform);
            // Keep a margin for float matrix rounding even with zoom or an unusually large viewport.
            minW = Math.max(4, Math.max(scale(0) * w, scale(1) * h) / 1024);
        }
        return true;
    }

    private double scale(int axis) {
        return Math.abs(transform[axis]) + Math.abs(transform[4 + axis]) + Math.abs(transform[8 + axis]);
    }

    /** Project the same float coordinates as the uploaded mesh. Leave near or highly magnified geometry intact. */
    boolean project(double[] wall, int x, int y, int z) {
        double[] m = transform;
        for (int i = 0; i < 14; i++) {
            double px = (float) (wall[3 * i] + x), py = (float) (wall[3 * i + 1] + y),
                pz = (float) (wall[3 * i + 2] + z);
            double w = m[3] * px + m[7] * py + m[11] * pz + m[15];
            if (!(w > minW)) return false;
            sx[i] = (1 + (m[0] * px + m[4] * py + m[8] * pz + m[12]) / w) * width * .5;
            sy[i] = (1 + (m[1] * px + m[5] * py + m[9] * pz + m[13]) / w) * height * .5;
        }
        return true;
    }

    boolean mayCover(int edge) {
        int a = edge * 2;
        return coverage.mayCover(sx[a], sy[a], sx[a + 2], sy[a + 2], sx[a + 3], sy[a + 3], sx[a + 1], sy[a + 1]);
    }
}
