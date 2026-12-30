// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.items;

import java.math.BigInteger;
import java.util.List;
import java.util.UUID;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;

import com.miaokatze.gtswn.common.util.DeviceTooltip;
import com.miaokatze.gtswn.common.util.FormatUtil;

import gregtech.common.misc.WirelessNetworkManager;

/** 测试硬币物品 */
public class TestCoin extends Item {

    /** 每次操作的 EU 变化量 */
    private static final long EU_AMOUNT = 1_000_000L;

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        java.util.List<String> stateLines = new java.util.ArrayList<>();
        DeviceTooltip.add(stateLines, "gtswn.tooltip.testcoin.state");
        DeviceTooltip.append(stack, lines, "TestCoin", stateLines);
    }

    /**
     * 构造函数：初始化测试硬币的基础属性
     */
    public TestCoin() {
        super();
        // 设置未本地化名称 (Unlocalized Name)，用于关联语言文件
        setUnlocalizedName("TestCoin_GTswn");
        // 设置材质路径 (Texture Name)，指向 assets/gtswn/textures/items/TestCoin_GTswn.png
        setTextureName("gtswn:TestCoin_GTswn");
        // 设置创造模式标签页，使其能在游戏中被玩家获取
        setCreativeTab(CreativeTabs.tabMisc);
        // 设置最大堆叠数量为 64
        setMaxStackSize(64);
    }

    /**
     * 处理右击事件
     */
    @Override
    public ItemStack onItemRightClick(ItemStack aStack, World aWorld, EntityPlayer aPlayer) {
        // 客户端不处理逻辑
        if (aWorld.isRemote) {
            return aStack;
        }

        // 获取玩家 UUID
        UUID playerUUID = aPlayer.getUniqueID();

        // 获取当前无线电网能量
        BigInteger currentEU = WirelessNetworkManager.getUserEU(playerUUID);

        boolean isSneaking = aPlayer.isSneaking();
        BigInteger newEU;

        if (isSneaking) {
            // Shift + 右键：扣除 EU
            BigInteger deduction = BigInteger.valueOf(EU_AMOUNT);
            if (currentEU.compareTo(deduction) < 0) {
                // 能量不足，无法扣除
                aPlayer.addChatMessage(new ChatComponentTranslation("gtswn.chat.testcoin.insufficient"));
                return aStack;
            }
            newEU = currentEU.subtract(deduction);
            aPlayer.addChatMessage(new ChatComponentTranslation("gtswn.chat.testcoin.deducted", EU_AMOUNT));
        } else {
            // 普通右键：增加 EU
            newEU = currentEU.add(BigInteger.valueOf(EU_AMOUNT));
            aPlayer.addChatMessage(new ChatComponentTranslation("gtswn.chat.testcoin.added", EU_AMOUNT));
        }

        // 更新无线电网能量
        WirelessNetworkManager.setUserEU(playerUUID, newEU);

        // 显示当前总能量
        String euFormatted = FormatUtil.formatBigInteger(newEU);
        aPlayer.addChatMessage(new ChatComponentTranslation("gtswn.chat.testcoin.current", euFormatted));

        return aStack;
    }
}
