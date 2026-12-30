// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
