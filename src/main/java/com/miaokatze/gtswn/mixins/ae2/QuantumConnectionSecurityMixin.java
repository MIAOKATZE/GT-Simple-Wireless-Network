// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.miaokatze.gtswn.common.diagnostics.BusinessDiagnostics;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionMembership;
import com.miaokatze.gtswn.common.quantum.QuantumConnectionSecurity;
import com.miaokatze.gtswn.common.quantum.QuantumPhysicalConnection;
import com.miaokatze.gtswn.common.quantum.QuantumSharedBridgeHub;
import com.miaokatze.gtswn.common.util.DebugTestGate;

import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.util.Platform;

/** Keep ordinary AE security intact while allowing the explicit GTSWN quantum safety override. */
@Mixin(value = GridConnection.class, remap = false)
public abstract class QuantumConnectionSecurityMixin implements QuantumConnectionMembership.TrackedConnection {

    // No initializers: the native constructor attaches its endpoints before returning.
    @Unique
    private IGridNode gtswn$attachedFirst, gtswn$attachedSecond;
    @Unique
    private int gtswn$firstReferences, gtswn$secondReferences;

    @Override
    public void gtswn$attached(IGridNode node) {
        if (gtswn$attachedFirst == node) gtswn$firstReferences++;
        else if (gtswn$attachedSecond == node) gtswn$secondReferences++;
        else if (gtswn$attachedFirst == null) {
            gtswn$attachedFirst = node;
            gtswn$firstReferences = 1;
        } else {
            gtswn$attachedSecond = node;
            gtswn$secondReferences = 1;
        }
    }

    @Override
    public void gtswn$detached(IGridNode node) {
        if (gtswn$attachedFirst == node && gtswn$firstReferences > 0 && --gtswn$firstReferences == 0)
            gtswn$attachedFirst = null;
        else if (gtswn$attachedSecond == node && gtswn$secondReferences > 0 && --gtswn$secondReferences == 0)
            gtswn$attachedSecond = null;
    }

    @Override
    public boolean gtswn$contains(IGridNode node) {
        return node != null && (gtswn$attachedFirst == node || gtswn$attachedSecond == node);
    }

    @Unique
    private boolean gtswn$overrodeSafety;

    @Redirect(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/util/Platform;securityCheck(Lappeng/me/GridNode;Lappeng/me/GridNode;)Z"),
        require = 1)
    private boolean gtswn$checkQuantumConnection(GridNode first, GridNode second, IGridNode aNode, IGridNode bNode,
        ForgeDirection fromAtoB) throws QuantumPhysicalConnection.ColdMergeDenied {
        if (DebugTestGate.probesActive()) BusinessDiagnostics.aeConnectionAttempt(first, second);
        // Native true means rejection. An already authorized physical connection survives a local policy change.
        if (!QuantumSharedBridgeHub.permitsColdNativeMerge(first, second)) {
            if (fromAtoB != null && fromAtoB != ForgeDirection.UNKNOWN && !Platform.securityCheck(first, second))
                throw new QuantumPhysicalConnection.ColdMergeDenied(first, second, fromAtoB);
            return true;
        }
        if (QuantumSharedBridgeHub.isJoiningDormant(first, second)) {
            return !QuantumSharedBridgeHub.permitsDormantConstruction(first, second)
                || Platform.securityCheck(first, second)
                || !QuantumSharedBridgeHub.isJoiningDormant(first, second);
        }
        if (QuantumSharedBridgeHub.isJoiningBranch(first, second)) {
            boolean nativeAllowed = QuantumSharedBridgeHub.permitsBranchWithoutOverride(first, second)
                && !Platform.securityCheck(first, second);
            if (!QuantumSharedBridgeHub.isJoiningBranch(first, second)) return true;
            if (nativeAllowed) return false;

            boolean permittedOverride = QuantumConnectionSecurity.bypassesNativeCheck(first, second);
            if (!QuantumSharedBridgeHub.isJoiningBranch(first, second)) return true;
            gtswn$overrodeSafety = permittedOverride;
            return !permittedOverride;
        }
        if (QuantumConnectionSecurity.bypassesNativeCheck(first, second)) {
            if (first == aNode && second == bNode
                && QuantumConnectionSecurity.permitsPhysicalSideWithoutOverride(first, second, fromAtoB)
                && !Platform.securityCheck(first, second)) return false;
            gtswn$overrodeSafety = true;
            return false;
        }
        return !QuantumConnectionSecurity.permitsNativeConnectionAfterOverride(first, second)
            || Platform.securityCheck(first, second);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void gtswn$rememberQuantumOverride(CallbackInfo callback) {
        QuantumConnectionSecurity.recordActual((IGridConnection) (Object) this, gtswn$overrodeSafety);
    }
}
