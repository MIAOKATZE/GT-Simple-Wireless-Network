// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.register;

import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Energy_Monitor;
import static com.miaokatze.gtswn.common.api.enums.MetaTileEntityID.WIRELESS_ENERGY_MONITOR;

import net.minecraft.util.StatCollector;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.common.api.enums.MetaTileEntityID;
import com.miaokatze.gtswn.common.assembly.MatrixFluidInputHatch;
import com.miaokatze.gtswn.common.assembly.MatrixItemInputBus;
import com.miaokatze.gtswn.common.machine.MTEWirelessEnergyMonitor;
import com.miaokatze.gtswn.common.machine.WirelessLinkDynamoHatch;
import com.miaokatze.gtswn.common.resonance.MTEResonanceArray;

import gregtech.api.GregTechAPI;

/**
 * 标准机器注册器
 * 继承自 MachineRegistrar，负责具体定义并注册模组内的标准单方块机器。
 */
public class StandardMachineRegistrar extends MachineRegistrar {

    /**
     * 设置机器的注册项
     * 在此处定义每台机器的 ID、名称、本地化显示名以及对应的物品索引
     */
    @Override
    protected void setupRegistrations() {
        // Validate the whole fixed ID set before any constructor mutates GT's global registry.
        for (MetaTileEntityID entry : MetaTileEntityID.values()) {
            if (entry.ID < 0 || entry.ID >= GregTechAPI.METATILEENTITIES.length
                || GregTechAPI.METATILEENTITIES[entry.ID] != null) {
                throw new IllegalStateException(
                    "GTSWN MetaTileEntity ID unavailable: " + entry.ID + " (" + entry + ")");
            }
        }
        // 注册 LV 等级无线能量监视器 (Tier 1)
        registerMachine(
            () -> new MTEWirelessEnergyMonitor(
                WIRELESS_ENERGY_MONITOR.ID,
                "gtswn.wireless_energy_monitor",
                StatCollector.translateToLocal("gtswn.machine.wireless_monitor")),
            Wireless_Energy_Monitor);
        registerMachine(
            () -> new WirelessLinkDynamoHatch(
                MetaTileEntityID.WIRELESS_LINK_DYNAMO_HATCH.ID,
                "gtswn.wireless_link_dynamo_hatch",
                StatCollector.translateToLocal("gtswn.machine.wireless_link_dynamo_hatch")),
            GTSWNItemList.Wireless_Link_Dynamo_Hatch);
        registerMachine(
            () -> new MatrixItemInputBus(
                MetaTileEntityID.MATRIX_GROUPED_ITEM_INPUT_ME.ID,
                "gtswn.matrix_grouped_item_input_me",
                StatCollector.translateToLocal("gtswn.matrix.item.name")),
            GTSWNItemList.Matrix_Grouped_Item_Input_ME);
        registerMachine(
            () -> new MatrixFluidInputHatch(
                MetaTileEntityID.MATRIX_GROUPED_FLUID_INPUT_ME.ID,
                "gtswn.matrix_grouped_fluid_input_me",
                StatCollector.translateToLocal("gtswn.matrix.fluid.name")),
            GTSWNItemList.Matrix_Grouped_Fluid_Input_ME);
        registerMachine(
            () -> new MatrixItemInputBus(
                MetaTileEntityID.MATRIX_GROUPED_ITEM_INPUT_MIRROR_ME.ID,
                "gtswn.matrix_grouped_item_input_mirror_me",
                StatCollector.translateToLocal("gtswn.matrix.item.mirror.name"),
                true),
            GTSWNItemList.Matrix_Grouped_Item_Input_Mirror_ME);
        registerMachine(
            () -> new MatrixFluidInputHatch(
                MetaTileEntityID.MATRIX_GROUPED_FLUID_INPUT_MIRROR_ME.ID,
                "gtswn.matrix_grouped_fluid_input_mirror_me",
                StatCollector.translateToLocal("gtswn.matrix.fluid.mirror.name"),
                true),
            GTSWNItemList.Matrix_Grouped_Fluid_Input_Mirror_ME);
        registerMachine(
            () -> new MTEResonanceArray(
                MetaTileEntityID.RESONANCE_ARRAY.ID,
                "gtswn.resonance_array",
                StatCollector.translateToLocal("gtswn.machine.resonance_array")),
            GTSWNItemList.Resonance_Array);
    }
}
