// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.recipe;

import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Device_Info_Terminal;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.ME_Network_Quantum_Terminal;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Network_Info_Panel;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Network_Info_Panel_Extender;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Network_Teleport_Anchor;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Portable_Wireless_Network_Monitor;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Quantum_Incorporation_Anchor;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Energy_Monitor;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Energy_Tap;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Link_Anchor;
import static com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Wireless_Link_Dynamo_Hatch;
import static gregtech.api.util.GTRecipeConstants.AssemblyLine;
import static gregtech.api.util.GTRecipeConstants.RESEARCH_ITEM;
import static gregtech.api.util.GTRecipeConstants.SCANNING;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;

import com.miaokatze.gtswn.common.api.enums.GTSWNItemList;
import com.miaokatze.gtswn.main.GTSimpleWirelessNetwork;

import appeng.api.AEApi;
import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.enums.TierEU;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.recipe.Scanning;
import gtPlusPlus.core.material.MaterialsAlloy;

/**
 * GTSWN 模组工作台合成配方注册器
 * <p>
 * 负责注册所有使用工作台（Crafting Table）的合成配方
 */
public class CraftingRecipes {

    /** 工作台合成配方总数，仅用于注册汇总日志的分母 */
    private static final int RECIPE_TOTAL = 7;

    /**
     * 初始化所有工作台合成配方
     * <p>
     * 建议在 postInit 阶段调用
     */
    public static void init() {
        registerAllRecipes();
        WirelessStorageRecipes.register();
        registerQuantumIncorporationAnchorRecipe();
        registerNetworkTeleportAnchorRecipe();
        GTValues.RA.stdBuilder()
            .itemInputs(
                Quantum_Incorporation_Anchor.get(1),
                Network_Teleport_Anchor.get(1),
                ItemList.Field_Generator_LV.get(1))
            .itemOutputs(Wireless_Link_Anchor.get(1))
            .duration(200)
            .eut(TierEU.RECIPE_LV)
            .addTo(RecipeMaps.assemblerRecipes);
        GTValues.RA.stdBuilder()
            .itemInputs(Wireless_Link_Anchor.get(16), ItemList.Hatch_Energy_LV.get(1))
            .itemOutputs(Wireless_Link_Dynamo_Hatch.get(1))
            .duration(600)
            .eut(TierEU.RECIPE_LV)
            .addTo(RecipeMaps.assemblerRecipes);
    }

