// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.api.storage.data.IAEItemStack;
import appeng.util.item.ItemList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

@Mixin(value = ItemList.class, remap = false)
public interface NativeItemListAccessor {

    @Accessor("setRecords")
    ObjectOpenHashSet<IAEItemStack> gtswn$rawRecords();
}
