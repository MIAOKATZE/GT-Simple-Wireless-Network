// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.covers;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;

import com.miaokatze.gtswn.common.items.GTSwnCoverDynamoWireless;
import com.miaokatze.gtswn.common.items.GTSwnCoverEnergyWireless;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/** 链路节点覆盖板物品掉落抑制器（v1.6.30，服务端）。 */
public class CoverDropSuppressionHandler {

    /**
     * 取消链路节点覆盖板 EntityItem 的世界生成（仅服务端；客户端镜像事件直接忽略）。
     * Cancel world-join of link-node cover EntityItems (server side only).
     */
    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        // 仅服务端处理 / Server side only
        if (event.world.isRemote) {
            return;
        }
        if (!(event.entity instanceof EntityItem entityItem)) {
            return;
        }
        ItemStack stack = entityItem.getEntityItem();
        // 空栈或无效数量直接放行 / Let empty or invalid stacks pass through
        if (stack == null || stack.stackSize <= 0) {
            return;
        }
        if (stack.getItem() instanceof GTSwnCoverEnergyWireless
            || stack.getItem() instanceof GTSwnCoverDynamoWireless) {
            event.setCanceled(true);
        }
    }
}
