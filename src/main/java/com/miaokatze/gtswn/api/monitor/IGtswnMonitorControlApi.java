// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.api.monitor;

import java.util.UUID;

/** GTSWN 公开受控交互 API（v1.7.9 引入，v1.7.14 注释口径统一）。 */
public interface IGtswnMonitorControlApi {

    /** 激活指定玩家的电网监控数据集（等价于一个网络信息屏方块在持续请求）。 */
    boolean activateNetworkDataset(UUID owner);

    /** 对指定玩家立即执行一次电网采样（不等 100t 周期，复刻调度器单条采样体）。 */
    boolean requestNetworkSample(UUID owner);
}
