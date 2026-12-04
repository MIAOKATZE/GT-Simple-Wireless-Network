// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import appeng.me.Grid;
import appeng.me.GridNode;

@Mixin(value = Grid.class, remap = false)
public interface GridPivotAccessor {

    @Invoker(value = "setPivot", remap = false)
    void gtswn$setPivot(GridNode retained);
}
