// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.api.storage.data.IItemList;
import appeng.util.prioitylist.PrecisePriorityList;

@Mixin(value = PrecisePriorityList.class, remap = false)
public interface NativePrecisePartitionAccessor {

    @Accessor("list")
    IItemList<?> gtswn$partitionItems();
}
