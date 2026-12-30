// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

/** 锚点坐标值类型（维度 + x/y/z 四字段，全等语义）。 */
public final class AnchorKey {

    private final int dimension;
    private final int x;
    private final int y;
    private final int z;

    public AnchorKey(int dimension, int x, int y, int z) {
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** 锚点维度 ID */
    public int getDimension() {
        return this.dimension;
    }

    /** 锚点 X 坐标 */
    public int getX() {
        return this.x;
    }

    /** 锚点 Y 坐标 */
    public int getY() {
        return this.y;
    }

    /** 锚点 Z 坐标 */
    public int getZ() {
        return this.z;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof AnchorKey)) {
            return false;
        }
        AnchorKey other = (AnchorKey) obj;
        return this.dimension == other.dimension && this.x == other.x && this.y == other.y && this.z == other.z;
    }

    @Override
    public int hashCode() {
        int result = this.dimension;
        result = 31 * result + this.x;
        result = 31 * result + this.y;
        result = 31 * result + this.z;
        return result;
    }

    @Override
    public String toString() {
        return "AnchorKey[" + this.dimension + "," + this.x + "," + this.y + "," + this.z + "]";
    }
}
