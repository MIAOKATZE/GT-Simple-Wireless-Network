// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.common.quantum;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.ForgeDirection;

import appeng.api.implementations.parts.IPartCable;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartItem;
import appeng.api.parts.PartItemStack;
import appeng.parts.networking.PartQuartzFiber;

/** Remove only the old cable slot and quartz fiber, using AE2's normal break drops. */
public final class QuantumNodePartMigration {

    private QuantumNodePartMigration() {}

    /** Validate each stored slot, and recover only a historical cable that occupied the center. */
    static void prepareNativeParts(NBTTagCompound parts, NBTTagList pending) {
        for (Object key : parts.func_150296_c()) {
            if (!isNativePartField((String) key))
                throw new IllegalArgumentException("Unknown legacy container field " + key);
        }
        for (ForgeDirection side : ForgeDirection.values()) {
            String definition = "def:" + side.ordinal();
            String extra = "extra:" + side.ordinal();
            if (!parts.hasKey(definition) && !parts.hasKey(extra)) continue;
            ItemStack stack = QuantumLegacyNodeMigration
                .requireStack(QuantumLegacyNodeMigration.requireCompound(parts, definition), definition);
            NBTTagCompound state = QuantumLegacyNodeMigration.requireCompound(parts, extra);
            if (stack.stackSize != 1 || !(stack.getItem() instanceof IPartItem factory))
                throw new IllegalArgumentException("Invalid legacy part at " + definition);
            if (side == ForgeDirection.UNKNOWN) {
                IPart center = factory.createPartFromItemStack(stack);
                if (!(center instanceof IPartCable) || center instanceof QuantumNodePart)
                    throw new IllegalArgumentException("Unknown legacy center at " + definition);
                center.readFromNBT(state);
                List<ItemStack> drops = new ArrayList<>();
                collectDrops(center, drops);
                for (ItemStack drop : drops) pending.appendTag(drop.writeToNBT(new NBTTagCompound()));
            }
        }
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            String key = "facade:" + side.ordinal();
            if (parts.hasKey(key))
                QuantumLegacyNodeMigration.requireStack(QuantumLegacyNodeMigration.requireCompound(parts, key), key);
        }
    }

    private static boolean isNativePartField(String key) {
        if ("hasRedstone".equals(key)) return true;
        for (ForgeDirection side : ForgeDirection.values()) {
            int index = side.ordinal();
            if (key.equals("def:" + index) || key.equals("extra:" + index)) return true;
            if (side != ForgeDirection.UNKNOWN && key.equals("facade:" + index)) return true;
        }
        return false;
    }

    /** The legacy block remains manually breakable before it has had a server tick to convert. */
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

    public static NBTTagCompound stripConflicts(NBTTagCompound saved, List<ItemStack> recovered) {
        NBTTagCompound result = (NBTTagCompound) saved.copy();
        for (ForgeDirection side : ForgeDirection.values()) {
            String definitionKey = "def:" + side.ordinal();
            if (!result.hasKey(definitionKey)) continue;
            ItemStack stack = ItemStack.loadItemStackFromNBT(result.getCompoundTag(definitionKey));
            if (stack == null) continue;
            IPart part = stack.getItem() instanceof IPartItem
                ? ((IPartItem) stack.getItem()).createPartFromItemStack(stack.copy())
                : null;
            if (side != ForgeDirection.UNKNOWN && !(part instanceof PartQuartzFiber)) continue;
            // Instantiate only the removed part's saved state. Every remaining side definition
            // and inventory is still read exactly once by the original CableBusContainer.
            if (part != null) {
                part.readFromNBT(result.getCompoundTag("extra:" + side.ordinal()));
                collectDrops(part, recovered);
            } else {
                recovered.add(stack.copy());
            }
            result.removeTag(definitionKey);
            result.removeTag("extra:" + side.ordinal());
        }
        return result;
    }

    public static void collectDrops(IPart part, List<ItemStack> recovered) {
        ItemStack stack = part.getItemStack(PartItemStack.Break);
        if (stack != null) recovered.add(stack.copy());
        List<ItemStack> contents = new ArrayList<>();
        part.getDrops(contents, false);
        for (ItemStack content : contents) {
            if (content != null) recovered.add(content.copy());
        }
    }
}
