// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
