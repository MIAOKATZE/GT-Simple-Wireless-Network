// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import appeng.api.parts.PartItemStack;

/** Return attached parts and contents using AE2's normal break drops. */
public final class QuantumNodePartDrops {

    private QuantumNodePartDrops() {}

    /** Manual removal may release attached contents without converting the old block. */
    public static void collectLegacyDrops(NBTTagCompound parts, List<ItemStack> drops) {
        for (ForgeDirection side : ForgeDirection.values()) {
            ItemStack definition = ItemStack.loadItemStackFromNBT(parts.getCompoundTag("def:" + side.ordinal()));
            if (definition != null) {
                try {
                    IPart part = definition.getItem() instanceof IPartItem factory
                        ? factory.createPartFromItemStack(definition.copy())
                        : null;
                    if (part == null) drops.add(definition);
                    else {
                        part.readFromNBT(parts.getCompoundTag("extra:" + side.ordinal()));
                        List<ItemStack> contents = new ArrayList<>();
                        collectDrops(part, contents);
                        drops.addAll(contents);
                    }
                } catch (RuntimeException unavailable) {
                    drops.add(definition);
                }
            }
            if (side != ForgeDirection.UNKNOWN) {
                ItemStack facade = ItemStack.loadItemStackFromNBT(parts.getCompoundTag("facade:" + side.ordinal()));
                if (facade != null) drops.add(facade);
            }
        }
    }

    private static void collectDrops(IPart part, List<ItemStack> recovered) {
        ItemStack stack = part.getItemStack(PartItemStack.Break);
        if (stack != null) recovered.add(stack.copy());
        List<ItemStack> contents = new ArrayList<>();
        part.getDrops(contents, false);
        for (ItemStack content : contents) {
            if (content != null) recovered.add(content.copy());
        }
    }
}