    /** Runs at the end of GT postload, before consumers can index the native assembly-line recipes. */
    public static void registerMatrixInputRecipes() {
        for (boolean fluid : new boolean[] { false, true }) {
            GTValues.RA.stdBuilder()
                .metadata(RESEARCH_ITEM, (fluid ? Network_Teleport_Anchor : Quantum_Incorporation_Anchor).get(1))
                .metadata(SCANNING, new Scanning(60 * 20, TierEU.RECIPE_LuV))
                .itemInputs(
                    (fluid ? ItemList.Hatch_Input_LuV : ItemList.Hatch_Input_Bus_LuV).get(1),
                    new Object[] { OrePrefixes.circuit.get(Materials.LuV), 8 },
                    AEApi.instance()
                        .definitions()
                        .blocks()
                        .iface()
                        .maybeStack(1)
                        .get(),
                    AEApi.instance()
                        .definitions()
                        .materials()
                        .cardSpeed()
                        .maybeStack(4)
                        .get(),
                    Quantum_Incorporation_Anchor.get(16),
                    Quantum_Incorporation_Anchor.get(16),
                    Network_Teleport_Anchor.get(16),
                    Network_Teleport_Anchor.get(16))
                .fluidInputs(MaterialsAlloy.INDALLOY_140.getFluidStack(576), Materials.Lubricant.getFluid(1152))
                .itemOutputs(
                    (fluid ? com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Matrix_Grouped_Fluid_Input_ME
                        : com.miaokatze.gtswn.common.api.enums.GTSWNItemList.Matrix_Grouped_Item_Input_ME).get(1))
                .duration(30 * 20)
                .eut(TierEU.RECIPE_LuV)
                .addTo(AssemblyLine);
            ItemStack source = (fluid ? GTSWNItemList.Matrix_Grouped_Fluid_Input_ME
                : GTSWNItemList.Matrix_Grouped_Item_Input_ME).get(1);
            GTValues.RA.stdBuilder()
                .metadata(RESEARCH_ITEM, source)
                .metadata(SCANNING, new Scanning(120 * 20, TierEU.RECIPE_ZPM))
                .itemInputs(
                    source,
                    GTOreDictUnificator.get(OrePrefixes.circuit, Materials.ZPM, 4),
                    ItemList.Emitter_ZPM.get(2),
                    ItemList.Sensor_ZPM.get(2),
                    GTOreDictUnificator.get(OrePrefixes.plate, Materials.NaquadahAlloy, 8),
                    GTOreDictUnificator.get(OrePrefixes.cableGt04, Materials.VanadiumGallium, 4),
                    Quantum_Incorporation_Anchor.get(16),
                    Quantum_Incorporation_Anchor.get(16),
                    Network_Teleport_Anchor.get(16),
                    Network_Teleport_Anchor.get(16))
                .fluidInputs(MaterialsAlloy.INDALLOY_140.getFluidStack(1152), Materials.Lubricant.getFluid(1152))
                .itemOutputs(
                    (fluid ? GTSWNItemList.Matrix_Grouped_Fluid_Input_Mirror_ME
                        : GTSWNItemList.Matrix_Grouped_Item_Input_Mirror_ME).get(1))
                .duration(60 * 20)
                .eut(TierEU.RECIPE_ZPM)
                .addTo(AssemblyLine);
        }
    }

    private static void registerNetworkTeleportAnchorRecipe() {
        GTValues.RA.stdBuilder()
            .itemInputs(
                ItemList.Circuit_Board_Coated_Basic.get(1),
                ItemList.Emitter_LV.get(1),
                ItemList.Sensor_LV.get(1),
                GTOreDictUnificator.get(OrePrefixes.plate, Materials.PulsatingIron, 2),
                new ItemStack(Items.ender_pearl, 1),
                GTOreDictUnificator.get(OrePrefixes.wireFine, Materials.Copper, 4))
            .itemOutputs(Network_Teleport_Anchor.get(16))
            .duration(200)
            .eut(TierEU.RECIPE_LV)
            .addTo(RecipeMaps.assemblerRecipes);
    }

    /** LV assembler recipe: one batch supplies sixteen successful incorporations. */
    private static void registerQuantumIncorporationAnchorRecipe() {
        GTValues.RA.stdBuilder()
            .itemInputs(
                ItemList.Circuit_Board_Coated_Basic.get(1),
                ItemList.Emitter_LV.get(1),
                ItemList.Sensor_LV.get(1),
                GTOreDictUnificator.get(OrePrefixes.plate, Materials.Steel, 2),
                new ItemStack(Items.ender_pearl, 1),
                GTOreDictUnificator.get(OrePrefixes.wireFine, Materials.Copper, 4))
            .itemOutputs(Quantum_Incorporation_Anchor.get(16))
            .duration(200)
            .eut(TierEU.RECIPE_LV)
            .addTo(RecipeMaps.assemblerRecipes);
        GTSimpleWirelessNetwork.LOG.info("[配方] 量子并入锚点 LV 组装机配方已注册：每次产出 16 个。");
    }

