// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.waila;

import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.tile.networking.TileCableBus;
import cpw.mods.fml.common.event.FMLInterModComms;
import mcp.mobius.waila.api.IWailaDataProvider;
import mcp.mobius.waila.api.IWailaRegistrar;

/** WAILA 集成入口（v1.6.2，软依赖）。 */
public final class WailaIntegration {

    private WailaIntegration() {}

    /**
     * WAILA 回调注册（由 WAILA 经 IMC 反射调用）。
     * 为量子节点注册 body 提供器（状态文本）与 NBT 提供器（服务端数据同步）。
     */
    public static void callbackRegister(IWailaRegistrar registrar) {
        final IWailaDataProvider provider = new QuantumNodeWailaDataProvider();
        registrar.registerBodyProvider(provider, TileEntityNetworkQuantumNode.class);
        registrar.registerNBTProvider(provider, TileEntityNetworkQuantumNode.class);
        registrar.registerBodyProvider(provider, TileCableBus.class);
        registrar.registerNBTProvider(provider, TileCableBus.class);
    }

    /** 发送 IMC 注册消息（仅在 Loader.isModLoaded("Waila") 为真时调用） */
    public static void init() {
        FMLInterModComms.sendMessage("Waila", "register", WailaIntegration.class.getName() + ".callbackRegister");
    }
}
