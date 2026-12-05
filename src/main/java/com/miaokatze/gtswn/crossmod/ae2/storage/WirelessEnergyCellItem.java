// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.crossmod.ae2.storage;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

import com.miaokatze.gtswn.common.storage.WirelessStoragePlacement;

import appeng.api.config.AccessRestriction;
import appeng.block.AEBaseItemBlockChargeable;

public final class WirelessEnergyCellItem extends AEBaseItemBlockChargeable implements WirelessStoragePlacement.Item {

    public WirelessEnergyCellItem(Block block) {
        super(block);
    }

    @Override
    public AccessRestriction getPowerFlow(ItemStack stack) {
        return AccessRestriction.READ;
    }

    @Override
    public double injectAEPower(ItemStack stack, double offered) {
        return offered;
    }

    @Override
    public double extractAEPower(ItemStack stack, double requested) {
        return requested > 0 ? super.extractAEPower(stack, requested) : 0;
    }
}