    /**
     * 注册所有配方
     * <p>
     * 注册顺序与配方内容不变；逐件回执合并为方法体最后一句的带数量汇总。
     */
    private static void registerAllRecipes() {
        GameRegistry.addRecipe(new MonitorBatteryRecipe());
        int registered = 0;
        // 便携无线监测终端
        if (addPortableMonitorRecipe()) {
            registered++;
        }
        // 无线能量监视器（工作台版）
        if (addWirelessEnergyMonitorRecipe()) {
            registered++;
        }
        // 无线网络链路终端
        if (addWirelessEnergyTapRecipe()) {
            registered++;
        }
        if (addNetworkInfoPanelRecipe()) {
            registered++;
        }
        if (addNetworkInfoPanelExtenderRecipe()) {
            registered++;
        }
        // ME 网络量子终端
        if (addQuantumTerminalRecipe()) {
            registered++;
        }
        // 设备信息终端
        if (addDeviceInfoTerminalRecipe()) {
            registered++;
        }
        GTSimpleWirelessNetwork.LOG.info(
            "[配方] 工作台合成配方注册完成：" + RECIPE_TOTAL
                + " 条中成功 "
                + registered
                + " 条、跳过 "
                + (RECIPE_TOTAL - registered)
                + " 条。");
    }

    /**
     * 添加便携无线监测终端的合成配方
     * <p>
     * 合成表：
     * LV接收器 | 钢外壳 | LV接收器
     * LV接收器 | 玻璃板 | LV接收器
     * 钢螺丝 | 钢外壳 | 钢螺丝
     */
    private static boolean addPortableMonitorRecipe() {
        // 获取原材料
        ItemStack lvReceiver = ItemList.Sensor_LV.get(1); // LV接收器
        ItemStack steelPlate = GTOreDictUnificator.get(OrePrefixes.plate, Materials.Steel, 1); // 钢外壳
        ItemStack steelScrew = GTOreDictUnificator.get(OrePrefixes.screw, Materials.Steel, 1); // 钢螺丝
        ItemStack glassPane = new ItemStack(Blocks.glass_pane, 1, 0); // 原版玻璃板

        // 使用 Forge 的 ShapedOreRecipe 添加合成配方
        net.minecraftforge.oredict.ShapedOreRecipe recipe = new net.minecraftforge.oredict.ShapedOreRecipe(
            Portable_Wireless_Network_Monitor.get(1),
            "ABC",
            "ADC",
            "EBE",
            'A',
            lvReceiver,
            'B',
            steelPlate,
            'C',
            lvReceiver,
            'D',
            glassPane,
            'E',
            steelScrew);

        CraftingManager.getInstance()
            .getRecipeList()
            .add(recipe);

        return true;
    }

    /**
     * 添加无线网络链路终端的合成配方
     * <p>
     * 合成表：
     * LV发射器 | 钢外壳 | LV发射器
     * LV发射器 | 玻璃板 | LV发射器
     * 钢螺丝 | 钢外壳 | 钢螺丝
     */
    private static boolean addWirelessEnergyTapRecipe() {
        // 获取原材料
        ItemStack lvEmitter = ItemList.Emitter_LV.get(1); // LV发射器
        ItemStack steelPlate = GTOreDictUnificator.get(OrePrefixes.plate, Materials.Steel, 1); // 钢外壳
        ItemStack steelScrew = GTOreDictUnificator.get(OrePrefixes.screw, Materials.Steel, 1); // 钢螺丝
        ItemStack glassPane = new ItemStack(Blocks.glass_pane, 1, 0); // 原版玻璃板

        // 使用 Forge 的 ShapedOreRecipe 添加合成配方
        net.minecraftforge.oredict.ShapedOreRecipe recipe = new net.minecraftforge.oredict.ShapedOreRecipe(
            Wireless_Energy_Tap.get(1),
            "ABC",
            "ADC",
            "EBE",
            'A',
            lvEmitter,
            'B',
            steelPlate,
            'C',
            lvEmitter,
            'D',
            glassPane,
            'E',
            steelScrew);

        CraftingManager.getInstance()
            .getRecipeList()
            .add(recipe);

        return true;
    }

