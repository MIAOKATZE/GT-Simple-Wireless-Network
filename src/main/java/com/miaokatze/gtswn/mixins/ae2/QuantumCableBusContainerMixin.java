// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.miaokatze.gtswn.common.quantum.QuantumLegacyNodeMigration;
import com.miaokatze.gtswn.common.quantum.QuantumNodeCablePart;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumNodePartRules;
import com.miaokatze.gtswn.common.tile.TileEntityNetworkQuantumNode;

import appeng.api.IAppEngApi;
import appeng.api.exceptions.SecurityConnectionException;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartDeprecated;
import appeng.parts.CableBusContainer;

/** Close native placement/removal entry points without changing ordinary AE2 hosts. */
@Mixin(value = CableBusContainer.class, remap = false)
public abstract class QuantumCableBusContainerMixin {

    @Inject(method = "canAddPart", at = @At("HEAD"), cancellable = true)
    private void gtswn$canAddPart(ItemStack stack, ForgeDirection side, CallbackInfoReturnable<Boolean> callback) {
        CableBusContainer container = (CableBusContainer) (Object) this;
        if (container.getTile() instanceof TileEntityNetworkQuantumNode node && node.getPartContainer() == container
            && (node.legacyPartsFrozen() || stack == null || QuantumNodePartRules.conflicts(stack))) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "addPart", at = @At("HEAD"), cancellable = true)
    private void gtswn$addPart(ItemStack stack, ForgeDirection side, EntityPlayer player,
        CallbackInfoReturnable<ForgeDirection> callback) {
        CableBusContainer container = (CableBusContainer) (Object) this;
        if (container.getTile() instanceof TileEntityNetworkQuantumNode node && node.getPartContainer() == container
            && (node.legacyPartsFrozen() || stack == null || QuantumNodePartRules.conflicts(stack))) {
            callback.setReturnValue(null);
        }
    }

    @Inject(method = "removePart", at = @At("HEAD"), cancellable = true)
    private void gtswn$beforeRemovePart(ForgeDirection side, boolean suppressUpdate, CallbackInfo callback) {
        CableBusContainer container = (CableBusContainer) (Object) this;
        if (side == ForgeDirection.UNKNOWN && container.getPart(side) instanceof QuantumNodeCablePart) {
            callback.cancel();
        } else if (side != ForgeDirection.UNKNOWN
            && container.getPart(ForgeDirection.UNKNOWN) instanceof QuantumNodePart center) {
                center.quantumNode()
                    .forgetPendingNativeSide(side);
            } else
            if (side != ForgeDirection.UNKNOWN && container.getTile() instanceof TileEntityNetworkQuantumNode legacy
                && legacy.hasRestoredLegacyParts()) {
                    legacy.forgetPendingNativeSide(side);
                }
    }

    @WrapOperation(
        method = "addToWorld",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/IAppEngApi;createGridConnection(Lappeng/api/networking/IGridNode;Lappeng/api/networking/IGridNode;)Lappeng/api/networking/IGridConnection;"),
        require = 1)
    private IGridConnection gtswn$rememberDeniedSideOnLoad(IAppEngApi api, IGridNode center, IGridNode inner,
        Operation<IGridConnection> original, @Local ForgeDirection side) {
        try {
            return original.call(api, center, inner);
        } catch (Exception failure) {
            if (failure instanceof SecurityConnectionException && center.getMachine() instanceof QuantumNodePart part) {
                part.quantumNode()
                    .rememberNativeSideConnection((CableBusContainer) (Object) this, side, center, inner);
            } else if (failure instanceof SecurityConnectionException
                && center.getMachine() instanceof TileEntityNetworkQuantumNode legacy
                && legacy.hasRestoredLegacyParts()) {
                    legacy.rememberNativeSideConnection((CableBusContainer) (Object) this, side, center, inner);
                }
            throw failure;
        }
    }

    @WrapOperation(
        method = "readFromNBT",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/api/parts/IPartDeprecated;transformNBT(Lnet/minecraft/nbt/NBTTagCompound;)Lnet/minecraft/nbt/NBTTagCompound;"),
        require = 1)
    private NBTTagCompound gtswn$recordLegacyConversion(IPartDeprecated part, NBTTagCompound data,
        Operation<NBTTagCompound> original, @Local ForgeDirection side, @Local(ordinal = 1) NBTTagCompound definition) {
        NBTTagCompound converted = original.call(part, data);
        QuantumLegacyNodeMigration
            .recordNativeConversion((CableBusContainer) (Object) this, side, definition, converted);
        return converted;
    }

    @Redirect(
        method = { "isEmpty", "writeToNBT", "writeToStream", "getDrops", "getNoDrops" },
        at = @At(
            value = "INVOKE",
            target = "Lappeng/parts/CableBusContainer;getPart(Lnet/minecraftforge/common/util/ForgeDirection;)Lappeng/api/parts/IPart;"))
    private IPart gtswn$realPartsOnly(CableBusContainer container, ForgeDirection side) {
        IPart part = container.getPart(side);
        return part instanceof QuantumNodeCablePart ? null : part;
    }
}
