// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.client;

import net.minecraft.item.ItemStack;

import appeng.api.config.AccessRestriction;
import appeng.api.implementations.items.IAEItemPowerStorage;
import cofh.api.energy.IEnergyContainerItem;
import cpw.mods.fml.common.Loader;

/** Recognize charge updates by reproducing them on a copy, without guessing third-party NBT keys. */
final class ChargeStackReplay {

    private ChargeStackReplay() {}

    private static boolean isRfEnabled() {
        try {
            if (Loader.instance() != null) return Loader.isModLoaded("CoFHCore");
        } catch (RuntimeException | LinkageError ignored) {
            // Pure-JVM unit tests without Forge Loader initialization fall back to class-isolated direct probe.
        }
        return true;
    }

    static boolean matches(ItemStack current, ItemStack incoming) {
        try {
            if (current.getItem() instanceof IAEItemPowerStorage) return matchesAe(current, incoming);
            return isRfEnabled() && Rf.matches(current, incoming);
        } catch (RuntimeException | LinkageError ignored) {
            // An unavailable or failing external API must preserve ordinary authoritative stack replacement.
            return false;
        }
    }

    private static boolean matchesAe(ItemStack current, ItemStack incoming) {
        IAEItemPowerStorage item = (IAEItemPowerStorage) current.getItem();
        ItemStack before = current.copy();
        ItemStack after = incoming.copy();
        double currentPower = item.getAECurrentPower(before);
        double incomingPower = item.getAECurrentPower(after);
        if (!Double.isFinite(currentPower) || !Double.isFinite(incomingPower)
            || currentPower < 0
            || incomingPower < 0
            || currentPower == incomingPower) return false;
        ItemStack lower = currentPower < incomingPower ? before : after;
        ItemStack higher = currentPower < incomingPower ? incoming : current;
        if (!item.getPowerFlow(lower)
            .hasPermission(AccessRestriction.WRITE)) return false;
        double remainder = item.injectAEPower(lower, Math.abs(incomingPower - currentPower));
        return remainder == 0 && ItemStack.areItemStacksEqual(lower, higher);
    }

    /** Class-isolated direct CoFH API bridge; all calls operate on detached copies. */
    static final class Rf {

        private static final int MAX_CALLS = 20;
        private static volatile boolean apiAvailable = true;

        private Rf() {}

        static boolean matches(ItemStack current, ItemStack incoming) {
            if (!apiAvailable || current == null || incoming == null) return false;
            try {
                return Direct.matches(current, incoming);
            } catch (LinkageError ignored) {
                apiAvailable = false;
                return false;
            }
        }

        private static final class Direct {

            private Direct() {}

            static boolean matches(ItemStack current, ItemStack incoming) {
                if (!(current.getItem() instanceof IEnergyContainerItem container)) return false;
                ItemStack before = current.copy();
                ItemStack after = incoming.copy();
                int currentPower = container.getEnergyStored(before);
                int incomingPower = container.getEnergyStored(after);
                if (currentPower < 0 || incomingPower < 0 || currentPower == incomingPower) return false;
                ItemStack lower = currentPower < incomingPower ? before : after;
                ItemStack higher = currentPower < incomingPower ? incoming : current;
                IEnergyContainerItem lowerItem = (IEnergyContainerItem) lower.getItem();
                int remaining = Math.abs(incomingPower - currentPower);
                // Replay a bounded number of normal transfers when a packet combines several ticks.
                for (int call = 0; call < MAX_CALLS && remaining > 0; call++) {
                    int previous = lowerItem.getEnergyStored(lower);
                    int accepted = lowerItem.receiveEnergy(lower, remaining, false);
                    if (accepted <= 0 || accepted > remaining
                        || (long) lowerItem.getEnergyStored(lower) - previous != accepted) return false;
                    remaining -= accepted;
                }
                return remaining == 0 && ItemStack.areItemStacksEqual(lower, higher);
            }
        }
    }
}
