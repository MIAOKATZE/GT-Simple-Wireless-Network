// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.mixins.gregtech;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import gregtech.common.tileentities.machines.multi.MTELargeNaquadahReactor;

@Mixin(value = MTELargeNaquadahReactor.class, remap = false)
public interface LargeNaquadahReactorAccessor {

    @Accessor(value = "trueOutput", remap = false)
    long gtswn$getTrueOutput();
}
