// SPDX-License-Identifier: AGPL-3.0-only
// Additional terms: see AGPL-ADDITIONAL-TERMS.md in the project root.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import gregtech.common.tileentities.machines.multi.MTELargeNaquadahReactor;

@Mixin(value = MTELargeNaquadahReactor.class, remap = false)
public interface LargeNaquadahReactorAccessor {

    @Accessor(value = "trueOutput", remap = false)
    long gtswn$getTrueOutput();
}
