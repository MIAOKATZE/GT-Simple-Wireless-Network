// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.api.monitor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 一个时间窗口的历史样本序列（不可变值对象，v1.7.9 引入，v1.7.14 注释口径统一）。 */
public final class HistoryWindow {

    /** 窗口编号（0-7 依次为 5 分钟 / 1 小时 / 8 小时 / 24 小时 / 7 天 / 1 个月 / 3 个月 / 1 年） */
    public final int windowId;

    /** 窗口内样本（旧→新，最多 61 点，不可变） */
    public final List<HistorySample> samples;

    public HistoryWindow(int windowId, List<HistorySample> samples) {
        this.windowId = windowId;
        List<HistorySample> copy = new ArrayList<>(samples);
        if (copy.size() > 61) {
            copy = new ArrayList<>(copy.subList(copy.size() - 61, copy.size()));
        }
        this.samples = Collections.unmodifiableList(copy);
    }
}
