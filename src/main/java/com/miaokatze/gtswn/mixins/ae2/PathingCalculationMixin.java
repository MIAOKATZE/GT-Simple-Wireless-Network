// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import java.util.Map;
import java.util.function.Function;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.miaokatze.gtswn.common.quantum.QuantumSharedChannelRoutes;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.me.GridConnection;
import appeng.me.pathfinding.PathingCalculation;

/** Keep one face per UNKNOWN edge and expand only the owned shared wireless uplink in AE1104. */
@Mixin(value = PathingCalculation.class, remap = false)
public abstract class PathingCalculationMixin {

    @Shadow
    @Final
    private IGrid grid;

    @Unique
    private boolean gtswn$constructingDedicatedFace;

    @Unique
    private boolean gtswn$hasDedicatedUplink;

    @WrapOperation(
        method = "<init>(Lappeng/api/networking/IGrid;)V",
        at = @At(
            value = "INVOKE",
            target = "Lappeng/me/GridConnection;getDirection(Lappeng/api/networking/IGridNode;)Lnet/minecraftforge/common/util/ForgeDirection;"),
        require = 2,
        allow = 2)
    private ForgeDirection gtswn$identifyExactFaceEdge(GridConnection edge, IGridNode controller,
        Operation<ForgeDirection> original, @Share("gtswn$dedicatedFace") LocalBooleanRef dedicatedFace) {
        ForgeDirection direction = original.call(edge, controller);
        dedicatedFace.set(direction == ForgeDirection.UNKNOWN && QuantumSharedChannelRoutes.isDedicatedUplink(edge));
        return direction;
    }

    @WrapOperation(
        method = "<init>(Lappeng/api/networking/IGrid;)V",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"),
        require = 2,
        allow = 2)
    private Object gtswn$independentFaceForUnknownDirection(Map<?, ?> faces, Object direction,
        Function<?, ?> mappingFunction, Operation<Object> original,
        @Share("gtswn$dedicatedFace") LocalBooleanRef dedicatedFace) {
        if (direction != ForgeDirection.UNKNOWN) return original.call(faces, direction, mappingFunction);
        // Unrelated virtual edges still get exactly the stock independent UNKNOWN face.
        if (!dedicatedFace.get()) return mappingFunction.apply(null);
        gtswn$constructingDedicatedFace = true;
        try {
            Object face = mappingFunction.apply(null);
            gtswn$hasDedicatedUplink = true;
            return face;
        } finally {
            gtswn$constructingDedicatedFace = false;
        }
    }

    @ModifyArg(
        method = { "lambda$new$0", "lambda$new$1" },
        at = @At(value = "INVOKE", target = "Lappeng/me/pathfinding/PathingCalculation$ControllerFace;<init>(I)V"),
        index = 0,
        require = 2,
        allow = 2)
    private int gtswn$dedicatedFaceCapacity(int nativeCapacity) {
        return gtswn$constructingDedicatedFace ? Integer.MAX_VALUE : nativeCapacity;
    }

    @WrapMethod(method = "compute()V")
    private void gtswn$withDedicatedRoutes(Operation<Void> original) {
        QuantumSharedChannelRoutes.Calculation previous = QuantumSharedChannelRoutes
            .begin(grid, gtswn$hasDedicatedUplink);
        try {
            original.call();
        } finally {
            QuantumSharedChannelRoutes.finish(previous, gtswn$hasDedicatedUplink);
        }
    }
}
