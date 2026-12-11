// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.panel;

import java.util.List;
import java.util.Map;

import net.minecraft.world.World;

/** 信息屏广播端口（B07 = O2-B07 拆环后半）：common.tile → network 的反向边经本接口反转。 */
public interface PanelBroadcastPort {

    /** Routine EU sampling uses per-recipient transport; description/config changes remain normal S35 updates. */
    default void broadcastEULiveData(com.miaokatze.gtswn.common.tile.TileEntityNetworkInfoPanel panel) {
        panel.getWorldObj()
            .markBlockForUpdate(panel.xCoord, panel.yCoord, panel.zCoord);
    }

    /** 向信息屏周围 64 格客户端推送 AE 监控数据（原 TE 内联 sendToAllAround + PacketSyncAEMonitorData， */
    void broadcastAEMonitorData(World world, int x, int y, int z, String chartKey, List<AEMonitorSample> chartSamples,
        Map<String, AEMonitorSample> monitorLatest, Map<String, Double> monitorAvg300s);
}
