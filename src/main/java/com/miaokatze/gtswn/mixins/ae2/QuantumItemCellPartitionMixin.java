// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.miaokatze.gtswn.common.quantum.QuantumNativeCellFilter;

import appeng.me.storage.ItemCellInventoryHandler;
import appeng.me.storage.MEInventoryHandler;
import appeng.util.prioitylist.IPartitionList;
import appeng.util.prioitylist.PrecisePriorityList;

@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class QuantumItemCellPartitionMixin {

    @Redirect(
        method = "canAccept(Lappeng/api/storage/data/IAEStack;)Z",
        at = @At(value = "INVOKE", target = "Lappeng/util/prioitylist/IPartitionList;isEmpty()Z"),
        require = 1)
    private boolean gtswn$nativeItemCellPartitionEmpty(IPartitionList<?> partition) {
        if (((Object) this).getClass() == ItemCellInventoryHandler.class
            && partition.getClass() == PrecisePriorityList.class) {
            int knownEmpty = QuantumNativeCellFilter.emptyIfKnown((MEInventoryHandler<?>) (Object) this, partition);
            if (knownEmpty >= 0) return knownEmpty == 1;
        }
        return partition.isEmpty();
    }
}
