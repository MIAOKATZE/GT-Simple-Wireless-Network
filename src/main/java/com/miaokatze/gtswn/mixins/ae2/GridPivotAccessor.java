// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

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
