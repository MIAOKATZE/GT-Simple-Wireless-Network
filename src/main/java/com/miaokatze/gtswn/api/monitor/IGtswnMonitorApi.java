// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.api.monitor;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.world.World;

/** GTSWN 公开只读监控 API（v1.7.9 引入，v1.7.14 新增 getNetworkAverageEut 并统一注释口径）。 */
public interface IGtswnMonitorApi {

    /** 查询指定玩家无线电网的最新快照（最新一次采样点）。 */
    Optional<NetworkSnapshot> getNetworkSnapshot(UUID owner);

    /** 查询指定玩家电网历史的某一时间窗口（8 级窗口之一）。 */
    Optional<HistoryWindow> getNetworkHistory(UUID owner, int windowId);

    /** 查询指定玩家电网在某一时间窗口内的平均 EU/t（v1.7.14 新增）。 */
    Optional<Double> getNetworkAverageEut(UUID owner, int windowId);

    /** 查询指定网络信息屏的 AE 监视快照（全部已存系列的最新数量、实际跨度平均速率及 legacy 标记）。 */
    Optional<AEMonitorSnapshot> getAEMonitorSnapshot(World panelWorld, String panelKey);

    /** 查询指定信息屏某个被监视 key（物品/流体）在某一时间窗口的历史。 */
    Optional<HistoryWindow> getAEMonitorHistory(World panelWorld, String panelKey, String subKey, int windowId);
}
