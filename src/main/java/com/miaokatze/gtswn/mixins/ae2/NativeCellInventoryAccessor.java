// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import appeng.api.storage.ISaveProvider;
import appeng.me.storage.CellInventory;

@Mixin(value = CellInventory.class, remap = false)
public interface NativeCellInventoryAccessor {

    @Accessor("container")
    ISaveProvider gtswn$cellSaveProvider();
}
