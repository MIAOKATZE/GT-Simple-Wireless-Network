// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.miaokatze.gtswn.common.quantum.QuantumNetworkColorSync;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityScopeIndex;
import com.miaokatze.gtswn.common.quantum.QuantumSecurityTopology;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;

import appeng.api.networking.events.MENetworkEvent;
import appeng.api.networking.events.MENetworkSecurityChange;
import appeng.api.networking.security.ISecurityProvider;
import appeng.me.Grid;
import appeng.me.GridNode;

/** Observe the native membership boundary, including direct destruction and initial grid creation. */
@Mixin(value = Grid.class, remap = false)
public abstract class QuantumSecurityGridMixin implements QuantumSecurityTopology.TrackedGrid {

    @Unique
    private QuantumSecurityScopeIndex gtswn$scopeIndex;

    @Override
    public boolean tracksQuantumSecurityScopes() {
        return true;
    }

    @Override
    public QuantumSecurityScopeIndex quantumSecurityScopes() {
        return gtswn$scopeIndex;
    }

    @Inject(method = "add", at = @At("HEAD"), remap = false, require = 1)
    private void gtswn$scopeAdded(GridNode node, CallbackInfo callback) {
        gtswn$scopeIndex = QuantumSecurityScopeIndex.withMember(gtswn$scopeIndex, node);
    }

    @Inject(method = "add", at = @At("RETURN"), remap = false, require = 1)
    private void gtswn$coldProviderAdded(GridNode node, CallbackInfo callback) {
        if (node.getMachine() instanceof ISecurityProvider) {
            QuantumSharedBridgeHub.coldSecurityChanged((Grid) (Object) this);
            QuantumNetworkColorSync.wakeNodesForGrid((Grid) (Object) this);
        }
    }

    @Inject(method = "remove", at = @At("RETURN"), remap = false, require = 1)
    private void gtswn$scopeRemoved(GridNode node, CallbackInfo callback) {
        if (gtswn$scopeIndex != null) gtswn$scopeIndex.remove(node);
        QuantumSecurityTopology.membershipChanged(node);
        if (node.getMachine() instanceof ISecurityProvider) {
            QuantumSharedBridgeHub.coldSecurityChanged((Grid) (Object) this);
            QuantumNetworkColorSync.wakeNodesForGrid((Grid) (Object) this);
        }
    }

    @Inject(method = { "add", "remove" }, at = @At("HEAD"), remap = false, require = 2)
    private void gtswn$membershipChanged(GridNode node, CallbackInfo callback) {
        QuantumSecurityTopology.membershipChanged(node);
    }

    @Inject(method = "postEvent", at = @At("HEAD"), remap = false, require = 1)
    private void gtswn$securityChanged(MENetworkEvent event, CallbackInfoReturnable<MENetworkEvent> callback) {
        if (event instanceof MENetworkSecurityChange) {
            QuantumSecurityTopology.changed();
            QuantumSharedBridgeHub.coldSecurityChanged((Grid) (Object) this);
            QuantumNetworkColorSync.wakeNodesForGrid((Grid) (Object) this);
        }
    }
}