    /**
     * 添加无线能量监视器的合成配方
     * <p>
     * 合成表（与便携版类似，但中间改为 LV 机械外壳）：
     * LV接收器 | 钢外壳 | LV接收器
     * LV接收器 | LV机械外壳 | LV接收器
     * 钢螺丝 | 钢外壳 | 钢螺丝
     */
    private static boolean addWirelessEnergyMonitorRecipe() {
        // 获取原材料
        ItemStack lvReceiver = ItemList.Sensor_LV.get(1); // LV接收器
        ItemStack steelPlate = GTOreDictUnificator.get(OrePrefixes.plate, Materials.Steel, 1); // 钢外壳
        ItemStack steelScrew = GTOreDictUnificator.get(OrePrefixes.screw, Materials.Steel, 1); // 钢螺丝
        ItemStack lvHull = ItemList.Hull_LV.get(1); // LV机械外壳

        // 使用 Forge 的 ShapedOreRecipe 添加合成配方
        net.minecraftforge.oredict.ShapedOreRecipe recipe = new net.minecraftforge.oredict.ShapedOreRecipe(
            Wireless_Energy_Monitor.get(1),
            "ABC",
            "ADC",
            "EBE",
            'A',
            lvReceiver,
            'B',
            steelPlate,
            'C',
            lvReceiver,
            'D',
            lvHull,
            'E',
            steelScrew);

        CraftingManager.getInstance()
            .getRecipeList()
            .add(recipe);

        return true;
    }

    /**
     * 添加网络信息屏的合成配方
     * <p>
     * 合成表（四角=LV传感器，十字=玻璃块，中心=无线能量监视器(MTE)）：
     * LV传感器 | 玻璃块 | LV传感器
     * 玻璃块 | 无线能量监视器(MTE) | 玻璃块
     * LV传感器 | 玻璃块 | LV传感器
     */
    private static boolean addNetworkInfoPanelRecipe() {
        ItemStack lvSensor = ItemList.Sensor_LV.get(1); // LV传感器（接收器）
        // 原版玻璃块：通配符meta(32767=WILDCARD_VALUE)接受普通玻璃+染色玻璃
        // 不用 GTOreDictUnificator.get(OrePrefixes.glass, Materials.Glass, 1)，因 glass 是 selfReferencing 自引用前缀会返回 null
        ItemStack glass = new ItemStack(Blocks.glass, 1, 32767);

        net.minecraftforge.oredict.ShapedOreRecipe recipe = new net.minecraftforge.oredict.ShapedOreRecipe(
            Network_Info_Panel.get(1),
            "SGS",
            "GDG",
            "SGS",
            'S',
            lvSensor,
            'G',
            glass,
            'D',
            Wireless_Energy_Monitor.get(1)); // 中心材料：无线能量监视器(MTE)

        CraftingManager.getInstance()
            .getRecipeList()
            .add(recipe);

        return true;
    }

    /**
     * 添加网络信息拓展屏的合成配方
     * <p>
     * 合成表（四角=LV接收器，十字=玻璃块，中心=电脑屏幕覆盖板）：
     * LV接收器 | 玻璃块 | LV接收器
     * 玻璃块 | 电脑屏幕覆盖板 | 玻璃块
     * LV接收器 | 玻璃块 | LV接收器
     * <p>
     * 输出 2 个拓展屏
     */
    private static boolean addNetworkInfoPanelExtenderRecipe() {
        ItemStack lvReceiver = ItemList.Sensor_LV.get(1); // LV接收器
        // 原版玻璃块：通配符meta(32767=WILDCARD_VALUE)接受普通玻璃+染色玻璃
        // 不用 GTOreDictUnificator.get(OrePrefixes.glass, Materials.Glass, 1)，因 glass 是 selfReferencing 自引用前缀会返回 null
        ItemStack glass = new ItemStack(Blocks.glass, 1, 32767);
        ItemStack screen = ItemList.Cover_Screen.get(1); // 电脑屏幕覆盖板

        net.minecraftforge.oredict.ShapedOreRecipe recipe = new net.minecraftforge.oredict.ShapedOreRecipe(
            Network_Info_Panel_Extender.get(2),
            "RGR",
            "GSG",
            "RGR",
            'R',
            lvReceiver,
            'G',
            glass,
            'S',
            screen);

        CraftingManager.getInstance()
            .getRecipeList()
            .add(recipe);

        return true;
    }

