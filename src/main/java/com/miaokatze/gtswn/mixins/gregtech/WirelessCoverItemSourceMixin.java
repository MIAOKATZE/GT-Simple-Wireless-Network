// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.gregtech;

import net.minecraft.inventory.IInventory;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.miaokatze.gtswn.common.covers.GTswnCoverWirelessBase;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.CommonMetaTileEntity;

/** GTItemSink already uses the host. Its matching source normally skips the host's canExtractItem check. */
@Mixin(value = CommonMetaTileEntity.class, remap = false)
public abstract class WirelessCoverItemSourceMixin {

    @ModifyArg(
        method = "getItemSource",
        at = @At(
            value = "INVOKE",
            target = "Lcom/gtnewhorizon/gtnhlib/item/InventoryItemSource;<init>(Lnet/minecraft/inventory/IInventory;Lnet/minecraftforge/common/util/ForgeDirection;)V"),
        index = 0,
        require = 1)
    private IInventory gtswn$checkCoveredFace(IInventory inventory, ForgeDirection side) {
        if (side == ForgeDirection.UNKNOWN || !(inventory instanceof CommonMetaTileEntity machine)) return inventory;
        IGregTechTileEntity host = machine.getBaseMetaTileEntity();
        return host != null && host.getCoverAtSide(side) instanceof GTswnCoverWirelessBase ? host : inventory;
    }
}
