// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.api.monitor;

import java.math.BigInteger;

/** 历史采样点（不可变值对象，v1.7.9 引入，v1.7.14 注释口径统一）。 */
public final class HistorySample {

    /** 采样时的世界 tick */
    public final long tick;

    /** 采样的真实时间戳（System.currentTimeMillis，毫秒） */
    public final long timeMs;

    /** 采样值：电网=EU 存量 / AE=物品或流体数量 */
    public final BigInteger value;

    /** 变化率：电网=EU/t / AE=每 1200 tick（每分钟）变化量 */
    public final double rate;

    public HistorySample(long tick, long timeMs, BigInteger value, double rate) {
        this.tick = tick;
        this.timeMs = timeMs;
        this.value = value == null ? BigInteger.ZERO : value;
        this.rate = rate;
    }
}