    /**
     * 添加设备信息终端的合成配方
     * <p>
     * 合成表：
     * LV传感器 | 钢板 | LV传感器
     * LV发射器 | 玻璃板 | LV发射器
     * 钢板 | 末影珍珠 | 钢板
     */
    private static boolean addDeviceInfoTerminalRecipe() {
        ItemStack lvSensor = ItemList.Sensor_LV.get(1); // LV传感器
        ItemStack lvEmitter = ItemList.Emitter_LV.get(1); // LV发射器
        ItemStack steelPlate = GTOreDictUnificator.get(OrePrefixes.plate, Materials.Steel, 1); // 钢板
        ItemStack glassPane = new ItemStack(Blocks.glass_pane, 1, 0); // 原版玻璃板
        ItemStack enderPearl = new ItemStack(Items.ender_pearl, 1, 0); // 末影珍珠

        net.minecraftforge.oredict.ShapedOreRecipe recipe = new net.minecraftforge.oredict.ShapedOreRecipe(
            Device_Info_Terminal.get(1),
            "ABA",
            "CDC",
            "BEB",
            'A',
            lvSensor,
            'B',
            steelPlate,
            'C',
            lvEmitter,
            'D',
            glassPane,
            'E',
            enderPearl);

        CraftingManager.getInstance()
            .getRecipeList()
            .add(recipe);

        return true;
    }

    /**
     * 添加 ME 网络量子终端的合成配方
     * <p>
     * 合成表（十字结构，中心 C = AE2 控制器）：
     * 福鲁伊克斯方块 | GT metaitem.01:32680 | 福鲁伊克斯方块
     * GT metaitem.01:32680 | AE2 控制器 | GT metaitem.01:32680
     * 福鲁伊克斯方块 | GT metaitem.01:32680 | 福鲁伊克斯方块
     * <p>
     * 材料引用遵循 plan/crafting_20260727_094902.java 参考配方：
     * AE2 方块经 GameRegistry.findItem 解耦（项目无 AE2 方块 OreDict 先例），
     * GT metaitem.01:32680 经 findItem + meta（动态注册 meta，无 ItemList 静态映射）。
     */
    private static boolean addQuantumTerminalRecipe() {
        // A = AE2 福鲁伊克斯方块（appliedenergistics2:tile.BlockFluix）
        Item fluixItem = GameRegistry.findItem("appliedenergistics2", "tile.BlockFluix");
        // B = GT metaitem.01:32680（gregtech:gt.metaitem.01 的 meta 32680）
        Item gtMetaItem = GameRegistry.findItem("gregtech", "gt.metaitem.01");
        // C = AE2 控制器（appliedenergistics2:tile.BlockController）
        Item controllerItem = GameRegistry.findItem("appliedenergistics2", "tile.BlockController");

        // 防御性校验：AE2/GT 未加载时 findItem 返回 null，跳过注册避免 NPE
        if (fluixItem == null || gtMetaItem == null || controllerItem == null) {
            GTSimpleWirelessNetwork.LOG.warn("[配方] ME 网络量子终端合成配方注册跳过：AE2/GT 物品缺失");
            return false;
        }

        ItemStack fluix = new ItemStack(fluixItem, 1, 0);
        ItemStack gtComponent = new ItemStack(gtMetaItem, 1, 32680);
        ItemStack controller = new ItemStack(controllerItem, 1, 0);

        net.minecraftforge.oredict.ShapedOreRecipe recipe = new net.minecraftforge.oredict.ShapedOreRecipe(
            ME_Network_Quantum_Terminal.get(1),
            "ABA",
            "BCB",
            "ABA",
            'A',
            fluix,
            'B',
            gtComponent,
            'C',
            controller);

        CraftingManager.getInstance()
            .getRecipeList()
            .add(recipe);
        return true;
    }
}
