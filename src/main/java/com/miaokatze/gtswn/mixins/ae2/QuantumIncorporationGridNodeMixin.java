// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import java.util.List;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionMembership;
import com.miaokatze.gtswn.common.quantum.QuantumIncorporationRegistry;
import com.miaokatze.gtswn.common.quantum.QuantumPhysicalConnection;
import com.miaokatze.gtswn.common.quantum.QuantumSharedChannelRoutes;

import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.pathfinding.IPathItem;

/** Apply GTSWN world-adjacent restrictions before AE2 can enqueue a machine break. */
@Mixin(value = GridNode.class, remap = false)
public abstract class QuantumIncorporationGridNodeMixin implements QuantumConnectionMembership.TrackedNode {

    @Inject(method = "setControllerRoute(Lappeng/me/pathfinding/IPathItem;)V", at = @At("HEAD"), require = 1)
    private void gtswn$selectDedicatedChannelRoute(IPathItem route, CallbackInfo callback) {
        QuantumSharedChannelRoutes.select((GridNode) (Object) this, route);
    }

    @Inject(method = "getMaxChannels()I", at = @At("HEAD"), cancellable = true, require = 1)
    private void gtswn$extendDedicatedChannelRoute(CallbackInfoReturnable<Integer> callback) {
        if (QuantumSharedChannelRoutes.usesDedicatedCapacity((GridNode) (Object) this))
            callback.setReturnValue(Integer.MAX_VALUE);
    }

    @Shadow
    private boolean canConnect(GridNode from, ForgeDirection direction) {
        throw new AssertionError();
    }

    @Redirect(
        method = "addConnection",
        at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"),
        remap = false,
        require = 1)
    private boolean gtswn$attach(List<IGridConnection> connections, Object connection) {
        return QuantumConnectionMembership.add(connections, (IGridConnection) connection, (IGridNode) (Object) this);
    }

    @Redirect(
        method = "removeConnection",
        at = @At(value = "INVOKE", target = "Ljava/util/List;remove(Ljava/lang/Object;)Z"),
        remap = false,
        require = 1)
    private boolean gtswn$detach(List<IGridConnection> connections, Object connection) {
        return QuantumConnectionMembership.remove(connections, (IGridConnection) connection, (IGridNode) (Object) this);
    }

    @Inject(method = "canConnect", at = @At("HEAD"), cancellable = true, remap = false)
    private void gtswn$isolate(GridNode from, ForgeDirection direction, CallbackInfoReturnable<Boolean> result) {
        IGridNode self = (IGridNode) (Object) this;
        if (direction != ForgeDirection.UNKNOWN && (QuantumPhysicalConnection.blocksAdjacentCenters(self, from)
            || QuantumIncorporationRegistry.blocksCableConnection(self, from))) result.setReturnValue(false);
    }

    @WrapOperation(
        method = "FindConnections",
        at = @At(
            value = "NEW",
            target = "(Lappeng/api/networking/IGridNode;Lappeng/api/networking/IGridNode;Lnet/minecraftforge/common/util/ForgeDirection;)Lappeng/me/GridConnection;"),
        require = 2)
    private GridConnection gtswn$discoverWithoutBreakingMachine(IGridNode peer, IGridNode source,
        ForgeDirection peerSide, Operation<GridConnection> original) {
        if (QuantumPhysicalConnection.isQuantumCenter(peer) || QuantumPhysicalConnection.isQuantumCenter(source)) {
            // The second discovery pass resolves secured neighbors again, so recheck the actual pair.
            if (!canConnect((GridNode) peer, peerSide.getOpposite()) || !peer.getGridBlock()
                .getConnectableSides()
                .contains(peerSide) || !QuantumPhysicalConnection.allowsDiscovery((GridNode) peer, (GridNode) source))
                return null;
        }
        try {
            return original.call(peer, source, peerSide);
        } catch (Exception failure) {
            // FindConnections ignores the constructor result and continues with the next side.
            if (failure instanceof QuantumPhysicalConnection.ColdMergeDenied denied
                && denied.isFor(peer, source, peerSide)) return null;
            throw failure;
        }
    }
}
