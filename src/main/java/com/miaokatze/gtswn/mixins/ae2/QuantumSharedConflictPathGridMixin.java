// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.quantum.QuantumNodePart;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.quantum.QuantumSharedConflict;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.pathing.ControllerState;
import appeng.me.cache.PathGridCache;

@Mixin(value = PathGridCache.class, remap = false)
public abstract class QuantumSharedConflictPathGridMixin implements QuantumSharedConflict.Pending {

    @Shadow
    @Final
    private IGrid myGrid;
    @Shadow
    private boolean recalculateControllerNextTick;

    @Shadow
    public abstract void repath();

    @Unique
    private boolean gtswn$mayHaveColdPending;
    @Unique
    private volatile boolean gtswn$standalone;
    @Unique
    private volatile int gtswn$sharedInventoryChanges;

    @Override
    public boolean gtswn$hasColdPending() {
        // Only a scan of the current native membership may clear a stale positive.
        if (gtswn$mayHaveColdPending) gtswn$mayHaveColdPending = QuantumSharedBridgeHub.coldPendingOn(myGrid);
        return gtswn$mayHaveColdPending;
    }

    @Override
    public void gtswn$markMayHaveColdPending() {
        gtswn$mayHaveColdPending = true;
    }

    @Inject(method = { "addNode", "removeNode" }, at = @At("HEAD"), require = 2, allow = 2)
    private void gtswn$recheckColdMembership(IGridNode node, IGridHost machine, CallbackInfo callback) {
        // AE can remove a node without notifying the part or clearing GridNode.getGrid().
        if (machine instanceof QuantumNodePart && ((QuantumNodePart) machine).quantumNode()
            .sharedColdPending()) {
            gtswn$mayHaveColdPending = true;
            recalculateControllerNextTick = true;
        }
    }

    @Override
    public void gtswn$recalculateSharedController() {
        recalculateControllerNextTick = true;
        repath();
    }

    @Override
    public boolean gtswn$blocksSharedInventory() {
        return gtswn$sharedInventoryChanges != 0 || gtswn$standalone;
    }

    @Override
    public void gtswn$setSharedInventoryBlocked(boolean standalone) {
        gtswn$standalone = standalone;
    }

    @Override
    public void gtswn$beginSharedInventoryChange() {
        gtswn$sharedInventoryChanges++;
    }

    @Override
    public void gtswn$endSharedInventoryChange() {
        gtswn$sharedInventoryChanges--;
    }

    @WrapOperation(
        method = "recalcController()V",
        at = @At(
            value = "FIELD",
            target = "Lappeng/me/cache/PathGridCache;controllerState:Lappeng/api/networking/pathing/ControllerState;",
            opcode = Opcodes.PUTFIELD),
        require = 4,
        allow = 4)
    private void gtswn$keepStandaloneGroupInNativeConflict(PathGridCache cache, ControllerState stock,
        Operation<Void> original) {
        if (stock != ControllerState.CONTROLLER_CONFLICT) {
            gtswn$standalone = QuantumSharedBridgeHub.standaloneConflicts(myGrid);
        }
        original.call(cache, QuantumSharedConflict.resolve(stock, gtswn$standalone, this));
    }
}
