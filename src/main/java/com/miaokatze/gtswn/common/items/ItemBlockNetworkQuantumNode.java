// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.items;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.util.DeviceTooltip;
import com.miaokatze.gtswn.config.Config;

import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import appeng.parts.PartPlacement;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** Retains the original item identity and places the node in the native cable bus. */
public class ItemBlockNetworkQuantumNode extends ItemBlock implements IPartItem {

    public ItemBlockNetworkQuantumNode(Block block) {
        super(block);
    }

    @Override
    public IPart createPartFromItemStack(ItemStack stack) {
        return stack != null && stack.getItem() == this ? new QuantumNodePart(this) : null;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world, int x, int y, int z, int side,
        float hitX, float hitY, float hitZ) {
        ForgeDirection direction = ForgeDirection.getOrientation(side);
        return stack.stackSize > 0 && direction != ForgeDirection.UNKNOWN
            && PartPlacement.placeItemPart(stack, player, world, x, y, z, direction);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public boolean func_150936_a(World world, int x, int y, int z, int side, EntityPlayer player, ItemStack stack) {
        // The ordinary ItemBlock preview rejects a multipart host when only its center is free.
        return stack.stackSize > 0 && ForgeDirection.getOrientation(side) != ForgeDirection.UNKNOWN;
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List<String> lines, boolean advanced) {
        DeviceTooltip.state(lines);
        DeviceTooltip.add(lines, "gtswn.tooltip.quantum_node.item_state");
        DeviceTooltip.description(lines, "gtswn.tooltip.quantum_node.description", "gtswn.tooltip.quantum_node.loaded");
        lines.add(
            StatCollector
                .translateToLocalFormatted("gtswn.tooltip.quantum_node.power", Config.quantumNodeIdlePowerUsage));
        DeviceTooltip.controls(
            lines,
            "gtswn.tooltip.quantum_node.usage.place",
            "gtswn.tooltip.quantum_node.usage.status",
            "gtswn.tooltip.quantum_node.usage.remove");
        DeviceTooltip.finish(lines);
    }
}
