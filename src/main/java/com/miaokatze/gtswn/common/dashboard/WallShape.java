// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.dashboard;

import java.util.ArrayList;
import java.util.List;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** Bounded flood on one plane. The count equals the bounding area iff every cell is present. */
public final class WallShape<T> {

    public interface Plane<T> {

        T get(int u, int v);
    }

    public final List<T> members = new ArrayList<>();
    public int left, top, right, bottom;

    public int width() {
        return right - left + 1;
    }

    public int height() {
        return bottom - top + 1;
    }

    private static final int[] X = { -1, 1, 0, 0 }, Y = { 0, 0, -1, 1 };

    public static <T> WallShape<T> scan(Plane<T> plane) {
        WallShape<T> shape = new WallShape<>();
        LongOpenHashSet seen = new LongOpenHashSet();
        it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue queue = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
        queue.enqueue(0);
        seen.add(0);
        while (!queue.isEmpty()) {
            long key = queue.dequeueLong();
            int x = (int) (key >> 32), y = (int) key;
            T cell = plane.get(x, y);
            if (cell == null) continue;
            shape.members.add(cell);
            shape.left = Math.min(shape.left, x);
            shape.top = Math.min(shape.top, y);
            shape.right = Math.max(shape.right, x);
            shape.bottom = Math.max(shape.bottom, y);
            if (shape.width() > 64 || shape.height() > 64) return null;
            for (int i = 0; i < 4; i++) {
                long next = ((long) (x + X[i]) << 32) | ((y + Y[i]) & 0xffffffffL);
                if (seen.add(next)) queue.enqueue(next);
            }
        }
        return shape.members.size() == shape.width() * shape.height() ? shape : null;
    }
}
