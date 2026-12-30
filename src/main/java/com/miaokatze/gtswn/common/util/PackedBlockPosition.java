// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.util;

/**
 * Persisted X26:Y12:Z26 positions. The X prefix must remain sortable for wireless range queries.
 * Signed Y values retain their old bits at all playable horizontal coordinates. For Y 2048..4095
 * use reserved Z codes 30500000..33500000, outside Minecraft's +/-30000000 border. The corresponding
 * Z range covers Cubic Chunks' signed 21-bit coordinates and neighboring probes. A migration journal
 * can thus decode high and negative positions without loading either dimension.
 */
public final class PackedBlockPosition {

    public static final int HEIGHT_LIMIT = 4096;
    private static final int Z_OFFSET = 32_000_000;
    private static final int Z_RADIUS = 1_500_000;

    private PackedBlockPosition() {}

    /** Untrusted locators must be rejected before converting them to a persisted position. */
    public static boolean validLocator(int x, int y, int z) {
        int radius = y >= 2048 ? Z_RADIUS : 30_000_000;
        return y >= 0 && y < HEIGHT_LIMIT && x >= -30_000_000 && x <= 30_000_000 && z >= -radius && z <= radius;
    }

    public static long pack(int x, int y, int z) {
        if (y >= 2048 && y < HEIGHT_LIMIT) {
            if (z < -Z_RADIUS || z > Z_RADIUS)
                throw new IllegalArgumentException("High position outside supported Z range");
            z += Z_OFFSET;
        }
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | ((long) (z & 0x3FFFFFF));
    }

    public static int unpackX(long packed) {
        return (int) (packed >> 38);
    }

    public static int unpackY(long packed) {
        int y = (int) ((packed << 26) >> 52);
        return y < 0 && extendedZ((int) packed & 0x3FFFFFF) ? y + HEIGHT_LIMIT : y;
    }

    public static int unpackZ(long packed) {
        int z = (int) ((packed << 38) >> 38);
        return (packed & (1L << 37)) != 0 && extendedZ(z) ? z - Z_OFFSET : z;
    }

    private static boolean extendedZ(int z) {
        return z >= Z_OFFSET - Z_RADIUS && z <= Z_OFFSET + Z_RADIUS;
    }
}
