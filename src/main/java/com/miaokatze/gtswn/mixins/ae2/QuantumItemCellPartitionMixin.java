// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.miaokatze.gtswn.common.quantum.QuantumNativeCellFilter;

import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioitylist.IPartitionList;

@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class QuantumItemCellPartitionMixin {

    @WrapOperation(
        method = "canAccept(Lappeng/api/storage/data/IAEStack;)Z",
        at = @At(value = "INVOKE", target = "Lappeng/util/prioitylist/IPartitionList;isEmpty()Z"),
        require = 1)
    private boolean gtswn$nativeItemCellPartitionEmpty(IPartitionList<?> partition, Operation<Boolean> original) {
        Boolean knownEmpty = QuantumNativeCellFilter.emptyIfKnown((MEInventoryHandler<?>) (Object) this, partition);
        return knownEmpty == null ? original.call(partition) : knownEmpty;
    }
}
