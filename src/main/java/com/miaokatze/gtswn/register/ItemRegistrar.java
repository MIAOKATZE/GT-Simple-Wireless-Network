// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.register;

import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Device_Info_Terminal;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.GTswn_Cover_Dynamo_Wireless;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.GTswn_Cover_Energy_Wireless;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.ME_Network_Quantum_Terminal;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Portable_Wireless_Network_Monitor;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Quantum_Incorporation_Anchor;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.TestCoin;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Energy_Tap;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Link_Anchor;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;

/**
 * 物品注册器
 * 负责模组内所有普通物品（非机器方块）的注册与初始化逻辑
 */
public class ItemRegistrar {

    /**
     * 初始化并注册所有物品
     */
    public static void init() {
        BlockRegistrar.init();
        registerTestCoin();
        registerPortableWirelessNetworkMonitor();
        registerMENetworkQuantumTerminal();
        Quantum_Incorporation_Anchor
            .setAndRegister(com.miaokatze.gtswn.common.items.ItemQuantumIncorporationAnchor::new);
        com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Network_Teleport_Anchor
            .setAndRegister(com.miaokatze.gtswn.common.items.ItemNetworkTeleportAnchor::new);
        Wireless_Link_Anchor.setAndRegister(
            () -> new Item().setUnlocalizedName("WirelessLinkAnchor_GTswn")
                .setTextureName("gtswn:Wireless_Link_Anchor")
                .setCreativeTab(CreativeTabs.tabMisc));
        registerDeviceInfoTerminal();
        registerWirelessEnergyTap();
        registerGTswnCoverEnergyWireless();
        registerGTswnCoverDynamoWireless();
    }

    /**
     * 注册测试硬币（测试环境道具：右键 +100万 EU，Shift+右键 -100万 EU）
     */
    private static void registerTestCoin() {
        TestCoin.setAndRegister(com.miaokatze.gtswn.common.items.TestCoin::new);
    }

    /**
     * 注册便携式无线网络监测终端
     */
    private static void registerPortableWirelessNetworkMonitor() {
        Portable_Wireless_Network_Monitor
            .setAndRegister(com.miaokatze.gtswn.common.items.PortableWirelessNetworkMonitor::new);
    }

    /**
     * 注册 ME 网络量子终端（T1 存根：仅注册，手势逻辑 T3 实现）
     */
    private static void registerMENetworkQuantumTerminal() {
        ME_Network_Quantum_Terminal.setAndRegister(com.miaokatze.gtswn.common.items.ItemNetworkQuantumTerminal::new);
    }

    /**
     * 注册设备信息终端（阶段 A：物品+NBT 偏好+机器绑定；扫描/GUI 阶段 C-E 实现）
     */
    private static void registerDeviceInfoTerminal() {
        Device_Info_Terminal.setAndRegister(com.miaokatze.gtswn.common.items.ItemDeviceInfoTerminal::new);
    }

    /**
     * 注册无线能量分接器
     */
    private static void registerWirelessEnergyTap() {
        Wireless_Energy_Tap.setAndRegister(com.miaokatze.gtswn.common.items.WirelessEnergyTap::new);
    }

    /**
     * 注册GTswn无线能量覆盖板
     */
    private static void registerGTswnCoverEnergyWireless() {
        GTswn_Cover_Energy_Wireless.setAndRegister(com.miaokatze.gtswn.common.items.GTSwnCoverEnergyWireless::new);
    }

    /**
     * 注册GTswn无线动力覆盖板
     */
    private static void registerGTswnCoverDynamoWireless() {
        GTswn_Cover_Dynamo_Wireless.setAndRegister(com.miaokatze.gtswn.common.items.GTSwnCoverDynamoWireless::new);
    }
}
