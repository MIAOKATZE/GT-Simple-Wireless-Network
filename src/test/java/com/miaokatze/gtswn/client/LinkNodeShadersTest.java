// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.FloatBuffer;
import java.util.Random;

import org.junit.Test;

import com.miaokatze.gtswn.client.render.LinkNodeVisuals;
import com.miaokatze.gtswn.client.render.LinkNodeVisuals.Cell;
import com.miaokatze.gtswn.client.render.LinkNodeVisuals.Geometry;

public class LinkNodeShadersTest {

    @Test
    public void stripsKeepCellOrderHeightAndUvAcrossSixOrientations() {
        assertEquals(25, LinkNodeShaders.countStrips());
        FloatBuffer data = FloatBuffer.allocate(25 * 6 * 8);
        for (double relief : new double[] { -1, -.65, 0, .65, 1 }) {
            Geometry geometry = new Geometry(.125, relief);
            for (int side = 0; side < 6; side++) {
                data.clear();
                LinkNodeShaders.emit(data, geometry, side, -25, 39, 64);
                assertEquals(data.capacity(), data.position());
                data.flip();
                for (int i = 0; i < 37;) {
                    Cell first = LinkNodeVisuals.CELLS.get(i);
                    int end = LinkNodeShaders.stripEnd(i);
                    for (int j = i; j < end; j++) {
                        Cell c = LinkNodeVisuals.CELLS.get(j);
                        assertEquals(first.q, c.q);
                        assertEquals(first.r + j - i, c.r);
                        assertEquals(first.ring, c.ring);
                        assertEquals(geometry.depth(i), geometry.depth(j), 0);
                    }
                    for (int corner : new int[] { 0, 1, 2, 1, 3, 2 }) {
                        boolean top = corner >= 2;
                        int sign = (corner & 1) == 0 ? -1 : 1;
                        double u = first.surfaceU(sign == 1 ? 0 : 3);
                        double v = LinkNodeVisuals.CELLS.get(top ? end - 1 : i)
                            .surfaceV(top ? 1 : 5);
                        double[] point = LinkNodeVisuals.point(side, u, v, geometry.depth(i));
                        assertEquals((float) (point[0] - 25), data.get(), 0);
                        assertEquals((float) (point[1] + 39), data.get(), 0);
                        assertEquals((float) (point[2] + 64), data.get(), 0);
                        assertEquals(0, data.get(), 0);
                        assertEquals((float) (u + .5), data.get(), 0);
                        assertEquals((float) (v + .5), data.get(), 0);
                        assertEquals(sign, data.get(), 0);
                        assertEquals(top ? end - i : 0, data.get(), 0);
                    }
                    i = end;
                }
                assertEquals(0, data.remaining());
            }
        }
    }

    @Test
    public void shaderCoverageMatchesUnionOfOriginalHexagons() {
        Random random = new Random(81470219);
        for (int i = 0; i < 37;) {
            Cell first = LinkNodeVisuals.CELLS.get(i);
            int end = LinkNodeShaders.stripEnd(i);
            for (int sample = 0; sample < 1000; sample++) {
                double x = random.nextDouble() * 2 - 1, y = random.nextDouble() * (end - i);
                double u = first.u + x * LinkNodeVisuals.CELL_RADIUS;
                double v = first.surfaceV(5) + y * LinkNodeVisuals.CELL_RADIUS * Math.sqrt(3);
                boolean inside = false;
                for (int j = i; j < end; j++) {
                    Cell c = LinkNodeVisuals.CELLS.get(j);
                    boolean hit = true;
                    for (int edge = 0; edge < 6; edge++) {
                        double a = c.surfaceU(edge), b = c.surfaceV(edge);
                        if ((c.surfaceU(edge + 1) - a) * (v - b) < (c.surfaceV(edge + 1) - b) * (u - a)) hit = false;
                    }
                    inside |= hit;
                }
                assertEquals(inside, Math.abs(x) + Math.abs(y - Math.floor(y) - .5) <= 1);
            }
            i = end;
        }
    }

    @Test
    public void particleIndicesPreserveCoreFaceOrderAndLiveQuadDiagonal() {
        int[][] faces = { { 0, 1, 3, 2 }, { 4, 6, 7, 5 }, { 0, 4, 5, 1 }, { 2, 3, 7, 6 }, { 0, 2, 6, 4 },
            { 1, 5, 7, 3 } };
        int index = 0;
        for (int[] face : faces) for (int corner : new int[] { 0, 1, 3, 1, 2, 3 }) {
            assertEquals(face[corner], LinkNodeShaders.CUBE[index++]);
        }
        assertEquals(index, LinkNodeShaders.CUBE.length);
        assertEquals(192, LinkNodeVisualHandler.PARTICLE_LIMIT);
        assertTrue(LinkNodeShaders.CUBE.length / 3 == 12);
    }
}
