// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.device;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.baubles.TerminalBaubles;
import com.miaokatze.gtswn.common.items.ItemDeviceInfoTerminal;

/** Actual main-inventory / accessory location, using the existing negative accessory-slot convention. */
public final class DeviceTerminalSource {

    private DeviceTerminalSource() {}

    public static boolean validSlot(int slot) {
        return slot >= 0 && slot < 36 || slot <= -2;
    }

    public static ItemStack stack(EntityPlayer player, int slot) {
        if (slot >= 0 && slot < Math.min(36, player.inventory.mainInventory.length))
            return player.inventory.mainInventory[slot];
        int accessory = -slot - 2;
        IInventory inventory = slot <= -2 ? TerminalBaubles.inventory(player) : null;
        return inventory != null && accessory >= 0 && accessory < inventory.getSizeInventory()
            ? inventory.getStackInSlot(accessory)
            : null;
    }

    public static int location(EntityPlayer player, ItemStack terminal) {
        if (terminal == null) return -1;
        for (int slot = 0; slot < Math.min(36, player.inventory.mainInventory.length); slot++)
            if (player.inventory.mainInventory[slot] == terminal) return slot;
        IInventory accessories = TerminalBaubles.inventory(player);
        if (accessories != null) for (int slot = 0; slot < accessories.getSizeInventory(); slot++)
            if (accessories.getStackInSlot(slot) == terminal) return -slot - 2;
        return -1;
    }

    public static int find(EntityPlayer player, UUID terminal, boolean heldOnly) {
        if (terminal == null) return -1;
        if (heldOnly) return matches(player.getHeldItem(), terminal) ? player.inventory.currentItem : -1;
        for (int slot = 0; slot < Math.min(36, player.inventory.mainInventory.length); slot++)
            if (matches(player.inventory.mainInventory[slot], terminal)) return slot;
        IInventory accessories = TerminalBaubles.inventory(player);
        if (accessories != null) for (int slot = 0; slot < accessories.getSizeInventory(); slot++)
            if (matches(accessories.getStackInSlot(slot), terminal)) return -slot - 2;
        return -1;
    }

    public static ItemStack findStack(EntityPlayer player, UUID requested, boolean allowAnyWhenNull) {
        if (player == null) return null;
        if (requested == null && !allowAnyWhenNull) return null;
        ItemStack held = player.getHeldItem();
        if (matchesOrAny(held, requested, allowAnyWhenNull)) return held;
        for (int slot = 0; slot < Math.min(36, player.inventory.mainInventory.length); slot++) {
            ItemStack stack = player.inventory.mainInventory[slot];
            if (matchesOrAny(stack, requested, allowAnyWhenNull)) return stack;
        }
        IInventory accessories = TerminalBaubles.inventory(player);
        if (accessories != null) {
            for (int slot = 0; slot < accessories.getSizeInventory(); slot++) {
                ItemStack stack = accessories.getStackInSlot(slot);
                if (matchesOrAny(stack, requested, allowAnyWhenNull)) return stack;
            }
        }
        return null;
    }

    private static boolean matchesOrAny(ItemStack stack, UUID requested, boolean allowAnyWhenNull) {
        if (stack == null || stack.stackSize <= 0 || !(stack.getItem() instanceof ItemDeviceInfoTerminal)) return false;
        return requested == null ? allowAnyWhenNull : requested.equals(ItemDeviceInfoTerminal.readTerminalId(stack));
    }

    public static boolean matches(ItemStack stack, UUID terminal) {
        return stack != null && stack.stackSize > 0
            && stack.getItem() instanceof ItemDeviceInfoTerminal
            && terminal != null
            && terminal.equals(ItemDeviceInfoTerminal.readTerminalId(stack));
    }
}
